package com.tripsync.model;

import java.io.Serializable;

/**
 * 지도 위의 한 점 (WGS84 위도 · 경도). 일정과 후보 장소에 선택적으로 붙는다.
 */
public record GeoPoint(double lat, double lng) implements Serializable {

    private static final long serialVersionUID = 1L;

    public GeoPoint {
        if (Double.isNaN(lat) || lat < -90 || lat > 90 || Double.isNaN(lng) || lng < -180 || lng > 180) {
            throw new IllegalArgumentException("좌표 범위를 벗어났습니다: " + lat + ", " + lng);
        }
    }

    /** DB 의 위도 · 경도 열에서 만든다. 둘 중 하나라도 비어 있으면 null. */
    public static GeoPoint ofNullable(Double lat, Double lng) {
        return lat == null || lng == null ? null : new GeoPoint(lat, lng);
    }

    public String shortText() {
        return String.format("%.4f, %.4f", lat, lng);
    }
}
