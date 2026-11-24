package com.tripsync.data;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.tripsync.model.GeoPoint;

/**
 * 여행 날짜의 날씨 예보. 외부 날씨 API Open-Meteo(https://open-meteo.com, 키 없음, CC BY 4.0)를 쓰고,
 * 응답(JSON)은 Gson 으로 읽는다. 예보는 오늘부터 16일 뒤까지만 있다.
 * 네트워크를 기다리므로 JavaFX 스레드가 아닌 곳에서 부른다. 같은 장소 · 날짜는 30분 동안 다시 묻지 않는다.
 */
public final class WeatherService {

    /** 하루 예보. rainChance 는 강수 확률(%)이고 없을 수 있다. */
    public record Forecast(LocalDate date, int code, double maxC, double minC, Integer rainChance) {
        public String description() {
            return describe(code);
        }
    }

    /** 예보를 볼 수 있는 가장 먼 날 (오늘 + 15일). */
    public static final int FORECAST_DAYS = 16;
    public static final String ATTRIBUTION = "날씨 정보: Open-Meteo.com (CC BY 4.0)";

    private static final String ENDPOINT = "https://api.open-meteo.com/v1/forecast";
    private static final long CACHE_MS = 30 * 60_000L;
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private record Cached(long at, Optional<Forecast> forecast) {
    }

    private static final Map<String, Cached> CACHE = new ConcurrentHashMap<>();

    private WeatherService() {
    }

    /** 그날이 예보 범위(오늘 ~ 15일 뒤) 안인지. */
    public static boolean inForecastRange(LocalDate date, LocalDate today) {
        return !date.isBefore(today) && date.isBefore(today.plusDays(FORECAST_DAYS));
    }

    /**
     * 그날 그곳의 예보. 예보 범위 밖이면 비어 있다.
     * @throws DataAccessException 인터넷이 안 되거나 서비스가 응답하지 않을 때
     */
    public static Optional<Forecast> daily(GeoPoint place, LocalDate date) {
        if (!inForecastRange(date, LocalDate.now())) {
            return Optional.empty();
        }
        String key = String.format(Locale.ROOT, "%.2f,%.2f,%s", place.lat(), place.lng(), date);
        Cached cached = CACHE.get(key);
        if (cached != null && System.currentTimeMillis() - cached.at() < CACHE_MS) {
            return cached.forecast();
        }
        URI uri = URI.create(String.format(Locale.ROOT,
                "%s?latitude=%.4f&longitude=%.4f&timezone=auto&start_date=%s&end_date=%s"
                        + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max",
                ENDPOINT, place.lat(), place.lng(), date, date));
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(8))
                .header("User-Agent", "TripSync/1.0 (JavaFX desktop travel planner; class project)")
                .GET()
                .build();
        try {
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                throw new DataAccessException("날씨 서비스가 응답하지 않습니다 (HTTP " + response.statusCode() + ").");
            }
            Optional<Forecast> forecast = parse(response.body(), date);
            CACHE.put(key, new Cached(System.currentTimeMillis(), forecast));
            return forecast;
        } catch (IOException e) {
            throw new DataAccessException("날씨를 불러오지 못했습니다. 인터넷 연결을 확인해 주세요.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DataAccessException("날씨 불러오기가 중단되었습니다.", e);
        }
    }

    /** Open-Meteo 응답에서 그날 값을 꺼낸다. daily 의 각 항목은 날짜(time) 순서의 배열이다. */
    public static Optional<Forecast> parse(String body, LocalDate date) {
        try {
            JsonObject root = JsonParser.parseString(body).getAsJsonObject();
            JsonObject daily = root.getAsJsonObject("daily");
            if (daily == null) {
                return Optional.empty();
            }
            JsonArray times = daily.getAsJsonArray("time");
            for (int i = 0; times != null && i < times.size(); i++) {
                if (!date.toString().equals(times.get(i).getAsString())) {
                    continue;
                }
                JsonElement code = at(daily, "weather_code", i);
                JsonElement max = at(daily, "temperature_2m_max", i);
                JsonElement min = at(daily, "temperature_2m_min", i);
                if (code == null || max == null || min == null) {
                    return Optional.empty();
                }
                JsonElement rain = at(daily, "precipitation_probability_max", i);
                return Optional.of(new Forecast(date, code.getAsInt(), max.getAsDouble(), min.getAsDouble(),
                        rain == null ? null : rain.getAsInt()));
            }
            return Optional.empty();
        } catch (JsonParseException | IllegalStateException | ClassCastException | NumberFormatException e) {
            throw new DataAccessException("날씨 정보를 읽지 못했습니다.", e);
        }
    }

    private static JsonElement at(JsonObject daily, String name, int index) {
        JsonArray values = daily.getAsJsonArray(name);
        if (values == null || index >= values.size() || values.get(index).isJsonNull()) {
            return null;
        }
        return values.get(index);
    }

    /** WMO 날씨 코드 → 한국어. */
    public static String describe(int code) {
        return switch (code) {
            case 0 -> "맑음";
            case 1 -> "대체로 맑음";
            case 2 -> "구름 조금";
            case 3 -> "흐림";
            case 45, 48 -> "안개";
            case 51, 53, 55, 56, 57 -> "이슬비";
            case 61, 63, 65 -> "비";
            case 66, 67 -> "어는 비";
            case 71, 73, 75, 77 -> "눈";
            case 80, 81, 82 -> "소나기";
            case 85, 86 -> "눈 소나기";
            case 95, 96, 99 -> "뇌우";
            default -> "알 수 없음";
        };
    }
}
