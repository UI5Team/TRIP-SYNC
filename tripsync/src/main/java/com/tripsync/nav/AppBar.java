package com.tripsync.nav;

import com.tripsync.client.Api;
import com.tripsync.client.ServerConnection;
import com.tripsync.ui.IconView;
import com.tripsync.ui.Icons;
import com.tripsync.ui.SearchBox;
import com.tripsync.ui.ThemeToggle;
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
    private final Label connectionBadge = new Label();
    private final Tooltip connectionTooltip = new Tooltip();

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

        connectionBadge.getStyleClass().add("offline-badge");
        connectionBadge.setTooltip(connectionTooltip);

        userMenu = new UserMenu();

        getChildren().addAll(
                buildBrand(),
                backButton,
                screenTitle,
                leftSpacer,
                searchBox,
                rightSpacer,
                connectionBadge,
                new ThemeToggle(),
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
        refreshConnection();
    }

    /** 서버 연결 상태. 화면을 옮길 때마다 다시 확인한다. */
    private void refreshConnection() {
        ServerConnection connection = Api.connection();
        boolean connected = connection.isConnected();
        connectionBadge.setText(connected ? "● 서버 연결됨" : "● 연결 끊김");
        connectionBadge.getStyleClass().remove("connection-off");
        if (!connected) {
            connectionBadge.getStyleClass().add("connection-off");
        }
        connectionTooltip.setText(connected
                ? "서버 " + connection.address() + " 에 연결되어 있습니다. 같은 서버에 접속한 친구들과 모임 · 일정이 공유됩니다."
                : "서버 " + connection.address() + " 와 연결이 끊겼습니다. 다음 작업 때 다시 연결을 시도합니다.");
    }
}
