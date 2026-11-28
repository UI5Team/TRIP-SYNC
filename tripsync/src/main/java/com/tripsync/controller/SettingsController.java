package com.tripsync.controller;

import com.tripsync.client.Api;
import com.tripsync.client.ServerConnection;
import com.tripsync.data.DataAccessException;
import com.tripsync.data.SettingRepository;
import com.tripsync.data.UserRepository;
import com.tripsync.model.AppUser;
import com.tripsync.nav.RoutedController;
import com.tripsync.nav.Router;
import com.tripsync.nav.Session;
import com.tripsync.ui.Dialogs;
import com.tripsync.ui.Theme;
import com.tripsync.ui.Toast;
import com.tripsync.util.Passwords;

import javafx.beans.InvalidationListener;
import javafx.beans.WeakInvalidationListener;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;

/** 설정: 계정(이름 · 비밀번호), 화면 테마, 접속할 서버, 로그아웃. */
public class SettingsController implements RoutedController {

    @FXML private Label loginIdLabel;
    @FXML private TextField nameField;
    @FXML private Button renameButton;
    @FXML private Label nameError;

    @FXML private PasswordField currentPasswordField;
    @FXML private PasswordField newPasswordField;
    @FXML private PasswordField confirmPasswordField;
    @FXML private Label passwordError;
    @FXML private Button changePasswordButton;

    @FXML private HBox themeBar;

    @FXML private TextField hostField;
    @FXML private TextField portField;
    @FXML private Button testButton;
    @FXML private Button saveServerButton;
    @FXML private Label serverStatus;

    @FXML private Button logoutButton;
    @FXML private PasswordField deletePasswordField;
    @FXML private Button deleteAccountButton;
    @FXML private Label deleteError;
    @FXML private Label appInfo;

    /** 상단바의 테마 버튼으로 바꿔도 이 화면의 선택이 따라 바뀌게 한다. */
    private final InvalidationListener themeListener = obs -> buildThemeBar();

    @FXML
    private void initialize() {
        renameButton.setOnAction(e -> rename());
        nameField.setOnAction(e -> rename());
        nameField.textProperty().addListener((obs, old, now) -> hideError(nameField, nameError));

        changePasswordButton.setOnAction(e -> changePassword());
        for (PasswordField field : new PasswordField[]{currentPasswordField, newPasswordField, confirmPasswordField}) {
            field.textProperty().addListener((obs, old, now) -> hideError(field, passwordError));
        }

        testButton.setOnAction(e -> testServer());
        saveServerButton.setOnAction(e -> saveServer());
        logoutButton.setOnAction(e -> Session.logout());
        deleteAccountButton.setOnAction(e -> deleteAccount());
        deletePasswordField.setOnAction(e -> deleteAccount());
        deletePasswordField.textProperty().addListener((obs, old, now) -> hideError(deletePasswordField, deleteError));

        Theme.darkProperty().addListener(new WeakInvalidationListener(themeListener));
    }

    @Override
    public void onEnter(Object param) {
        AppUser me = UserRepository.currentUser().orElse(null);
        if (me != null) {
            loginIdLabel.setText("@" + me.loginId());
            nameField.setText(me.displayName());
        }

        ServerConnection connection = Api.connection();
        hostField.setText(connection.host());
        portField.setText(String.valueOf(connection.port()));
        serverStatus.setText((connection.isConnected() ? "연결됨: " : "현재 주소: ") + connection.address());

        appInfo.setText("TripSync · 이 PC 의 앱 설정 파일: " + SettingRepository.file());
        buildThemeBar();
    }

    // ---- 계정 --------------------------------------------------------------------

    private void rename() {
        String name = nameField.getText() == null ? "" : nameField.getText().trim();
        if (name.isEmpty()) {
            showError(nameField, nameError, "이름을 입력해 주세요.");
            return;
        }
        if (name.length() > UserRepository.MAX_NAME_LENGTH) {
            showError(nameField, nameError, "이름은 " + UserRepository.MAX_NAME_LENGTH + "자 이내로 입력해 주세요.");
            return;
        }
        try {
            AppUser updated = UserRepository.rename(name);
            Toast.success("이름을 '" + updated.displayName() + "' 으로 바꿨습니다.");
            Router.reload();   // 상단바 이름까지 새로 그린다
        } catch (DataAccessException e) {
            showError(nameField, nameError, e.getMessage());
        }
    }

    private void changePassword() {
        String current = text(currentPasswordField);
        String next = text(newPasswordField);
        String confirm = text(confirmPasswordField);

        if (current.isEmpty()) {
            showError(currentPasswordField, passwordError, "현재 비밀번호를 입력해 주세요.");
            return;
        }
        if (next.length() < Passwords.MIN_LENGTH) {
            showError(newPasswordField, passwordError, "새 비밀번호는 " + Passwords.MIN_LENGTH + "자 이상으로 입력해 주세요.");
            return;
        }
        if (!next.equals(confirm)) {
            confirmPasswordField.clear();
            showError(confirmPasswordField, passwordError, "새 비밀번호가 서로 다릅니다. 다시 확인해 주세요.");
            return;
        }
        try {
            UserRepository.changePassword(current, next);
            currentPasswordField.clear();
            newPasswordField.clear();
            confirmPasswordField.clear();
            Toast.success("비밀번호를 바꿨습니다.");
        } catch (DataAccessException e) {
            currentPasswordField.clear();
            showError(currentPasswordField, passwordError, e.getMessage());
        }
    }

    /** 회원 탈퇴: 비밀번호를 받고, 한 번 더 확인한 뒤 서버에서 계정을 지운다. */
    private void deleteAccount() {
        String password = text(deletePasswordField);
        if (password.isEmpty()) {
            showError(deletePasswordField, deleteError, "확인을 위해 비밀번호를 입력해 주세요.");
            return;
        }
        String name = UserRepository.currentUser().map(AppUser::displayName).orElse("이");
        if (!Dialogs.confirm("회원 탈퇴",
                "'" + name + "' 계정을 삭제합니다. 되돌릴 수 없습니다.",
                "혼자 참여한 모임은 그 여행 · 일정과 함께 삭제되고, 함께하는 모임에서는 나가게 됩니다.",
                "탈퇴")) {
            return;
        }
        try {
            UserRepository.deleteAccount(password);
            deletePasswordField.clear();
            Session.accountDeleted();
        } catch (DataAccessException e) {
            deletePasswordField.clear();
            showError(deletePasswordField, deleteError, e.getMessage());
        }
    }

    // ---- 화면 --------------------------------------------------------------------

    private void buildThemeBar() {
        themeBar.getChildren().clear();
        themeBar.getChildren().add(themeButton("라이트", false));
        themeBar.getChildren().add(themeButton("다크", true));
    }

    private Button themeButton(String text, boolean dark) {
        Button button = new Button(text);
        button.getStyleClass().add("segment");
        if (Theme.isDark() == dark) {
            button.getStyleClass().add("segment-active");
        }
        button.setOnAction(e -> Theme.setDark(dark));
        return button;
    }

    // ---- 서버 --------------------------------------------------------------------

    private void testServer() {
        Address address = readAddress();
        if (address == null) {
            return;
        }
        ServerConnection probe = new ServerConnection(address.host(), address.port());
        try {
            long ms = probe.ping();
            serverStatus.setText("연결됨: " + probe.address() + " (응답 " + ms + "ms)");
        } catch (DataAccessException e) {
            serverStatus.setText(e.getMessage());
        } finally {
            probe.close();
        }
    }

    private void saveServer() {
        Address address = readAddress();
        if (address == null) {
            return;
        }
        ServerConnection current = Api.connection();
        if (current.host().equals(address.host()) && current.port() == address.port()) {
            serverStatus.setText("지금 쓰고 있는 서버와 같은 주소입니다.");
            return;
        }
        if (Dialogs.confirm("서버 바꾸기",
                address.host() + ":" + address.port() + " 서버로 바꿉니다.",
                "계정과 모임 · 일정은 서버마다 따로 있습니다. 지금 서버에서 로그아웃하고, 새 서버에서 다시 로그인해야 합니다.",
                "바꾸기")) {
            Session.switchServer(address.host(), address.port());
        }
    }

    private record Address(String host, int port) {
    }

    private Address readAddress() {
        String host = hostField.getText() == null ? "" : hostField.getText().trim();
        if (host.isEmpty()) {
            serverStatus.setText("서버 주소를 입력해 주세요. 서버를 이 PC 에서 켰다면 localhost 입니다.");
            return null;
        }
        try {
            int port = Integer.parseInt(portField.getText().trim());
            if (port < 1 || port > 65535) {
                throw new NumberFormatException();
            }
            return new Address(host, port);
        } catch (NumberFormatException | NullPointerException e) {
            serverStatus.setText("포트는 1~65535 사이의 숫자로 입력해 주세요. (팀 서버 443, 이 PC 에서 켠 서버 7070)");
            return null;
        }
    }

    // ---- 공통 --------------------------------------------------------------------

    private static String text(TextField field) {
        return field.getText() == null ? "" : field.getText();
    }

    private static void showError(Control field, Label label, String message) {
        label.setText(message);
        show(label, true);
        if (!field.getStyleClass().contains("field-error")) {
            field.getStyleClass().add("field-error");
        }
        field.requestFocus();
    }

    private static void hideError(Control field, Label label) {
        show(label, false);
        field.getStyleClass().remove("field-error");
    }

    private static void show(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }
}
