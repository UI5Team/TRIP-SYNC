package com.tripsync.ui.map;

import com.tripsync.model.GeoPoint;

import javafx.scene.paint.Color;

/**
 * 지도에 찍는 표시 하나.
 *
 * @param number SCHEDULE 의 순서 번호 (1부터). 다른 종류는 0.
 */
public record MapMarker(long id, Kind kind, GeoPoint point, String title, String subtitle, Color color, int number) {

    public enum Kind {
        /** 일정: 번호 핀 + 이름표, 경로로 이어진다. */
        SCHEDULE,
        /** 위시리스트 후보: 작은 원. 일정 근처의 후보를 한눈에 보게 한다. */
        WISH,
        /** 장소 검색에서 고른 위치. */
        PLACE
    }
}
