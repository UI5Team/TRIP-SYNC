package com.tripsync.ui;

import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;

/** 이름 첫 글자를 색 원 안에 넣은 아바타. 같은 이름은 항상 같은 색이다 (모임 참여자 칩과 같은 규칙). */
public final class Avatar {

    private Avatar() {
    }

    public static StackPane of(String name, double size) {
        String safe = name == null || name.isBlank() ? "?" : name;
        Label initial = new Label(safe.substring(0, 1));
        initial.getStyleClass().add("member-avatar-text");

        StackPane avatar = new StackPane(initial);
        avatar.getStyleClass().addAll("member-avatar", "member-avatar-" + Math.floorMod(safe.hashCode(), 5));
        avatar.setMinSize(size, size);
        avatar.setPrefSize(size, size);
        avatar.setMaxSize(size, size);
        avatar.setStyle("-fx-background-radius: " + (size / 2) + ";");
        return avatar;
    }
}
