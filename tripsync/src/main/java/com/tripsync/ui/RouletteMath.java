package com.tripsync.ui;

/**
 * 룰렛 각도 계산 (화면과 무관한 순수 계산이라 테스트할 수 있다).
 *
 * <p>바늘은 맨 위(12시)에 고정되어 있고, 판이 시계 방향으로 rotation 도 돌아간다. 회전 0 일 때 칸 i 는 바늘에서
 * 시계 방향으로 [i·s, (i+1)·s) 를 차지한다 (s = 360 / n). 판이 r 만큼 돌면 바늘 아래에는 판의 (−r mod 360) 지점이 온다.
 */
final class RouletteMath {

    private RouletteMath() {
    }

    /** 판이 rotation 도 돌았을 때 바늘 아래에 있는 칸 번호. */
    static int indexAt(double rotation, int slices) {
        if (slices < 1) {
            throw new IllegalArgumentException("칸이 없습니다.");
        }
        double size = 360.0 / slices;
        double underPointer = ((-rotation % 360) + 360) % 360;
        return Math.min(slices - 1, (int) Math.floor(underPointer / size));
    }

    /**
     * winner 칸에서 멈추려면 돌아야 할 최종 각도. 지금 각도에서 시계 방향으로 turns 바퀴 이상 더 돈다.
     *
     * @param offset 그 칸 안에서 멈출 위치 (0~1, 가장자리에 걸치지 않게 보통 0.15~0.85)
     */
    static double targetRotation(double current, int slices, int winner, double offset, int turns) {
        if (winner < 0 || winner >= slices) {
            throw new IllegalArgumentException("없는 칸입니다: " + winner);
        }
        double size = 360.0 / slices;
        double desired = -((winner + offset) * size);
        double extra = (((desired - current) % 360) + 360) % 360;
        return current + turns * 360.0 + extra;
    }

    /** 처음엔 빠르고 끝에서 천천히 멈춘다 (t: 0~1 → 0~1). */
    static double easeOut(double t) {
        double clamped = Math.max(0, Math.min(1, t));
        return 1 - Math.pow(1 - clamped, 4);
    }
}
