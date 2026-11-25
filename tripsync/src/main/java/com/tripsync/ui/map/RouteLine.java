package com.tripsync.ui.map;

import java.util.List;

import com.tripsync.model.GeoPoint;

/**
 * 지도에 그릴 이동 구간 하나 (장소 → 다음 장소).
 *
 * @param path    실제 길을 따라가는 점들 (앞 장소에서 시작해 다음 장소에서 끝난다)
 * @param walking 걸어가는 구간이면 점선, 차로 가는 구간이면 실선
 * @param mode    이름표 앞부분 (예: "도보")
 * @param detail  이름표 뒷부분 (예: "12분 · 0.9km")
 */
public record RouteLine(List<GeoPoint> path, boolean walking, String mode, String detail) {
    public RouteLine {
        path = List.copyOf(path);
    }
}
