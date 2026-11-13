package com.tripsync.model;

import java.util.Arrays;

/**
 * 일정 · 위시리스트 분류. 아이콘은 ui.Icons.forCategory() 가 정한다
 * (Windows 의 JavaFX 는 이모지를 빈 네모로 그리는 경우가 있어 SVG 아이콘을 쓴다).
 */
public enum Category {

    SIGHT("관광지", "cat-sight"),
    FOOD("맛집", "cat-food"),
    CAFE("카페", "cat-cafe"),
    STAY("숙소", "cat-stay"),
    MOVE("교통", "cat-move"),
    SHOP("쇼핑", "cat-shop"),
    ETC("기타", "cat-etc");

    private final String label;
    private final String styleClass;

    Category(String label, String styleClass) {
        this.label = label;
        this.styleClass = styleClass;
    }

    public String label() {
        return label;
    }

    public String styleClass() {
        return styleClass;
    }

    public static Category fromLabel(String label) {
        return Arrays.stream(values())
                .filter(category -> category.label.equals(label))
                .findFirst()
                .orElse(ETC);
    }

    /** DB 에 저장된 이름(SIGHT 등)을 읽는다. 비어 있거나 모르는 값이면 기타로 본다. */
    public static Category fromName(String name) {
        if (name == null) {
            return ETC;
        }
        return Arrays.stream(values())
                .filter(category -> category.name().equals(name))
                .findFirst()
                .orElse(ETC);
    }
}
