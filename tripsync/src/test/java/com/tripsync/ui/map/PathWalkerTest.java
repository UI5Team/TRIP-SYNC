package com.tripsync.ui.map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.tripsync.model.GeoPoint;

/** 동선 재생의 '경로 위 몇 % 지점' 계산. */
class PathWalkerTest {

    private static final GeoPoint A = new GeoPoint(34.0, 135.0);
    private static final GeoPoint B = new GeoPoint(34.0, 135.01);
    private static final GeoPoint C = new GeoPoint(34.0, 135.03);

    @Test
    void lengthMatchesTheHaversineDistance() {
        // 위도 34도에서 경도 0.01도 ≈ 921m
        assertEquals(921, PathWalker.meters(A, B), 2);
        assertEquals(PathWalker.meters(A, B) + PathWalker.meters(B, C), new PathWalker(List.of(A, B, C)).length(), 1e-6);
    }

    @Test
    void pointAtFollowsDistanceNotPointCount() {
        PathWalker walker = new PathWalker(List.of(A, B, C));   // A→B 1칸, B→C 2칸 길이
        assertEquals(A, walker.pointAt(0));
        assertEquals(C, walker.pointAt(1));
        assertEquals(135.015, walker.pointAt(0.5).lng(), 1e-6, "길이의 절반 = 경도 135.015");
        assertEquals(135.01, walker.pointAt(1.0 / 3).lng(), 1e-6, "1/3 지점이 B");
        assertEquals(A, walker.pointAt(-0.2), "범위 밖은 처음 점");
        assertEquals(C, walker.pointAt(1.4), "범위 밖은 끝 점");
    }

    @Test
    void prefixEndsAtTheCurrentPoint() {
        PathWalker walker = new PathWalker(List.of(A, B, C));
        List<GeoPoint> half = walker.prefix(0.5);
        assertEquals(3, half.size(), "A, B, 그리고 지금 위치");
        assertEquals(A, half.get(0));
        assertEquals(B, half.get(1));
        assertEquals(135.015, half.get(2).lng(), 1e-6);
        assertEquals(List.of(A, A), walker.prefix(0), "처음엔 출발점만");
    }

    @Test
    void singlePointAndEmptyPaths() {
        PathWalker one = new PathWalker(List.of(A));
        assertEquals(0, one.length(), 1e-9);
        assertEquals(A, one.pointAt(0.7));
        assertThrows(IllegalArgumentException.class, () -> new PathWalker(List.of()));
    }
}
