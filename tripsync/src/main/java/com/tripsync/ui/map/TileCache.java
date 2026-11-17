package com.tripsync.ui.map;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.tripsync.data.SettingRepository;

import javafx.application.Platform;
import javafx.scene.image.Image;

/**
 * 지도 타일(256×256 이미지) 불러오기와 캐시.
 *
 * - 기본은 OpenStreetMap 타일 서버. API 키가 필요 없다. 앱 설정(client.properties)의
 *   mapTileUrl / mapAttribution 으로 다른 타일 서버로 바꿀 수 있다.
 * - OSM 타일 이용 정책을 지킨다: 앱을 알리는 User-Agent, 동시 연결 2개, 받은 타일은
 *   디스크(사용자 폴더\TripSync\tiles)에 7일간 보관해 다시 받지 않는다.
 *   https://operations.osmfoundation.org/policies/tiles/
 * - 실패한 타일은 30초 동안 다시 요청하지 않는다 (인터넷이 끊겼을 때 요청이 쌓이지 않게).
 */
public final class TileCache {

    public static final String URL_KEY = "mapTileUrl";
    public static final String ATTRIBUTION_KEY = "mapAttribution";
    public static final String DEFAULT_URL = "https://tile.openstreetmap.org/{z}/{x}/{y}.png";
    public static final String DEFAULT_ATTRIBUTION = "© OpenStreetMap contributors";

    private static final String USER_AGENT = "TripSync/1.0 (JavaFX desktop travel planner; class project)";
    private static final int MEMORY_TILES = 400;
    private static final long DISK_MAX_AGE_MS = Duration.ofDays(7).toMillis();
    private static final long RETRY_AFTER_MS = 30_000;

    private static final TileCache INSTANCE = new TileCache();

    private final Map<String, Image> memory = Collections.synchronizedMap(
            new LinkedHashMap<>(256, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Image> eldest) {
                    return size() > MEMORY_TILES;
                }
            });
    /** 불러오는 중인 타일 → 다 되면 다시 그려 달라는 화면들. */
    private final Map<String, List<Runnable>> waiting = new ConcurrentHashMap<>();
    private final Map<String, Long> failedAt = new ConcurrentHashMap<>();

    private final ExecutorService pool = Executors.newFixedThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "tripsync-tiles");
        thread.setDaemon(true);
        return thread;
    });
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private final Path directory = Path.of(System.getProperty("user.home"), "TripSync", "tiles");

    private volatile long lastFailureAt;
    private volatile long lastSuccessAt;

    private TileCache() {
    }

    public static TileCache get() {
        return INSTANCE;
    }

    public String attribution() {
        String text = SettingRepository.get(ATTRIBUTION_KEY);
        return text == null || text.isBlank() ? DEFAULT_ATTRIBUTION : text;
    }

    /** 최근에 실패만 하고 성공이 없으면 true (인터넷이 끊겼다고 본다). */
    public boolean isUnavailable() {
        return lastFailureAt > 0 && lastFailureAt > lastSuccessAt;
    }

    /** 메모리에 이미 있는 타일만 돌려준다 (확대 중 빈칸을 윗단계 타일로 잠깐 채울 때). */
    public Image peek(int z, int x, int y) {
        return memory.get(z + "/" + x + "/" + y);
    }

    /**
     * 타일이 준비돼 있으면 바로 돌려준다. 없으면 불러오기를 시작하고 null 을 돌려주며,
     * 다 불러오면 onLoaded 를 JavaFX 스레드에서 부른다.
     */
    public Image tile(int z, int x, int y, Runnable onLoaded) {
        String key = z + "/" + x + "/" + y;
        Image image = memory.get(key);
        if (image != null) {
            return image;
        }
        Long failed = failedAt.get(key);
        if (failed != null && System.currentTimeMillis() - failed < RETRY_AFTER_MS) {
            return null;
        }
        boolean[] first = {false};
        waiting.compute(key, (k, list) -> {
            List<Runnable> waiters = list == null ? new ArrayList<>() : list;
            first[0] = list == null;
            if (!waiters.contains(onLoaded)) {
                waiters.add(onLoaded);
            }
            return waiters;
        });
        if (first[0]) {
            pool.submit(() -> load(z, x, y, key));
        }
        return null;
    }

    private void load(int z, int x, int y, String key) {
        try {
            Path file = directory.resolve(String.valueOf(z)).resolve(String.valueOf(x)).resolve(y + ".png");
            byte[] bytes = readCached(file, true);
            if (bytes == null) {
                try {
                    bytes = download(z, x, y);
                    save(file, bytes);
                } catch (IOException e) {
                    // 인터넷이 안 되면 보관 기한(7일)이 지난 타일이라도 보여 준다. 그것도 없으면 실패.
                    bytes = readCached(file, false);
                    if (bytes == null) {
                        throw e;
                    }
                }
            }
            Image image = new Image(new ByteArrayInputStream(bytes));
            if (image.isError()) {
                throw new IOException("타일 이미지를 읽지 못했습니다: " + key);
            }
            memory.put(key, image);
            failedAt.remove(key);
            lastSuccessAt = System.currentTimeMillis();
        } catch (IOException e) {
            failedAt.put(key, System.currentTimeMillis());
            lastFailureAt = System.currentTimeMillis();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            failedAt.put(key, System.currentTimeMillis());
        } finally {
            List<Runnable> waiters = waiting.remove(key);
            if (waiters != null) {
                Platform.runLater(() -> waiters.forEach(Runnable::run));
            }
        }
    }

    /** 디스크에 받아 둔 타일. freshOnly 면 보관 기한 안의 것만, 아니면 오래된 것도 돌려준다. */
    private static byte[] readCached(Path file, boolean freshOnly) {
        try {
            if (!Files.isRegularFile(file) || Files.size(file) == 0) {
                return null;
            }
            FileTime modified = Files.getLastModifiedTime(file);
            if (freshOnly && System.currentTimeMillis() - modified.toMillis() > DISK_MAX_AGE_MS) {
                return null;
            }
            return Files.readAllBytes(file);
        } catch (IOException e) {
            return null;   // 캐시를 못 읽으면 없는 것으로 보고 새로 받는다.
        }
    }

    /** 받은 타일을 디스크에 남긴다. 저장에 실패해도 화면에는 그대로 보여 준다. */
    private static void save(Path file, byte[] bytes) {
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, bytes);
        } catch (IOException e) {
            // 다음에 다시 받으면 된다.
        }
    }

    private byte[] download(int z, int x, int y) throws IOException, InterruptedException {
        String template = SettingRepository.get(URL_KEY);
        if (template == null || template.isBlank()) {
            template = DEFAULT_URL;
        }
        String url = template.replace("{z}", String.valueOf(z))
                .replace("{x}", String.valueOf(x))
                .replace("{y}", String.valueOf(y));
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .header("User-Agent", USER_AGENT)
                .GET()
                .build();
        HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new IOException("HTTP " + response.statusCode() + " " + url);
        }
        return response.body();
    }
}
