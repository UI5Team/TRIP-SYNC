package com.tripsync.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.tripsync.data.DataAccessException;
import com.tripsync.net.Messages.Place;

/** Nominatim 응답 해석 (Gson). 실제 응답 모양을 줄인 예시로 확인한다. */
class PlaceSearchTest {

    private static final String SAMPLE = """
            [
              {"lat": "34.6872", "lon": "135.5254", "name": "오사카성;오사카 성",
               "display_name": "오사카성;오사카 성, 大手通, 中央区, 오사카시, 540-0012, 일본"},
              {"lat": "34.6552", "lon": "135.4294", "name": "",
               "display_name": "海遊館, 1-1-10, 港区, 大阪市, 日本"},
              {"lat": "not-a-number", "lon": "1", "name": "잘못된 항목", "display_name": "x"},
              "문자열은 건너뛴다"
            ]
            """;

    @Test
    void readsNameAddressAndCoordinates() {
        List<Place> places = PlaceSearch.parse(SAMPLE);
        assertEquals(2, places.size(), "좌표가 잘못된 항목과 객체가 아닌 항목은 건너뛴다");

        Place castle = places.get(0);
        assertEquals("오사카성", castle.name(), "여러 표기 중 첫 번째 이름만");
        assertEquals("大手通, 中央区, 오사카시, 540-0012, 일본", castle.address(), "주소 앞의 이름은 뺀다");
        assertEquals(34.6872, castle.location().lat(), 1e-9);
        assertEquals(135.5254, castle.location().lng(), 1e-9);
    }

    @Test
    void usesFirstAddressPartWhenNameIsMissing() {
        Place aquarium = PlaceSearch.parse(SAMPLE).get(1);
        assertEquals("海遊館", aquarium.name());
        assertTrue(aquarium.address().startsWith("1-1-10"));
    }

    @Test
    void emptyResultIsEmptyList() {
        assertTrue(PlaceSearch.parse("[]").isEmpty());
    }

    @Test
    void brokenOrUnexpectedJsonIsAFriendlyError() {
        assertThrows(DataAccessException.class, () -> PlaceSearch.parse("{\"error\": \"rate limited\"}"));
        assertThrows(DataAccessException.class, () -> PlaceSearch.parse("<html>502</html>"));
    }
}
