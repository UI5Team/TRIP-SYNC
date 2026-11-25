package com.tripsync.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.tripsync.data.RouteService.DayRoute;
import com.tripsync.data.RouteService.Leg;
import com.tripsync.data.RouteService.Mode;
import com.tripsync.model.GeoPoint;

/** 실제 길 (OSRM): 응답 해석, 구간마다 도보 · 차량 고르기, 표시 글자. 네트워크는 쓰지 않는다. */
class RouteServiceTest {

    private static final GeoPoint AIRPORT = new GeoPoint(34.4347, 135.2440);
    private static final GeoPoint CASTLE = new GeoPoint(34.6873, 135.5259);
    private static final GeoPoint DOTONBORI = new GeoPoint(34.6687, 135.5013);
    private static final GeoPoint KUROMON = new GeoPoint(34.6655, 135.5065);

    /** 실제 응답 모양을 줄인 것 (구간 2개, 단계마다 [경도, 위도] 선). */
    private static final String SAMPLE = """
            {"code": "Ok",
             "routes": [{"distance": 5172.1, "duration": 4175.8, "legs": [
               {"distance": 4355.0, "duration": 3522.0, "steps": [
                  {"geometry": {"type": "LineString", "coordinates": [[135.525783, 34.687191], [135.52, 34.68]]}},
                  {"geometry": {"type": "LineString", "coordinates": [[135.52, 34.68], [135.501294, 34.668701]]}}]},
               {"distance": 817.0, "duration": 654.0, "steps": [
                  {"geometry": {"type": "LineString", "coordinates": [[135.501294, 34.668701], [135.50649, 34.665345]]}}]}
             ]}],
             "waypoints": []}
            """;

    @Test
    void readsLegsAndJoinsStepLinesBetweenThePins() {
        List<Leg> legs = RouteService.parse(SAMPLE, Mode.WALK, List.of(CASTLE, DOTONBORI, KUROMON)).orElseThrow();
        assertEquals(2, legs.size());

        Leg first = legs.get(0);
        assertEquals(Mode.WALK, first.mode());
        assertEquals(4355.0, first.meters(), 1e-9);
        assertEquals(3522.0, first.seconds(), 1e-9);
        assertEquals(CASTLE, first.path().get(0), "핀에서 시작");
        assertEquals(DOTONBORI, first.path().get(first.path().size() - 1), "다음 핀에서 끝");
        assertEquals(5, first.path().size(), "핀 + 길 위의 점 3개(겹친 점은 한 번) + 핀");
        assertEquals(new GeoPoint(34.68, 135.52), first.path().get(2), "[경도, 위도] 순서를 바꿔 읽는다");
    }

    @Test
    void noRouteOrBrokenAnswerIsEmpty() {
        List<GeoPoint> stops = List.of(AIRPORT, CASTLE);
        assertTrue(RouteService.parse("{\"code\":\"NoRoute\",\"message\":\"Impossible route between points\"}",
                Mode.WALK, stops).isEmpty());
        assertTrue(RouteService.parse("<html>502 Bad Gateway</html>", Mode.CAR, stops).isEmpty());
        assertTrue(RouteService.parse(SAMPLE, Mode.CAR, stops).isEmpty(), "구간 수가 장소 수와 맞지 않으면 버린다");
    }

    @Test
    void shortHopsWalkAndTheAirportRideByCar() {
        List<GeoPoint> stops = List.of(AIRPORT, CASTLE, DOTONBORI, KUROMON);
        List<String> asked = new ArrayList<>();
        DayRoute day = RouteService.plan(stops, (mode, part) -> {
            asked.add(mode + " " + part.size());
            if (mode == Mode.CAR) {
                return Optional.of(List.of(leg(Mode.CAR, 51908, 3189), leg(Mode.CAR, 2300, 420),
                        leg(Mode.CAR, 900, 180)));
            }
            // 공항 구간을 빼고 성 → 도톤보리 → 구로몬만 걸어서 묻는다
            return Optional.of(List.of(leg(Mode.WALK, 2100, 1700), leg(Mode.WALK, 817, 654)));
        }).orElseThrow();

        assertEquals(List.of("CAR 4", "WALK 3"), asked, "차량 한 번 + 걸을 만한 구간 묶음 한 번");
        assertEquals(Mode.CAR, day.legs().get(0).mode(), "51km 공항 구간은 차량");
        assertEquals(Mode.CAR, day.legs().get(1).mode(), "걸어서 28분이면 차량");
        assertEquals(Mode.WALK, day.legs().get(2).mode(), "걸어서 11분이면 도보");
        assertEquals(51908 + 2300 + 817, day.totalMeters(), 1e-9);
    }

    @Test
    void whenCarFailsEveryLegIsWalkingAndWhenBothFailThereIsNoRoute() {
        List<GeoPoint> stops = List.of(CASTLE, DOTONBORI);
        DayRoute walkOnly = RouteService.plan(stops, (mode, part) -> mode == Mode.CAR
                ? Optional.empty()
                : Optional.of(List.of(leg(Mode.WALK, 4355, 3522)))).orElseThrow();
        assertEquals(Mode.WALK, walkOnly.legs().get(0).mode());

        assertTrue(RouteService.plan(stops, (mode, part) -> Optional.empty()).isEmpty(), "지도는 직선으로");
    }

    @Test
    void walkingFailureKeepsTheCarLegs() {
        List<GeoPoint> stops = List.of(CASTLE, DOTONBORI);
        DayRoute day = RouteService.plan(stops, (mode, part) -> mode == Mode.CAR
                ? Optional.of(List.of(leg(Mode.CAR, 900, 200)))
                : Optional.empty()).orElseThrow();
        assertEquals(Mode.CAR, day.legs().get(0).mode());
    }

    @Test
    void labelsInKorean() {
        assertEquals("1분", RouteService.duration(20));
        assertEquals("38분", RouteService.duration(38 * 60));
        assertEquals("1시간", RouteService.duration(3600));
        assertEquals("1시간 15분", RouteService.duration(75 * 60));
        assertEquals("850m", RouteService.distance(846));
        assertEquals("1.0km", RouteService.distance(996));
        assertEquals("1.2km", RouteService.distance(1234));
        assertEquals("52km", RouteService.distance(51908));
        assertEquals("12분 · 900m", leg(Mode.WALK, 900, 720).detail());
        assertEquals("총 5.2km · 약 1시간 10분",
                new DayRoute(List.of(leg(Mode.WALK, 4355, 3522), leg(Mode.WALK, 817, 654))).summary());
    }

    private static Leg leg(Mode mode, double meters, double seconds) {
        return new Leg(mode, meters, seconds, List.of(CASTLE, DOTONBORI));
    }
}
