package com.tripsync.ui;

import javafx.beans.InvalidationListener;
import javafx.beans.WeakInvalidationListener;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.StackPane;

/**
 * 라이트 ↔ 다크 전환 버튼. 라이트일 때는 달, 다크일 때는 해 아이콘을 보여 준다.
 * 상단바와 로그인 화면에서 같이 쓴다.
 */
public class ThemeToggle extends StackPane {

    private final IconView icon = Icons.of(Icons.Glyph.MOON, 19);
    private final Tooltip tooltip = new Tooltip();

    /** 로그인할 때마다 상단바가 새로 만들어지므로, 테마 속성에는 약한 참조로 등록한다. */
    private final InvalidationListener themeListener = obs -> sync();

    public ThemeToggle() {
        setId("themeToggle");
        icon.getStyleClass().add("icon-button-glyph");
        getChildren().add(icon);
        getStyleClass().add("icon-button");
        setMinSize(36, 36);
        setPrefSize(36, 36);
        setMaxSize(36, 36);
        Tooltip.install(this, tooltip);

        setOnMouseClicked(e -> Theme.toggle());
        Theme.darkProperty().addListener(new WeakInvalidationListener(themeListener));
        sync();
    }

    private void sync() {
        boolean dark = Theme.isDark();
        icon.setGlyph(dark ? Icons.Glyph.SUN : Icons.Glyph.MOON);
        tooltip.setText(dark ? "라이트 모드로 전환" : "다크 모드로 전환");
    }
}
