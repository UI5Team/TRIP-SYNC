package com.tripsync.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** 룰렛: 정해 둔 칸에서 정확히 멈추는지 (바늘은 12시, 판은 시계 방향). */
class RouletteMathTest {

    @Test
    void pointerReadsTheSliceUnderTwelveOClock() {
        // 4칸 (90도씩). 회전 0: 바늘 아래는 칸 0 의 시작
        assertEquals(0, RouletteMath.indexAt(0, 4));
        // 판이 시계 방향으로 10도 돌면 바늘 아래에는 마지막 칸의 끝부분이 온다
        assertEquals(3, RouletteMath.indexAt(10, 4));
        assertEquals(2, RouletteMath.indexAt(100, 4));
        assertEquals(3, RouletteMath.indexAt(370, 4), "한 바퀴 더 돌아도 같다");
        assertEquals(1, RouletteMath.indexAt(-100, 4), "반대로 돈 경우");
    }

    @ParameterizedTest
    @ValueSource(ints = {2, 3, 5, 8, 12, 16})
    void spinAlwaysStopsOnTheChosenWinner(int slices) {
        Random random = new Random(slices);
        double rotation = 0;
        for (int round = 0; round < 200; round++) {
            int winner = random.nextInt(slices);
            double offset = 0.15 + random.nextDouble() * 0.7;
            int turns = 5 + random.nextInt(2);
            double end = RouletteMath.targetRotation(rotation, slices, winner, offset, turns);
            assertEquals(winner, RouletteMath.indexAt(end, slices), "round " + round);
            assertTrue(end - rotation >= turns * 360.0, "적어도 정한 바퀴 수만큼 돈다");
            assertTrue(end - rotation < (turns + 1) * 360.0);
            rotation = end;   // 다음 판은 멈춘 자리에서 시작
        }
    }

    @Test
    void easingStartsFastAndEndsExactly() {
        assertEquals(0, RouletteMath.easeOut(0), 1e-12);
        assertEquals(1, RouletteMath.easeOut(1), 1e-12);
        assertEquals(1, RouletteMath.easeOut(2), 1e-12);
        assertTrue(RouletteMath.easeOut(0.25) > 0.6, "처음 1/4 동안 대부분을 돈다");
    }

    @Test
    void invalidSlicesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> RouletteMath.indexAt(0, 0));
        assertThrows(IllegalArgumentException.class, () -> RouletteMath.targetRotation(0, 4, 4, 0.5, 5));
    }
}
