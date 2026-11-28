package com.tripsync;

import java.io.IOException;
import java.net.URL;
import java.util.EnumSet;
import java.util.Set;

import com.tripsync.client.Api;
import com.tripsync.client.ServerConnection;
import com.tripsync.controller.LoginController;
import com.tripsync.data.UserRepository;
import com.tripsync.nav.AppBar;
import com.tripsync.nav.Notices;
import com.tripsync.nav.Route;
import com.tripsync.nav.Router;
import com.tripsync.nav.Session;
import com.tripsync.net.Messages.Push;
import com.tripsync.ui.AppIcon;
import com.tripsync.ui.Fonts;
import com.tripsync.ui.Sidebar;
import com.tripsync.ui.Theme;
import com.tripsync.ui.TitleBar;
import com.tripsync.ui.Toast;
import com.tripsync.ui.WindowChrome;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Rectangle2D;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.stage.Screen;
import javafx.stage.Stage;

/**
 * 앱(클라이언트) 진입점. 데이터는 TripSync 서버(server.ServerMain)에 있고, 앱은 서버에 접속해서 쓴다.
 *
 * 창 하나에 장면(Scene) 하나를 두고, 루트만 '로그인 화면' ↔ '앱 셸(상단바 + 사이드바 + 화면)'
 * 으로 바꿔 끼운다. 로그인할 때마다 셸을 새로 만들어 이전 사용자의 화면이 남지 않게 한다.
 */
public class TripSyncApp extends Application {

    private static final String LOGIN_VIEW = "/com/tripsync/view/login.fxml";

    private static final double PREF_WIDTH = 1360;
    private static final double PREF_HEIGHT = 880;
    private static final double MIN_WIDTH = 1160;
    private static final double MIN_HEIGHT = 720;
    /** 창 테두리 · 제목 표시줄 몫으로 화면에서 남겨 두는 크기. */
    private static final double FRAME_WIDTH = 16;
    private static final double FRAME_HEIGHT = 40;

    /**
     * 친구가 바꾼 내용이 오면 다시 그리는 화면. 입력 중인 내용이 있을 수 있는 화면(일정 편집,
     * 모임 · 여행 만들기, 위시리스트 입력)은 새로 고치지 않고 알림만 보여 준다.
     */
    private static final Set<Route> LIVE_ROUTES = EnumSet.of(
            Route.GROUP_LIST, Route.GROUP_DETAIL, Route.TRIP_DETAIL, Route.FRIENDS);

    private Scene scene;
    /** 창 전체: 위에 앱이 그리는 제목줄, 가운데에 로그인 화면 또는 앱 화면. */
    private final BorderPane frame = new BorderPane();
    private TitleBar titleBar;
    /** 앱 제목줄을 쓰는 중 (로고는 제목줄에, 상단바에서는 숨김). */
    private boolean customTitleBar;
    private AppBar appBar;
    /** 연결이 끊겼다는 알림을 보여 줬다 → 다시 연결되면 알리고 화면을 새로 고친다. */
    private boolean connectionLost;

    @Override
    public void start(Stage stage) {
        Fonts.load();   // 앱에 넣은 글꼴 (사이드바)
        Theme.load();
        Api.configureFromSettings();
        Api.setPushListener(push -> Platform.runLater(() -> onPush(push)));
        Api.setStateListener(state -> Platform.runLater(() -> onConnectionState(state)));

        // 노트북 · 프로젝터처럼 화면이 작으면(배율 150~200% 포함) 기본 크기로 열면 창 아래가 화면
        // 밖으로 나간다. 지금 화면의 작업 영역 안에 들어오도록 줄인다.
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        double fitWidth = Math.max(640, screen.getWidth() - FRAME_WIDTH);
        double fitHeight = Math.max(480, screen.getHeight() - FRAME_HEIGHT);
        titleBar = new TitleBar(stage);
        showTitleBar(false);   // 앱 제목줄을 쓸 수 있을 때만 보인다 (아래 WindowChrome.customize)
        frame.setTop(titleBar);
        scene = new Scene(frame, Math.min(PREF_WIDTH, fitWidth), Math.min(PREF_HEIGHT, fitHeight));
        Theme.attach(scene);

        Session.setOnLogout(message -> {
            showLogin();
            Toast.success(message);
        });

        boolean remembered = Session.hasRememberedLogin();
        if (Session.restore().isPresent()) {
            showMain();
        } else {
            LoginController login = showLogin();
            if (remembered && !Api.connection().isConnected()) {
                login.showNotice("서버(" + Api.connection().address() + ")에 연결할 수 없어 자동 로그인하지 못했습니다. "
                        + "서버가 켜져 있는지 확인한 뒤 다시 로그인해 주세요.");
            }
        }

        stage.setTitle("TripSync");
        AppIcon.install(stage);
        stage.setMinWidth(Math.min(MIN_WIDTH, fitWidth));
        stage.setMinHeight(Math.min(MIN_HEIGHT, fitHeight));
        stage.setScene(scene);
        stage.show();
        keepOnScreen(stage, screen);
        // Windows 기본 제목줄 대신 앱 제목줄(조금 더 높고 로고 · 색이 앱과 같음). 안 되면 기본 제목줄 + 테마 색.
        if (WindowChrome.customize(stage, titleBar)) {
            customTitleBar = true;
            showTitleBar(true);
            if (appBar != null) {
                appBar.setBrandVisible(false);
            }
        } else {
            WindowChrome.follow(stage);
        }
    }

    private void showTitleBar(boolean show) {
        titleBar.setVisible(show);
        titleBar.setManaged(show);
    }

    /** 기본 위치(가운데보다 조금 위)에서 창 아래가 작업 표시줄 밑으로 내려가면 위로 올린다. */
    private static void keepOnScreen(Stage stage, Rectangle2D screen) {
        if (stage.getY() + stage.getHeight() > screen.getMaxY()) {
            stage.setY(Math.max(screen.getMinY(), screen.getMaxY() - stage.getHeight()));
        }
        if (stage.getX() + stage.getWidth() > screen.getMaxX()) {
            stage.setX(Math.max(screen.getMinX(), screen.getMaxX() - stage.getWidth()));
        }
    }

    private LoginController showLogin() {
        URL location = TripSyncApp.class.getResource(LOGIN_VIEW);
        if (location == null) {
            throw new IllegalStateException("로그인 화면을 찾을 수 없습니다: " + LOGIN_VIEW);
        }
        try {
            FXMLLoader loader = new FXMLLoader(location);
            Parent view = loader.load();
            LoginController controller = loader.getController();
            controller.setOnSuccess(user -> {
                showMain();
                Toast.success(user.displayName() + " 님, 환영합니다.");
            });

            frame.setCenter(withToastLayer(view));
            titleBar.setCompact(true);   // 로그인 · 회원가입 화면은 얇은 제목줄
            controller.focusFirstField();
            return controller;
        } catch (IOException e) {
            throw new IllegalStateException("로그인 화면을 불러오지 못했습니다: " + LOGIN_VIEW, e);
        }
    }

    private void showMain() {
        Notices.clear();   // 이전에 로그인했던 사용자의 숫자는 지우고
        appBar = new AppBar();
        appBar.setBrandVisible(!customTitleBar);
        Notices.reload();  // 이 사용자의 안 읽은 알림 수 (꺼져 있던 동안 온 것 포함)
        connectionLost = false;
        Sidebar sidebar = new Sidebar();

        BorderPane body = new BorderPane();
        body.getStyleClass().add("app-body");
        body.setLeft(sidebar);

        BorderPane shell = new BorderPane();
        shell.getStyleClass().add("app-shell");
        shell.setTop(appBar);
        shell.setCenter(body);

        Parent root = withToastLayer(shell);

        Router.init(body, appBar);
        Router.setNavigationListener(sidebar::refresh);
        Router.navigate(Route.GROUP_LIST);

        frame.setCenter(root);
        titleBar.setCompact(false);
    }

    /** 서버 알림: 친구가 일정을 바꿈, 친구 요청을 받음, 모임에 초대됨 등. */
    private void onPush(Push push) {
        if (UserRepository.currentUser().isEmpty() || Router.currentRoute() == null) {
            return;   // 로그인 화면
        }
        if (push.message() != null) {
            // 서버 알림함에 이미 저장됐다. 종 아이콘의 숫자만 올리고(종이 흔들림), 토스트는 띄우지 않는다.
            Notices.arrived();
        }
        if (LIVE_ROUTES.contains(Router.currentRoute())) {
            Router.reload();
        } else {
            Router.refreshChrome();
        }
    }

    /**
     * 서버 연결이 끊기거나 다시 이어졌을 때. 끊긴 동안 친구가 바꾼 내용은 알림이 오지 않았으므로,
     * 다시 연결되면 보고 있던 화면을 새로 고쳐 최신 내용을 가져온다.
     */
    private void onConnectionState(ServerConnection.State state) {
        if (UserRepository.currentUser().isEmpty() || Router.currentRoute() == null || appBar == null) {
            return;   // 로그인 화면
        }
        switch (state) {
            case LOST -> {
                appBar.refreshConnection();
                if (!connectionLost) {
                    connectionLost = true;
                    Toast.warn("서버와 연결이 끊겼습니다. 다시 연결하는 중입니다…");
                }
            }
            case CONNECTED -> {
                appBar.refreshConnection();
                if (connectionLost) {
                    connectionLost = false;
                    Notices.reload();   // 끊긴 동안 온 알림
                    Toast.success("서버에 다시 연결했습니다.");
                    if (LIVE_ROUTES.contains(Router.currentRoute())) {
                        Router.reload();
                    }
                }
            }
            case EXPIRED -> {
                connectionLost = false;
                Session.logout();
                Toast.warn("로그인이 만료되었습니다. 다시 로그인해 주세요.");
            }
        }
    }

    /** 화면 위에 토스트 메시지가 뜰 층을 얹는다. */
    private static Parent withToastLayer(Parent content) {
        StackPane toastLayer = new StackPane();
        Toast.init(toastLayer);
        return new StackPane(content, toastLayer);
    }

    @Override
    public void stop() {
        Api.close();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
