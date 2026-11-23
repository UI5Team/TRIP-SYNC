package com.tripsync.controller;

import java.util.Optional;
import java.util.function.Consumer;

import com.tripsync.client.Api;
import com.tripsync.client.ServerConnection;
import com.tripsync.client.ServerTrust;
import com.tripsync.data.DataAccessException;
import com.tripsync.data.UserRepository;
import com.tripsync.model.AppUser;
import com.tripsync.nav.Session;
import com.tripsync.ui.Dialogs;
import com.tripsync.util.Passwords;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.layout.VBox;

/**
 * 로그인 · 회원가입.
 *
 * 입력 오류는 다른 화면과 같은 방식으로 해당 칸 바로 아래에 보여 주고, 아이디/비밀번호가
 * 틀린 경우처럼 칸 하나를 집을 수 없는 오류는 버튼 위 상자에 보여 준다.
 */
public class LoginController {

    private enum Mode { LOGIN, SIGNUP }

    @FXML private Button loginTab;
    @FXML private Button signupTab;

    @FXML private TextField loginIdField;
    @FXML private Label loginIdError;
    @FXML private VBox nameBox;
    @FXML private TextField nameField;
    @FXML private Label nameError;
    @FXML private PasswordField passwordField;
    @FXML private Label passwordError;
    @FXML private VBox confirmBox;
    @FXML private PasswordField confirmField;
    @FXML private Label confirmError;

    @FXML private CheckBox rememberCheck;
    @FXML private Label formError;
    @FXML private Button submitButton;
    @FXML private Label switchHint;
    @FXML private Button switchButton;

    @FXML private Label serverLabel;
    @FXML private Button serverEditButton;
    @FXML private VBox serverBox;
    @FXML private TextField hostField;
    @FXML private TextField portField;
    @FXML private Button serverSaveButton;
    @FXML private Label serverStatus;

    private Mode mode = Mode.LOGIN;
    /** 이번 제출에서 첫 번째 오류 칸으로 포커스를 옮겼는지. */
    private boolean errorFocused;
    private Consumer<AppUser> onSuccess = user -> { };

    @FXML
    private void initialize() {
        loginTab.setOnAction(e -> setMode(Mode.LOGIN));
        signupTab.setOnAction(e -> setMode(Mode.SIGNUP));
        switchButton.setOnAction(e -> setMode(mode == Mode.LOGIN ? Mode.SIGNUP : Mode.LOGIN));
        submitButton.setOnAction(e -> submit());

        clearOnEdit(loginIdField, loginIdError);
        clearOnEdit(nameField, nameError);
        clearOnEdit(passwordField, passwordError);
        clearOnEdit(confirmField, confirmError);

        serverEditButton.setOnAction(e -> show(serverBox, !serverBox.isVisible()));
        serverSaveButton.setOnAction(e -> saveServerAddress());
        hostField.setOnAction(e -> {
            e.consume();   // Enter 가 로그인 버튼까지 누르지 않게
            saveServerAddress();
        });
        portField.setOnAction(e -> {
            e.consume();
            saveServerAddress();
        });
        refreshServerLabel();

        setMode(Mode.LOGIN);
    }

    public void setOnSuccess(Consumer<AppUser> listener) {
        onSuccess = listener == null ? user -> { } : listener;
    }

    /** 시작할 때 생긴 문제(예: 서버에 닿지 않아 자동 로그인 실패)를 알린다. */
    public void showNotice(String message) {
        showFormError(message);
        if (!Api.connection().isConnected()) {
            show(serverBox, true);
        }
    }

    /** 화면이 붙은 뒤 아이디 칸으로 포커스를 옮긴다. */
    public void focusFirstField() {
        Platform.runLater(loginIdField::requestFocus);
    }

    // ---- 모드 -------------------------------------------------------------------

    private void setMode(Mode newMode) {
        mode = newMode;
        boolean login = mode == Mode.LOGIN;

        show(nameBox, !login);
        show(confirmBox, !login);

        loginTab.getStyleClass().remove("segment-active");
        signupTab.getStyleClass().remove("segment-active");
        (login ? loginTab : signupTab).getStyleClass().add("segment-active");

        loginIdField.setPromptText(login ? "아이디" : "영문 소문자로 시작, 영문 소문자 · 숫자 · _ 4~20자");
        passwordField.setPromptText(login ? "비밀번호" : Passwords.MIN_LENGTH + "자 이상");

        submitButton.setText(login ? "로그인" : "가입하고 시작하기");
        switchHint.setText(login ? "계정이 없나요?" : "이미 계정이 있나요?");
        switchButton.setText(login ? "회원가입" : "로그인");

        passwordField.clear();
        confirmField.clear();
        hideAllErrors();
        Platform.runLater(loginIdField::requestFocus);
    }

    // ---- 제출 -------------------------------------------------------------------

    private void submit() {
        hideAllErrors();
        try {
            if (mode == Mode.LOGIN) {
                handleLogin();
            } else {
                handleSignup();
            }
        } catch (DataAccessException e) {
            showFormError(e.getMessage());
            if (!Api.connection().isConnected()) {
                show(serverBox, true);   // 서버에 닿지 않으면 주소를 바로 고칠 수 있게 연다
            }
        }
    }

    private void handleLogin() {
        String loginId = UserRepository.normalizeLoginId(loginIdField.getText());
        String password = textOf(passwordField);

        boolean ok = true;
        if (loginId.isEmpty()) {
            fieldError(loginIdField, loginIdError, "아이디를 입력해 주세요.");
            ok = false;
        }
        if (password.isEmpty()) {
            fieldError(passwordField, passwordError, "비밀번호를 입력해 주세요.");
            ok = false;
        }
        if (!ok) {
            return;
        }

        Optional<AppUser> user = Session.login(loginId, password, rememberCheck.isSelected());

        if (user.isEmpty()) {
            // 어느 쪽이 틀렸는지 알려주면 아이디가 있는지 알아낼 수 있으므로 함께 안내한다.
            passwordField.clear();   // 지우면 '입력 중' 처리로 오류가 닫히므로 먼저 지운다
            showFormError("아이디 또는 비밀번호가 올바르지 않습니다.");
            passwordField.requestFocus();
            return;
        }
        onSuccess.accept(user.get());
    }

    private void handleSignup() {
        String loginId = UserRepository.normalizeLoginId(loginIdField.getText());
        String name = nameField.getText() == null ? "" : nameField.getText().trim();

        boolean ok = validateLoginId(loginId);
        if (name.isEmpty()) {
            fieldError(nameField, nameError, "이름을 입력해 주세요.");
            ok = false;
        } else if (name.length() > UserRepository.MAX_NAME_LENGTH) {
            fieldError(nameField, nameError, "이름은 " + UserRepository.MAX_NAME_LENGTH + "자 이내로 입력해 주세요.");
            ok = false;
        } else if (UserRepository.isDisplayNameTaken(name)) {
            fieldError(nameField, nameError, "이미 사용 중인 이름입니다. 모임에서 구분할 수 있도록 다른 이름을 써 주세요.");
            ok = false;
        }
        ok &= validatePasswords();
        if (!ok) {
            return;
        }

        onSuccess.accept(Session.register(loginId, name, textOf(passwordField), rememberCheck.isSelected()));
    }

    private boolean validateLoginId(String loginId) {
        if (loginId.isEmpty()) {
            fieldError(loginIdField, loginIdError, "아이디를 입력해 주세요.");
            return false;
        }
        if (!UserRepository.isValidLoginId(loginId)) {
            fieldError(loginIdField, loginIdError,
                    "영문 소문자로 시작하고, 영문 소문자 · 숫자 · 밑줄(_)로 4~20자를 입력해 주세요.");
            return false;
        }
        if (UserRepository.isLoginIdTaken(loginId)) {
            fieldError(loginIdField, loginIdError, "이미 사용 중인 아이디입니다.");
            return false;
        }
        return true;
    }

    private boolean validatePasswords() {
        String password = textOf(passwordField);
        String confirm = textOf(confirmField);

        if (password.length() < Passwords.MIN_LENGTH) {
            fieldError(passwordField, passwordError,
                    "비밀번호는 " + Passwords.MIN_LENGTH + "자 이상으로 입력해 주세요.");
            return false;
        }
        if (!password.equals(confirm)) {
            confirmField.clear();
            fieldError(confirmField, confirmError, "비밀번호가 서로 다릅니다. 다시 확인해 주세요.");
            return false;
        }
        return true;
    }

    // ---- 서버 주소 -----------------------------------------------------------------

    private void refreshServerLabel() {
        ServerConnection connection = Api.connection();
        serverLabel.setText(connection.address());
        hostField.setText(connection.host());
        portField.setText(String.valueOf(connection.port()));
    }

    /** 입력한 주소로 접속해 보고, 되면 저장한다. */
    private void saveServerAddress() {
        String host = hostField.getText() == null ? "" : hostField.getText().trim();
        int port;
        try {
            port = Integer.parseInt(portField.getText().trim());
            if (port < 1 || port > 65535) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException | NullPointerException e) {
            serverStatus.setText("포트는 1~65535 사이의 숫자로 입력해 주세요. (팀 서버 443, 이 PC 에서 켠 서버 7070)");
            return;
        }
        if (host.isEmpty()) {
            serverStatus.setText("서버 주소를 입력해 주세요. 서버를 이 PC 에서 켰다면 localhost 입니다.");
            return;
        }

        ServerConnection probe = new ServerConnection(host, port);
        try {
            long ms = probe.ping();
            Api.saveAddress(host, port);
            Api.configure(host, port);
            refreshServerLabel();
            serverStatus.setText("연결됨 (" + ms + "ms). 이 주소를 저장했습니다.");
            show(formError, false);
        } catch (ServerTrust.CertificateChangedException e) {
            // 서버를 새로 설치하면 인증서가 바뀐다. 사용자가 확인하면 새 인증서를 기억하고 다시 시도한다.
            probe.close();
            if (Dialogs.confirm("서버 인증서가 바뀌었습니다",
                    host + ":" + port + " 서버의 인증서가 이 PC 가 기억하는 것과 다릅니다.",
                    "서버를 새로 설치했거나 옮긴 경우라면 새 인증서를 믿어도 됩니다. 그런 적이 없다면 '취소' 를 누르세요. "
                            + "새 인증서 지문: " + e.fingerprint(),
                    "새 인증서 믿기")) {
                ServerTrust.forget(host, port);
                saveServerAddress();
                return;
            }
            serverStatus.setText(e.getMessage());
        } catch (DataAccessException e) {
            serverStatus.setText(e.getMessage());
        } finally {
            probe.close();
        }
    }

    // ---- 오류 표시 ---------------------------------------------------------------

    private void fieldError(Control field, Label label, String message) {
        label.setText(message);
        show(label, true);
        if (!field.getStyleClass().contains("field-error")) {
            field.getStyleClass().add("field-error");
        }
        if (!errorFocused) {
            field.requestFocus();
            errorFocused = true;
        }
    }

    private void showFormError(String message) {
        formError.setText(message);
        show(formError, true);
    }

    private void hideAllErrors() {
        errorFocused = false;
        hideError(loginIdField, loginIdError);
        hideError(nameField, nameError);
        hideError(passwordField, passwordError);
        hideError(confirmField, confirmError);
        show(formError, false);
    }

    private void hideError(Control field, Label label) {
        show(label, false);
        field.getStyleClass().remove("field-error");
    }

    private void clearOnEdit(TextInputControl field, Label label) {
        field.textProperty().addListener((obs, old, now) -> {
            hideError(field, label);
            show(formError, false);
        });
    }

    private static void show(javafx.scene.Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    private static String textOf(TextInputControl field) {
        return field.getText() == null ? "" : field.getText();
    }
}
