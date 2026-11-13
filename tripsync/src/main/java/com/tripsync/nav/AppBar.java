package com.tripsync.nav;

import com.tripsync.ui.IconView;
import com.tripsync.ui.Icons;
import com.tripsync.ui.SearchBox;
import com.tripsync.ui.Theme;
import com.tripsync.ui.Toast;
import com.tripsync.ui.UserMenu;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

public class AppBar extends HBox {

    public static final double BRAND_WIDTH = 236;

    private final Button backButton;
    private final Label screenTitle;
    private final UserMenu userMenu;

    public AppBar() {
        getStyleClass().add("app-bar");
        setAlignment(Pos.CENTER_LEFT);
        setSpacing(10);

        backButton = new Button("←");
        backButton.getStyleClass().add("back-button");
        backButton.setOnAction(e -> Router.back());
        backButton.setTooltip(new Tooltip("이전 화면으로"));

        screenTitle = new Label();
        screenTitle.getStyleClass().add("screen-title");

        Region leftSpacer = new Region();
        Region rightSpacer = new Region();
        HBox.setHgrow(leftSpacer, Priority.ALWAYS);
        HBox.setHgrow(rightSpacer, Priority.ALWAYS);

        SearchBox searchBox = new SearchBox();

        Label offlineBadge = new Label("● 오프라인");
        offlineBadge.getStyleClass().add("offline-badge");
        offlineBadge.setTooltip(new Tooltip(
                "인터넷 연결 없이 이 PC 안에만 저장됩니다. 외부 서버로 전송하지 않습니다."));

        userMenu = new UserMenu();

        getChildren().addAll(
                buildBrand(),
                backButton,
                screenTitle,
                leftSpacer,
                searchBox,
                rightSpacer,
                offlineBadge,
                buildThemeToggle(),
                // 알림 기능은 구현 범위에서 제외했으므로 '안 읽은 알림' 빨간 점은 표시하지 않는다.
                iconButton(Icons.Glyph.BELL, "알림",
                        () -> Toast.success("새로운 알림이 없습니다.")),
                iconButton(Icons.Glyph.SETTINGS, "설정",
                        () -> Router.navigate(Route.SETTINGS, "설정")),
                userMenu);
    }

    private Region buildBrand() {
        IconView mark = Icons.of(Icons.Glyph.PLANE, 21);
        mark.getStyleClass().add("brand-mark");

        Label name = new Label("TripSync");
        name.getStyleClass().add("brand-name");

        HBox brand = new HBox(8, mark, name);
        brand.setAlignment(Pos.CENTER_LEFT);
        brand.getStyleClass().add("app-bar-brand");
        brand.setMinWidth(BRAND_WIDTH);
        brand.setPrefWidth(BRAND_WIDTH);
        brand.setMaxWidth(BRAND_WIDTH);
        brand.setOnMouseClicked(e -> Router.resetTo(Route.GROUP_LIST, null));
        return brand;
    }

    /** 라이트 ↔ 다크 전환. 라이트일 때는 달, 다크일 때는 해 아이콘을 보여 준다. */
    private StackPane buildThemeToggle() {
        StackPane button = iconButton(Icons.Glyph.MOON, "", Theme::toggle);
        button.setId("themeToggle");
        IconView icon = (IconView) button.getChildren().get(0);
        Tooltip tooltip = new Tooltip();
        Tooltip.install(button, tooltip);

        Runnable sync = () -> {
            boolean dark = Theme.isDark();
            icon.setGlyph(dark ? Icons.Glyph.SUN : Icons.Glyph.MOON);
            tooltip.setText(dark ? "라이트 모드로 전환" : "다크 모드로 전환");
        };
        Theme.darkProperty().addListener((obs, old, now) -> sync.run());
        sync.run();
        return button;
    }

    private StackPane iconButton(Icons.Glyph glyph, String tooltip, Runnable action) {
        IconView icon = Icons.of(glyph, 19);
        icon.getStyleClass().add("icon-button-glyph");

        StackPane button = new StackPane(icon);
        button.getStyleClass().add("icon-button");
        button.setMinSize(36, 36);
        button.setPrefSize(36, 36);
        button.setMaxSize(36, 36);
        if (!tooltip.isEmpty()) {
            Tooltip.install(button, new Tooltip(tooltip));
        }
        button.setOnMouseClicked(e -> action.run());
        return button;
    }

    public void update(String title, boolean backEnabled) {
        screenTitle.setText(title);
        backButton.setVisible(backEnabled);
        backButton.setManaged(backEnabled);
        userMenu.refresh();
    }
}
