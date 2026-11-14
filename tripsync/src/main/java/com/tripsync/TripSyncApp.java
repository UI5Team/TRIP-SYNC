package com.tripsync;

import java.io.IOException;
import java.net.URL;

import com.tripsync.controller.LoginController;
import com.tripsync.data.DataAccessException;
import com.tripsync.data.Database;
import com.tripsync.nav.AppBar;
import com.tripsync.nav.Route;
import com.tripsync.nav.Router;
import com.tripsync.nav.Session;
import com.tripsync.ui.Sidebar;
import com.tripsync.ui.Theme;
import com.tripsync.ui.Toast;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

/**
 * 앱 진입점.
 *
 * 창 하나에 장면(Scene) 하나를 두고, 루트만 '로그인 화면' ↔ '앱 셸(상단바 + 사이드바 + 화면)'
 * 으로 바꿔 끼운다. 로그인할 때마다 셸을 새로 만들어 이전 사용자의 화면이 남지 않게 한다.
 */
public class TripSyncApp extends Application {

    private static final String LOGIN_VIEW = "/com/tripsync/view/login.fxml";

    private static final double MIN_WIDTH = 1160;
    private static final double MIN_HEIGHT = 720;

    private Scene scene;

    @Override
    public void start(Stage stage) {
        try {
            Database.init();
            Theme.load();
        } catch (DataAccessException e) {
            showFatalError(e);
            Platform.exit();
            return;
        }

        scene = new Scene(new StackPane(), 1360, 880);
        Theme.attach(scene);

        Session.setOnLogout(() -> {
            showLogin();
            Toast.success("로그아웃했습니다.");
        });

        if (Session.restore().isPresent()) {
            showMain();
        } else {
            showLogin();
        }

        stage.setTitle("TripSync — 함께 만드는 여행 계획");
        stage.setMinWidth(MIN_WIDTH);
        stage.setMinHeight(MIN_HEIGHT);
        stage.setScene(scene);
        stage.show();
    }

    private void showLogin() {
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

            scene.setRoot(withToastLayer(view));
            controller.focusFirstField();
        } catch (IOException e) {
            throw new IllegalStateException("로그인 화면을 불러오지 못했습니다: " + LOGIN_VIEW, e);
        }
    }

    private void showMain() {
        AppBar appBar = new AppBar();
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

        scene.setRoot(root);
    }

    /** 화면 위에 토스트 메시지가 뜰 층을 얹는다. */
    private static Parent withToastLayer(Parent content) {
        StackPane toastLayer = new StackPane();
        Toast.init(toastLayer);
        return new StackPane(content, toastLayer);
    }

    @Override
    public void stop() {
        Database.close();
    }

    private void showFatalError(Throwable error) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("TripSync 를 시작할 수 없습니다");
        alert.setHeaderText("데이터 저장소를 준비하지 못했습니다.");

        Label detail = new Label(error.getMessage()
                + "\n\n저장 위치에 쓰기 권한이 있는지 확인한 뒤 다시 실행해 주세요.");
        detail.setWrapText(true);
        detail.setMaxWidth(420);
        alert.getDialogPane().setContent(detail);

        alert.showAndWait();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
