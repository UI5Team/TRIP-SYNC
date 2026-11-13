package com.tripsync.ui;

import javafx.scene.Group;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.SVGPath;

/**
 * 정사각형 칸 안에 SVG 아이콘 하나를 그린다. FXML 에서도 쓸 수 있다.
 *
 * <pre>{@code <IconView glyph="CALENDAR" iconSize="16" styleClass="panel-icon" />}</pre>
 *
 * 색은 CSS 로 정한다: .icon-shape { -fx-fill: ...; }
 */
public class IconView extends StackPane {

    private static final double BASE = 24.0;

    private final SVGPath shape = new SVGPath();
    private Icons.Glyph glyph = Icons.Glyph.TAG;
    private double iconSize = 18;

    public IconView() {
        getStyleClass().add("icon-view");
        shape.getStyleClass().add("icon-shape");
        getChildren().add(new Group(shape));
        setMouseTransparent(true);
        apply();
    }

    public IconView(Icons.Glyph glyph, double iconSize) {
        this();
        setGlyph(glyph);
        setIconSize(iconSize);
    }

    public Icons.Glyph getGlyph() {
        return glyph;
    }

    public void setGlyph(Icons.Glyph glyph) {
        this.glyph = glyph == null ? Icons.Glyph.TAG : glyph;
        apply();
    }

    public double getIconSize() {
        return iconSize;
    }

    public void setIconSize(double iconSize) {
        this.iconSize = iconSize;
        apply();
    }

    private void apply() {
        shape.setContent(glyph.path());
        double scale = iconSize / BASE;
        shape.setScaleX(scale);
        shape.setScaleY(scale);
        setMinSize(iconSize, iconSize);
        setPrefSize(iconSize, iconSize);
        setMaxSize(iconSize, iconSize);
    }
}
