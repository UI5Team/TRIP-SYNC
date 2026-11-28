package com.tripsync.ui;

import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.animation.SequentialTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

public final class Toast {

    private static StackPane layer;
    /** 여러 알림이 겹쳐 그려지지 않도록 아래에서부터 쌓는다. */
    private static VBox stack;
    private static final int MAX_SHOWN = 4;

    private Toast() {
    }

    public static void init(StackPane overlayLayer) {
        layer = overlayLayer;
        layer.setAlignment(Pos.BOTTOM_CENTER);
        layer.setPadding(new Insets(0, 0, 36, 0));

        layer.setMouseTransparent(true);
        stack = new VBox(8);
        stack.setAlignment(Pos.BOTTOM_CENTER);
        stack.setPickOnBounds(false);
        layer.getChildren().setAll(stack);
    }

    public static void success(String message) {
        show(message, "toast-success", 1900);
    }

    public static void warn(String message) {
        show(message, "toast-warn", 2600);
    }

    /** 친구가 보낸 알림: 다른 창을 보고 있었어도 읽을 수 있게 더 오래 둔다. */
    public static void notice(String message) {
        show(message, "toast-notice", 4500);
    }

    private static void show(String message, String styleClass, int stayMs) {
        if (stack == null) {
            return;
        }

        Label toast = new Label(message);
        toast.getStyleClass().addAll("toast", styleClass);
        toast.setWrapText(true);
        toast.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);   // 긴 글이 '…' 로 잘리지 않게
        toast.setMaxWidth(560);
        toast.setOpacity(0);
        if (stack.getChildren().size() >= MAX_SHOWN) {
            stack.getChildren().remove(0);
        }
        stack.getChildren().add(toast);

        FadeTransition in = new FadeTransition(Duration.millis(160), toast);
        in.setToValue(1);

        PauseTransition stay = new PauseTransition(Duration.millis(stayMs));

        FadeTransition out = new FadeTransition(Duration.millis(260), toast);
        out.setToValue(0);

        SequentialTransition sequence = new SequentialTransition(in, stay, out);
        sequence.setOnFinished(e -> stack.getChildren().remove(toast));
        sequence.play();
    }
}
