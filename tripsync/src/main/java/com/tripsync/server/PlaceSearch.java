package com.tripsync.server;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.tripsync.data.DataAccessException;
import com.tripsync.model.GeoPoint;
import com.tripsync.net.Messages.Place;

/**
 * 장소 이름 → 좌표 검색. OpenStreetMap 의 Nominatim 을 서버가 대신 부른다.
 *
 * 앱이 직접 부르지 않고 서버를 거치는 이유:
 * - Nominatim 이용 정책(초당 1회 이하, 앱을 알리는 User-Agent, 결과 캐시)을 한 곳에서 지킨다.
 * - 같은 장소를 여러 친구가 찾아도 서버 캐시에서 바로 돌려준다.
 * 정책: https://operations.osmfoundation.org/policies/nominatim/
 */
final class PlaceSearch {

    static final String USER_AGENT = "TripSync/1.0 (JavaFX desktop travel planner; class project)";

    private static final String ENDPOINT = "https://nominatim.openstreetmap.org/search";
    private static final long MIN_INTERVAL_MS = 1100;
    private static final int MAX_RESULTS = 8;
    private static final int CACHE_SIZE = 300;

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private static final Map<String, List<Place>> CACHE = Collections.synchronizedMap(
            new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, List<Place>> eldest) {
                    return size() > CACHE_SIZE;
                }
            });

    private static long lastRequestAt;

    private PlaceSearch() {
    }

    static List<Place> search(String rawQuery) {
        String query = rawQuery == null ? "" : rawQuery.trim();
        if (query.length() < 2) {
            throw new DataAccessException("검색어를 두 글자 이상 입력해 주세요.");
        }
        if (query.length() > 100) {
            throw new DataAccessException("검색어가 너무 깁니다.");
        }
        String key = query.toLowerCase();
        List<Place> cached = CACHE.get(key);
        if (cached != null) {
            return cached;
        }

        String body = fetch(query);
        List<Place> places = parse(body);
        CACHE.put(key, places);
        return places;
    }

    /** 이용 정책에 맞춰 요청 간격을 1초 이상으로 유지한다 (여러 앱이 동시에 찾아도 한 줄로 선다). */
    private static synchronized String fetch(String query) {
        long wait = lastRequestAt + MIN_INTERVAL_MS - System.currentTimeMillis();
        if (wait > 0) {
            try {
                Thread.sleep(wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new DataAccessException("장소 검색이 중단되었습니다.", e);
            }
        }
        URI uri = URI.create(ENDPOINT + "?format=jsonv2&addressdetails=0&accept-language=ko&limit=" + MAX_RESULTS
                + "&q=" + URLEncoder.encode(query, StandardCharsets.UTF_8));
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(10))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .GET()
                .build();
        try {
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            lastRequestAt = System.currentTimeMillis();
            if (response.statusCode() != 200) {
                throw new DataAccessException("장소 검색 서비스가 응답하지 않습니다 (HTTP " + response.statusCode()
                        + "). 잠시 후 다시 시도해 주세요.");
            }
            return response.body();
        } catch (IOException e) {
            lastRequestAt = System.currentTimeMillis();
            throw new DataAccessException("장소 검색 서비스에 연결하지 못했습니다. 서버 PC 의 인터넷 연결을 확인해 주세요.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DataAccessException("장소 검색이 중단되었습니다.", e);
        }
    }

    /** Nominatim jsonv2 응답(배열)에서 이름 · 주소 · 좌표만 꺼낸다. JSON 해석은 Gson(Google) 라이브러리. */
    static List<Place> parse(String body) {
        JsonArray items;
        try {
            JsonElement root = JsonParser.parseString(body);
            if (!root.isJsonArray()) {
                throw new DataAccessException("장소 검색 결과 형식이 예상과 다릅니다.");
            }
            items = root.getAsJsonArray();
        } catch (JsonParseException | IllegalStateException e) {
            throw new DataAccessException("장소 검색 결과를 읽지 못했습니다.", e);
        }
        List<Place> places = new ArrayList<>();
        for (JsonElement element : items) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject item = element.getAsJsonObject();
            try {
                double lat = item.get("lat").getAsDouble();      // Nominatim 은 좌표를 문자열로 준다 ("34.68")
                double lng = item.get("lon").getAsDouble();
                String address = text(item, "display_name");
                String name = text(item, "name");
                // OSM 이름에는 '오사카성;오사카 성' 처럼 여러 표기가 ; 로 이어져 있을 수 있다.
                int semicolon = name.indexOf(';');
                if (semicolon > 0) {
                    name = name.substring(0, semicolon);
                }
                int comma = address.indexOf(',');
                if (name.isBlank()) {
                    name = comma > 0 ? address.substring(0, comma) : address;
                }
                // 주소 맨 앞은 장소 이름(여러 표기 포함)이라 이름과 겹친다. 그 뒤부터만 주소로 쓴다.
                if (comma > 0) {
                    address = address.substring(comma + 1).trim();
                }
                places.add(new Place(name.trim(), address, new GeoPoint(lat, lng)));
            } catch (IllegalArgumentException | IllegalStateException | NullPointerException
                     | UnsupportedOperationException e) {
                // 좌표가 없거나 잘못된 항목은 건너뛴다.
            }
        }
        return List.copyOf(places);
    }

    private static String text(JsonObject item, String key) {
        JsonElement value = item.get(key);
        return value == null || value.isJsonNull() ? "" : value.getAsString();
    }
}
