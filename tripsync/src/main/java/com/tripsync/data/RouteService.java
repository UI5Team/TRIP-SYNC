package com.tripsync.data;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.tripsync.model.GeoPoint;

/**
 * 하루 일정 사이의 실제 이동 경로. OSRM 경로 탐색(OpenStreetMap 데이터, FOSSGIS 공개 서버)을 쓴다.
 *
 * <p>구간마다 걸어서 20분 이하면 '도보', 아니면 '차량' 으로 고른다.
 * <ol>
 *   <li>그날 장소 전체를 차량 경로로 한 번에 요청한다.</li>
 *   <li>차량 거리 2.5km 이하(걸을 만한) 구간이 이어진 묶음마다 도보 경로를 한 번씩 요청한다.
 *       걸어서 갈 수 없는 구간(예: 공항 연결 다리)이 섞이면 도보 요청 전체가 실패하기 때문에 묶음으로 나눈다.</li>
 *   <li>걸어서 20분 이하인 구간은 도보, 나머지는 차량.</li>
 * </ol>
 * 대중교통과 교통 체증은 공개 경로 서버에 없어서 반영하지 않는다.
 *
 * <p>서버 이용 정책: 초당 1회 이하, 앱을 알리는 User-Agent, 출처 표시와 '지도 고치기' 링크
 * (지도 왼쪽 아래 출처 글자를 누르면 열린다). 그래서 요청은 한 줄로 세워 1.1초 간격으로 보내고,
 * 받은 경로는 기억해 두고 다시 쓴다.
 */
public final class RouteService {

    public static final String ATTRIBUTION = "경로 OSRM · FOSSGIS";

    /** 차량 거리가 이 이하인 구간만 도보 경로를 알아본다. */
    static final double WALKABLE_METERS = 2500;
    /** 걸어서 이 시간 이하면 도보로 간다. */
    static final double WALK_LIMIT_SECONDS = 20 * 60;

    private static final String BASE = "https://routing.openstreetmap.de/";
    private static final String USER_AGENT = "TripSync/1.0 (JavaFX desktop travel planner; class project)";
    private static final long MIN_GAP_MS = 1100;
    private static final long RETRY_AFTER_MS = 30_000;
    private static final int CACHE_SIZE = 64;

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    /** 요청을 한 줄로 세운다 (서버 정책: 초당 1회 이하). */
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "tripsync-route");
        thread.setDaemon(true);
        return thread;
    });

    private static final Map<String, DayRoute> CACHE = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, DayRoute> eldest) {
            return size() > CACHE_SIZE;
        }
    };
    private static final Map<String, Long> FAILED_AT = new HashMap<>();
    private static final Map<String, CompletableFuture<Optional<DayRoute>>> IN_FLIGHT = new HashMap<>();
    /** 가장 최근에 화면이 원한 경로. 줄에서 기다리던 예전 요청(이미 다른 날로 옮긴 경우)은 건너뛴다. */
    private static volatile String wanted;
    /** WORKER 스레드에서만 읽고 쓴다. */
    private static long lastRequestAt;

    private RouteService() {
    }

    public enum Mode {
        WALK("도보", "routed-foot"),
        CAR("차량", "routed-car");

        private final String label;
        private final String profile;

        Mode(String label, String profile) {
            this.label = label;
            this.profile = profile;
        }

        public String label() {
            return label;
        }
    }

    /** 장소 하나에서 다음 장소까지. path 는 앞 장소에서 시작해 실제 길을 따라 다음 장소에서 끝난다. */
    public record Leg(Mode mode, double meters, double seconds, List<GeoPoint> path) {
        public Leg {
            path = List.copyOf(path);
        }

        /** 예: "12분 · 0.9km" */
        public String detail() {
            return duration(seconds) + " · " + distance(meters);
        }
    }

    public record DayRoute(List<Leg> legs) {
        public DayRoute {
            legs = List.copyOf(legs);
        }

        public double totalMeters() {
            return legs.stream().mapToDouble(Leg::meters).sum();
        }

        public double totalSeconds() {
            return legs.stream().mapToDouble(Leg::seconds).sum();
        }

        /** 예: "총 5.2km · 약 38분" */
        public String summary() {
            return "총 " + distance(totalMeters()) + " · 약 " + duration(totalSeconds());
        }
    }

    /** 한 번의 경로 요청. 테스트에서는 네트워크 대신 정해 둔 답을 준다. */
    @FunctionalInterface
    interface Fetcher {
        Optional<List<Leg>> fetch(Mode mode, List<GeoPoint> stops);
    }

    /**
     * 뒤에서 경로를 구한다. 장소가 2곳 미만이거나 구하지 못하면 빈 값이다 (지도는 장소 사이를 직선으로 잇는다).
     * 같은 장소 목록은 기억해 둔 결과를 바로 준다. 실패한 목록은 30초 동안 다시 묻지 않는다.
     */
    public static CompletableFuture<Optional<DayRoute>> dayRoute(List<GeoPoint> stops) {
        List<GeoPoint> asked = List.copyOf(stops);
        if (asked.size() < 2) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        String key = key(asked);
        wanted = key;
        synchronized (CACHE) {
            DayRoute known = CACHE.get(key);
            if (known != null) {
                return CompletableFuture.completedFuture(Optional.of(known));
            }
            Long failedAt = FAILED_AT.get(key);
            if (failedAt != null && System.currentTimeMillis() - failedAt < RETRY_AFTER_MS) {
                return CompletableFuture.completedFuture(Optional.empty());
            }
            CompletableFuture<Optional<DayRoute>> running = IN_FLIGHT.get(key);
            if (running != null) {
                return running;
            }
            CompletableFuture<Optional<DayRoute>> task = CompletableFuture.supplyAsync(() -> {
                if (!key.equals(wanted)) {
                    return Optional.<DayRoute>empty();      // 이미 다른 날을 보고 있다. 기억하지 않고 넘어간다
                }
                Optional<DayRoute> route = plan(asked, RouteService::fetch);
                synchronized (CACHE) {
                    if (route.isPresent()) {
                        CACHE.put(key, route.get());
                        FAILED_AT.remove(key);
                    } else {
                        FAILED_AT.put(key, System.currentTimeMillis());
                    }
                }
                return route;
            }, WORKER);
            IN_FLIGHT.put(key, task);
            task.whenComplete((result, error) -> {
                synchronized (CACHE) {
                    IN_FLIGHT.remove(key);
                }
            });
            return task;
        }
    }

    /** 차량 경로를 먼저 구하고, 걸을 만한 구간 묶음은 도보 경로로 바꾼다 (클래스 설명 참고). */
    static Optional<DayRoute> plan(List<GeoPoint> stops, Fetcher fetcher) {
        int count = stops.size() - 1;
        if (count < 1) {
            return Optional.empty();
        }
        Optional<List<Leg>> car = fetcher.fetch(Mode.CAR, stops).filter(legs -> legs.size() == count);
        if (car.isEmpty()) {
            return fetcher.fetch(Mode.WALK, stops).filter(legs -> legs.size() == count).map(DayRoute::new);
        }
        List<Leg> legs = new ArrayList<>(car.get());
        int i = 0;
        while (i < count) {
            if (legs.get(i).meters() > WALKABLE_METERS) {
                i++;
                continue;
            }
            int j = i;
            while (j + 1 < count && legs.get(j + 1).meters() <= WALKABLE_METERS) {
                j++;
            }
            // 구간 i..j 는 장소 i..j+1 을 잇는다.
            int first = i;
            int runLength = j - i + 1;
            fetcher.fetch(Mode.WALK, stops.subList(i, j + 2))
                    .filter(walk -> walk.size() == runLength)
                    .ifPresent(walk -> {
                        for (int k = 0; k < runLength; k++) {
                            Leg on = walk.get(k);
                            if (on.seconds() <= WALK_LIMIT_SECONDS) {
                                legs.set(first + k, on);
                            }
                        }
                    });
            i = j + 1;
        }
        return Optional.of(new DayRoute(legs));
    }

    private static Optional<List<Leg>> fetch(Mode mode, List<GeoPoint> stops) {
        StringJoiner coords = new StringJoiner(";");
        for (GeoPoint p : stops) {
            coords.add(String.format(Locale.ROOT, "%.6f,%.6f", p.lng(), p.lat()));
        }
        // FOSSGIS 서버는 주소의 routed-foot / routed-car 로 이동 수단을 고른다 (뒤의 'driving' 은 형식상 자리).
        URI uri = URI.create(BASE + mode.profile + "/route/v1/driving/" + coords
                + "?overview=false&steps=true&geometries=geojson");
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(12))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .GET()
                .build();
        try {
            waitTurn();
            HttpResponse<String> response = HTTP.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            // 갈 수 없는 경로는 400 과 함께 {"code":"NoRoute"} 가 온다. 본문의 code 로 판단한다.
            return parse(response.body(), mode, stops);
        } catch (IOException e) {
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }

    private static void waitTurn() throws InterruptedException {
        long wait = lastRequestAt + MIN_GAP_MS - System.currentTimeMillis();
        if (wait > 0) {
            Thread.sleep(wait);
        }
        lastRequestAt = System.currentTimeMillis();
    }

    /**
     * OSRM 응답 → 구간 목록. 응답이 'Ok' 가 아니거나 구간 수가 장소 수와 맞지 않으면 빈 값.
     * 각 구간의 점들은 단계(steps)의 선을 이은 것이고, 앞뒤에 실제 장소 좌표를 붙여 핀과 이어지게 한다.
     */
    static Optional<List<Leg>> parse(String body, Mode mode, List<GeoPoint> stops) {
        try {
            JsonElement parsed = JsonParser.parseString(body);
            if (!parsed.isJsonObject()) {
                return Optional.empty();
            }
            JsonObject root = parsed.getAsJsonObject();
            if (!root.has("code") || !"Ok".equals(root.get("code").getAsString())) {
                return Optional.empty();
            }
            JsonArray routes = array(root, "routes");
            if (routes == null || routes.isEmpty() || !routes.get(0).isJsonObject()) {
                return Optional.empty();
            }
            JsonArray legs = array(routes.get(0).getAsJsonObject(), "legs");
            if (legs == null || legs.size() != stops.size() - 1) {
                return Optional.empty();
            }
            List<Leg> out = new ArrayList<>();
            for (int i = 0; i < legs.size(); i++) {
                JsonObject leg = legs.get(i).getAsJsonObject();
                List<GeoPoint> path = new ArrayList<>();
                path.add(stops.get(i));
                JsonArray steps = array(leg, "steps");
                if (steps != null) {
                    for (JsonElement step : steps) {
                        JsonObject geometry = step.getAsJsonObject().getAsJsonObject("geometry");
                        JsonArray points = geometry == null ? null : array(geometry, "coordinates");
                        if (points == null) {
                            continue;
                        }
                        for (JsonElement point : points) {
                            JsonArray lngLat = point.getAsJsonArray();
                            GeoPoint p = new GeoPoint(lngLat.get(1).getAsDouble(), lngLat.get(0).getAsDouble());
                            if (!p.equals(path.get(path.size() - 1))) {
                                path.add(p);
                            }
                        }
                    }
                }
                path.add(stops.get(i + 1));
                JsonElement meters = leg.get("distance");
                JsonElement seconds = leg.get("duration");
                if (meters == null || seconds == null) {
                    return Optional.empty();
                }
                out.add(new Leg(mode, meters.getAsDouble(), seconds.getAsDouble(), path));
            }
            return Optional.of(out);
        } catch (JsonParseException | IllegalStateException | ClassCastException | UnsupportedOperationException
                 | IllegalArgumentException | IndexOutOfBoundsException e) {
            // 모양이 다른 응답 — 이 구간은 직선으로 둔다
            return Optional.empty();
        }
    }

    private static JsonArray array(JsonObject object, String name) {
        JsonElement value = object.get(name);
        return value != null && value.isJsonArray() ? value.getAsJsonArray() : null;
    }

    private static String key(List<GeoPoint> stops) {
        StringJoiner key = new StringJoiner(";");
        for (GeoPoint p : stops) {
            key.add(String.format(Locale.ROOT, "%.5f,%.5f", p.lat(), p.lng()));
        }
        return key.toString();
    }

    /** 예: 45초 → "1분", 38분 → "38분", 75분 → "1시간 15분" */
    public static String duration(double seconds) {
        long minutes = Math.max(1, Math.round(seconds / 60));
        if (minutes < 60) {
            return minutes + "분";
        }
        long hours = minutes / 60;
        long rest = minutes % 60;
        return rest == 0 ? hours + "시간" : hours + "시간 " + rest + "분";
    }

    /** 예: 846m → "850m", 1234m → "1.2km", 51908m → "52km" */
    public static String distance(double meters) {
        long rounded = Math.max(10, Math.round(meters / 10) * 10);
        if (rounded < 1000) {
            return rounded + "m";
        }
        double km = meters / 1000;
        return km < 10 ? String.format(Locale.ROOT, "%.1fkm", km) : Math.round(km) + "km";
    }
}
