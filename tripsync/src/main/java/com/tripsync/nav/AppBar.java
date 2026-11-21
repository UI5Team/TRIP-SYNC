package com.tripsync.nav;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

import com.tripsync.client.Api;
import com.tripsync.data.DataAccessException;
import com.tripsync.net.Messages.Notice;
import com.tripsync.net.Messages.Push;
import com.tripsync.client.ServerConnection;
import com.tripsync.ui.AppIcon;
import com.tripsync.ui.IconView;
import com.tripsync.ui.Icons;
import com.tripsync.ui.SearchBox;
import com.tripsync.ui.ThemeToggle;
import com.tripsync.ui.UserMenu;

import javafx.animation.RotateTransition;
import javafx.beans.InvalidationListener;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

public class AppBar extends HBox {

    public static final double BRAND_WIDTH = 236;
    private static final double SEARCH_MAX = 520;
    private static final double SEARCH_MIN = 180;
    /** 검색창과 양옆 버튼들 사이에 남길 간격. */
    private static final double SEARCH_GAP = 24;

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

        SearchBox searchBox = new SearchBox();

        connectionBadge.getStyleClass().add("offline-badge");
        connectionBadge.setTooltip(connectionTooltip);

        userMenu = new UserMenu();

        // 왼쪽(뒤로 가기 · 화면 이름)과 오른쪽(연결 · 테마 · 알림 · 설정 · 사용자)은 양 끝에 붙이고,
        // 검색창은 그 위에 겹쳐 상단바 한가운데에 둔다. 양쪽 중 넓은 쪽만큼 비켜서 폭을 정한다.
        HBox left = new HBox(10, backButton, screenTitle);
        left.setAlignment(Pos.CENTER_LEFT);
        left.setMinWidth(Region.USE_PREF_SIZE);
        HBox right = new HBox(10, connectionBadge, new ThemeToggle(), buildBell(),
                iconButton(Icons.Glyph.SETTINGS, "설정", () -> Router.navigate(Route.SETTINGS, "설정")),
                userMenu);
        right.setAlignment(Pos.CENTER_RIGHT);
        right.setMinWidth(Region.USE_PREF_SIZE);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox row = new HBox(10, left, gap, right);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPickOnBounds(false);   // 빈 곳은 아래(검색창)로 클릭이 통과

        StackPane center = new StackPane(row, searchBox);
        StackPane.setAlignment(searchBox, Pos.CENTER);
        HBox.setHgrow(center, Priority.ALWAYS);
        InvalidationListener fitSearch = obs -> {
            double side = Math.max(left.getWidth(), right.getWidth());
            double width = Math.max(SEARCH_MIN, Math.min(SEARCH_MAX, center.getWidth() - 2 * (side + SEARCH_GAP)));
            searchBox.setPrefWidth(width);
            searchBox.setMaxWidth(width);
        };
        center.widthProperty().addListener(fitSearch);
        left.widthProperty().addListener(fitSearch);
        right.widthProperty().addListener(fitSearch);

        getChildren().addAll(brand, center);

        Notices.setListener(this::refreshNotices);
        refreshNotices();
    }

    // ---- 알림 (종) -----------------------------------------------------------------------

    private final Label noticeCount = new Label();
    private final ContextMenu noticeMenu = new ContextMenu();
    private StackPane bell;

    /** 종 아이콘 + 안 읽은 알림 수. 누르면 최근 알림 목록이 열린다. */
    private StackPane buildBell() {
        bell = iconButton(Icons.Glyph.BELL, "최근 알림", this::showNotices);
        noticeCount.getStyleClass().add("notice-count");
        noticeCount.setMouseTransparent(true);
        StackPane.setAlignment(noticeCount, Pos.TOP_RIGHT);
        bell.getChildren().add(noticeCount);
        noticeMenu.getStyleClass().addAll("search-results", "notice-menu");
        noticeMenu.setAutoHide(true);
        return bell;
    }

    private int shownUnread;

    private void refreshNotices() {
        int unread = Notices.unread();
        noticeCount.setText(unread > 9 ? "9+" : String.valueOf(unread));
        noticeCount.setVisible(unread > 0);
        if (unread > shownUnread && bell != null) {
            // 새 알림: 종을 살짝 흔들어 눈에 띄게 한다 (토스트는 띄우지 않는다).
            RotateTransition shake = new RotateTransition(Duration.millis(90), bell);
            shake.setFromAngle(-14);
            shake.setToAngle(14);
            shake.setCycleCount(6);
            shake.setAutoReverse(true);
            shake.setOnFinished(e -> bell.setRotate(0));
            shake.play();
        }
        shownUnread = unread;
    }

    /** 종을 누르면: 서버 알림함의 최근 알림을 보여 주고 모두 읽음으로 표시한다. 알림을 누르면 그 화면으로. */
    private void showNotices() {
        noticeMenu.getItems().clear();
        List<Notice> notices;
        try {
            notices = Notices.open();
        } catch (DataAccessException e) {
            noticeMenu.getItems().add(messageItem("알림을 불러오지 못했습니다. " + e.getMessage()));
            noticeMenu.show(bell, Side.BOTTOM, -320, 6);
            return;
        }

        Label heading = new Label("알림");
        heading.getStyleClass().add("notice-heading");
        Label caption = new Label(notices.isEmpty() ? "" : "최근 " + notices.size() + "개");
        caption.getStyleClass().add("search-result-meta");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox head = new HBox(8, heading, gap, caption);
        head.setAlignment(Pos.CENTER_LEFT);
        head.getStyleClass().add("notice-head");
        head.setPrefWidth(NOTICE_WIDTH);
        CustomMenuItem headItem = new CustomMenuItem(head, false);
        headItem.getStyleClass().add("notice-head-item");
        noticeMenu.getItems().add(headItem);

        if (notices.isEmpty()) {
            noticeMenu.getItems().add(messageItem(
                    "아직 알림이 없습니다. 친구 요청 · 수락, 모임 초대, 친구가 바꾼 일정이 여기에 모입니다."));
        }
        for (Notice notice : notices) {
            noticeMenu.getItems().add(noticeItem(notice));
        }
        noticeMenu.show(bell, Side.BOTTOM, -320, 6);
    }

    private static final double NOTICE_WIDTH = 360;

    private CustomMenuItem noticeItem(Notice notice) {
        Label dot = new Label("●");
        dot.getStyleClass().add(notice.read() ? "notice-dot-read" : "notice-dot");
        dot.setMinWidth(Region.USE_PREF_SIZE);

        Label message = new Label(notice.message());
        message.getStyleClass().add(notice.read() ? "notice-message-read" : "notice-message");
        message.setWrapText(true);
        message.setMinHeight(Region.USE_PREF_SIZE);
        message.setMaxWidth(NOTICE_WIDTH - 40);
        message.setPrefWidth(NOTICE_WIDTH - 40);

        Label time = new Label(when(notice.at()) + (notice.read() ? "" : "  ·  새 알림"));
        time.getStyleClass().add("search-result-meta");

        VBox texts = new VBox(3, message, time);
        HBox row = new HBox(10, dot, texts);
        row.setAlignment(Pos.TOP_LEFT);
        row.getStyleClass().add("notice-row");
        row.setPrefWidth(NOTICE_WIDTH);

        CustomMenuItem item = new CustomMenuItem(row, true);
        item.setOnAction(e -> openNotice(notice));
        return item;
    }

    private CustomMenuItem messageItem(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("search-result-empty");
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        label.setMaxWidth(NOTICE_WIDTH);
        label.setPrefWidth(NOTICE_WIDTH);
        return new CustomMenuItem(label, false);
    }

    /** 알림을 누르면 관련 화면을 연다. */
    private static void openNotice(Notice notice) {
        if (notice.kind() == Push.Kind.FRIEND) {
            Router.navigate(Route.FRIENDS, "친구");
        } else if (notice.tripId() > 0) {
            Router.navigate(Route.TRIP_DETAIL, notice.tripId());
        } else if (notice.groupId() > 0) {
            Router.navigate(Route.GROUP_DETAIL, notice.groupId());
        } else {
            Router.resetTo(Route.GROUP_LIST, null);
        }
    }

    /** 오늘이면 '오후 2:05', 아니면 '11월 27일 14:05'. */
    private static String when(LocalDateTime at) {
        if (at.toLocalDate().equals(LocalDate.now())) {
            return at.format(DateTimeFormatter.ofPattern("a h:mm", Locale.KOREAN));
        }
        return at.format(DateTimeFormatter.ofPattern("M월 d일 HH:mm", Locale.KOREAN));
    }

    private final Region brand = buildBrand();

    /**
     * 앱 제목줄(TitleBar)이 로고를 보여 줄 때는 상단바의 로고를 숨기고, 그 자리부터 뒤로 가기 · 화면 이름을
     * 놓는다 (로고와 TripSync 가 두 번 보이지 않게). 앱 제목줄을 못 쓰면 상단바에 로고를 그대로 둔다.
     */
    public void setBrandVisible(boolean visible) {
        brand.setVisible(visible);
        brand.setManaged(visible);
        getStyleClass().remove("app-bar-compact");
        if (!visible) {
            getStyleClass().add("app-bar-compact");
        }
    }

    private Region buildBrand() {
        // 창 아이콘 · 작업 표시줄과 같은 TripSync 로고
        ImageView mark = AppIcon.view(26);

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

    /** 서버 연결 상태. 화면을 옮길 때와 연결이 끊기거나 다시 이어질 때 다시 확인한다. */
    public void refreshConnection() {
        ServerConnection connection = Api.connection();
        boolean connected = connection.isConnected();
        connectionBadge.setText(connected ? "● 서버 연결됨" : "● 연결 끊김");
        connectionBadge.getStyleClass().remove("connection-off");
        if (!connected) {
            connectionBadge.getStyleClass().add("connection-off");
        }
        connectionTooltip.setText(connected
                ? "서버 " + connection.address() + " 에 연결되어 있습니다. 같은 서버에 접속한 친구들과 모임 · 일정이 공유됩니다."
                : "서버 " + connection.address() + " 와 연결이 끊겼습니다. 몇 초마다 다시 연결을 시도합니다.");
    }
}
