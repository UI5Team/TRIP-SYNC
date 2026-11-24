package com.tripsync.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.tripsync.data.WeatherService.Forecast;

/** Open-Meteo 응답 해석 (Gson) · 예보 범위 · 날씨 코드. 네트워크는 쓰지 않는다. */
class WeatherServiceTest {

    private static final String SAMPLE = """
            {"latitude": 34.69, "longitude": 135.53, "timezone": "Asia/Tokyo",
             "daily_units": {"temperature_2m_max": "°C"},
             "daily": {
               "time": ["2026-12-20", "2026-12-21"],
               "weather_code": [2, 61],
               "temperature_2m_max": [14.5, 9.8],
               "temperature_2m_min": [5.1, 3.0],
               "precipitation_probability_max": [0, null]
             }}
            """;

    @Test
    void readsTheRequestedDay() {
        Forecast first = WeatherService.parse(SAMPLE, LocalDate.of(2026, 12, 20)).orElseThrow();
        assertEquals(2, first.code());
        assertEquals("구름 조금", first.description());
        assertEquals(14.5, first.maxC(), 1e-9);
        assertEquals(5.1, first.minC(), 1e-9);
        assertEquals(0, first.rainChance());

        Forecast second = WeatherService.parse(SAMPLE, LocalDate.of(2026, 12, 21)).orElseThrow();
        assertEquals("비", second.description());
        assertNull(second.rainChance(), "강수 확률이 null 이면 없음으로");
    }

    @Test
    void missingDayOrDailyBlockIsEmpty() {
        assertTrue(WeatherService.parse(SAMPLE, LocalDate.of(2026, 12, 25)).isEmpty());
        assertEquals(Optional.empty(), WeatherService.parse("{\"latitude\": 1}", LocalDate.of(2026, 12, 20)));
    }

    @Test
    void brokenJsonIsAFriendlyError() {
        assertThrows(DataAccessException.class, () -> WeatherService.parse("not json", LocalDate.now()));
    }

    @Test
    void forecastRangeIsTodayToFifteenDaysAhead() {
        LocalDate today = LocalDate.of(2026, 11, 28);
        assertTrue(WeatherService.inForecastRange(today, today));
        assertTrue(WeatherService.inForecastRange(today.plusDays(15), today));
        assertFalse(WeatherService.inForecastRange(today.plusDays(16), today));
        assertFalse(WeatherService.inForecastRange(today.minusDays(1), today));
    }

    @Test
    void weatherCodesInKorean() {
        assertEquals("맑음", WeatherService.describe(0));
        assertEquals("흐림", WeatherService.describe(3));
        assertEquals("눈", WeatherService.describe(73));
        assertEquals("뇌우", WeatherService.describe(95));
        assertEquals("알 수 없음", WeatherService.describe(42));
    }
}
