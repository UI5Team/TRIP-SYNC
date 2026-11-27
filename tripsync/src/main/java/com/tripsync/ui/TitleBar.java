package com.tripsync.ui;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

/**
 * 앱이 직접 그리는 창 제목줄 (Windows 기본 제목줄보다 조금 높고, 앱 상단바와 같은 색).
 *
 * 로고 · 제목 · 최소화 / 최대화 / 닫기 버튼만 그린다. 끌어서 옮기기 · 더블클릭 최대화 · 화면 가장자리에
 * 붙이기 · 위쪽 가장자리로 크기 조절은 WindowChrome 이 Windows 에 "여기는 제목줄" 이라고 알려 주어
 * Windows 가 그대로 처리한다. WindowChrome 을 쓸 수 없으면(Windows 가 아님 등) 숨겨지고 기본 제목줄을 쓴다.
 */
public class TitleBar extends HBox {

    public static final double HEIGHT = 52;
    /** 로그인 · 회원가입 화면의 얇은 제목줄 높이. */
    public static final double COMPACT_HEIGHT = 40;

    // Windows 제목줄 버튼 글꼴의 문자 (글꼴은 CSS: Segoe Fluent Icons / Segoe MDL2 Assets, 같은 코드)
    private static final String MINIMIZE = "\uE921";
    private static final String MAXIMIZE = "\uE922";
    private static final String RESTORE = "\uE923";
    private static final String CLOSE = "\uE8BB";

    private final StackPane minimizeButton;
    private final StackPane maximizeButton;
    private final StackPane closeButton;
    private final Label maximizeGlyph;
    private final javafx.scene.image.ImageView logo = AppIcon.view(26);

    public TitleBar(Stage stage) {
        getStyleClass().add("title-bar");
        setAlignment(Pos.CENTER_LEFT);
        setMinHeight(HEIGHT);
        setPrefHeight(HEIGHT);
        setMaxHeight(HEIGHT);

        // 앱 상단바에 있던 로고 + TripSync 를 이쪽으로 올렸다 (같은 것이 두 번 보이지 않게).
        Label title = new Label("TripSync");
        title.getStyleClass().add("brand-name");
        HBox brand = new HBox(9, logo, title);
        brand.setAlignment(Pos.CENTER_LEFT);
        brand.getStyleClass().add("title-bar-brand");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        minimizeButton = windowButton(MINIMIZE, "최소화", () -> stage.setIconified(true));
        maximizeGlyph = (Label) (maximizeButton = windowButton(MAXIMIZE, "최대화",
                () -> stage.setMaximized(!stage.isMaximized()))).getChildren().get(0);
        closeButton = windowButton(CLOSE, "닫기", stage::close);
        closeButton.getStyleClass().add("window-button-close");

        stage.maximizedProperty().addListener((obs, old, maximized) -> showMaximized(maximized));
        showMaximized(stage.isMaximized());

        getChildren().addAll(brand, spacer, minimizeButton, maximizeButton, closeButton);
    }

    /**
     * 얇은 제목줄(로그인 · 회원가입 화면)과 보통 제목줄을 바꾼다. 끌어서 옮기기 영역은 WindowChrome 이
     * 제목줄의 실제 높이로 판단하므로 함께 바뀐다.
     */
    public void setCompact(boolean compact) {
        double height = compact ? COMPACT_HEIGHT : HEIGHT;
        setMinHeight(height);
        setPrefHeight(height);
        setMaxHeight(height);
        for (StackPane button : new StackPane[] {minimizeButton, maximizeButton, closeButton}) {
            button.setMinSize(compact ? 44 : 48, height);
            button.setPrefSize(compact ? 44 : 48, height);
            button.setMaxSize(compact ? 44 : 48, height);
        }
        logo.setFitWidth(compact ? 20 : 26);
        logo.setFitHeight(compact ? 20 : 26);
        getStyleClass().remove("title-bar-compact");
        if (compact) {
            getStyleClass().add("title-bar-compact");
        }
    }

    /** 이 화면 좌표(장면 기준)가 버튼 위면 true. 버튼이 아닌 곳은 Windows 에 제목줄로 알린다. */
    public boolean isOnButton(double sceneX, double sceneY) {
        for (StackPane button : new StackPane[] {minimizeButton, maximizeButton, closeButton}) {
            if (button.isVisible() && button.localToScene(button.getBoundsInLocal()).contains(sceneX, sceneY)) {
                return true;
            }
        }
        return false;
    }

    private void showMaximized(boolean maximized) {
        maximizeGlyph.setText(maximized ? RESTORE : MAXIMIZE);
        Tooltip.install(maximizeButton, new Tooltip(maximized ? "이전 크기로" : "최대화"));
    }

    private static StackPane windowButton(String glyph, String tooltip, Runnable action) {
        Label icon = new Label(glyph);
        icon.getStyleClass().add("window-button-glyph");
        StackPane button = new StackPane(icon);
        button.getStyleClass().add("window-button");
        button.setMinSize(48, HEIGHT);
        button.setPrefSize(48, HEIGHT);
        button.setMaxSize(48, HEIGHT);
        Tooltip.install(button, new Tooltip(tooltip));
        button.setOnMouseClicked(e -> action.run());
        return button;
    }
}
