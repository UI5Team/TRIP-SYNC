package com.tripsync.nav;

import java.util.Optional;
import java.util.function.Consumer;

import com.tripsync.client.Api;
import com.tripsync.data.DataAccessException;
import com.tripsync.data.SettingRepository;
import com.tripsync.data.UserRepository;
import com.tripsync.model.AppUser;
import com.tripsync.net.Messages.AuthResult;
import com.tripsync.net.Op;

/**
 * 로그인 상태.
 *
 * - 가입 · 로그인은 서버가 확인하고, 성공하면 로그인 토큰을 준다. 앱은 연결이 끊겼다가 다시
 *   접속할 때 이 토큰으로 로그인 상태를 되살린다.
 * - '로그인 상태 유지' 를 켜면 토큰을 이 PC 의 앱 설정에 남겨, 다음 실행 때 로그인 화면을 건너뛴다.
 * - 로그아웃하면 서버의 토큰도 지운다.
 */
public final class Session {

    private static final String REMEMBER_KEY = "rememberToken";

    private static Consumer<String> onLogout;

    private Session() {
    }

    /** 로그아웃했을 때 할 일 (TripSyncApp 이 로그인 화면으로 바꾸고 받은 안내 문구를 띄운다). */
    public static void setOnLogout(Consumer<String> listener) {
        onLogout = listener;
    }

    public static boolean hasRememberedLogin() {
        String token = SettingRepository.get(REMEMBER_KEY);
        return token != null && !token.isBlank();
    }

    /** 아이디 · 비밀번호가 맞으면 로그인한다. 틀리면 비어 있다. 서버에 닿지 않으면 DataAccessException. */
    public static Optional<AppUser> login(String loginId, String password, boolean remember) {
        AuthResult result = Api.call(Op.AUTH_LOGIN, loginId, password);
        if (result == null) {
            return Optional.empty();
        }
        start(result, remember);
        return Optional.of(result.user());
    }

    public static AppUser register(String loginId, String displayName, String password, boolean remember) {
        AuthResult result = Api.call(Op.AUTH_REGISTER, loginId, displayName, password);
        start(result, remember);
        return result.user();
    }

    /**
     * '로그인 상태 유지' 로 저장된 토큰이 있으면 그 계정으로 바로 로그인한다.
     * 토큰이 만료됐으면 지우고, 서버에 닿지 않으면 로그인 화면에서 다시 시도하게 한다.
     */
    public static Optional<AppUser> restore() {
        String token = SettingRepository.get(REMEMBER_KEY);
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        try {
            AuthResult result = Api.call(Op.AUTH_RESUME, token);
            if (result == null) {
                SettingRepository.delete(REMEMBER_KEY);
                return Optional.empty();
            }
            start(result, true);
            return Optional.of(result.user());
        } catch (DataAccessException e) {
            return Optional.empty();
        }
    }

    public static void logout() {
        String token = Api.connection().sessionToken();
        try {
            if (token != null) {
                Api.call(Op.AUTH_LOGOUT, token);
            }
        } catch (DataAccessException e) {
            // 서버에 닿지 않아도 이 PC 에서는 로그아웃한다.
        }
        endLocally("로그아웃했습니다.");
    }

    /** 회원 탈퇴가 끝난 뒤: 서버는 이미 계정과 로그인을 지웠으므로 이 PC 의 기록만 지우고 로그인 화면으로. */
    public static void accountDeleted() {
        endLocally("계정을 삭제했습니다. 그동안 TripSync 를 써 주셔서 감사합니다.");
    }

    private static void endLocally(String message) {
        try {
            SettingRepository.delete(REMEMBER_KEY);
        } catch (DataAccessException e) {
            System.err.println("[경고] " + e.getMessage());
        }
        Api.connection().setSessionToken(null);
        UserRepository.clearCurrent();
        AppContext.clear();
        if (onLogout != null) {
            onLogout.accept(message);
        }
    }

    /**
     * 다른 서버로 옮긴다. 지금 서버에서 로그아웃한 뒤 새 주소를 저장하고 로그인 화면으로 돌아간다
     * (계정과 데이터는 서버마다 따로 있기 때문).
     */
    public static void switchServer(String host, int port) {
        String token = Api.connection().sessionToken();
        try {
            if (token != null) {
                Api.call(Op.AUTH_LOGOUT, token);
            }
        } catch (DataAccessException e) {
            // 예전 서버에 닿지 않아도 옮긴다.
        }
        Api.saveAddress(host, port);
        Api.configure(host, port);
        logout();
    }

    private static void start(AuthResult result, boolean remember) {
        AppContext.clear();
        UserRepository.setCurrent(result.user());
        Api.connection().setSessionToken(result.token());
        if (remember) {
            SettingRepository.put(REMEMBER_KEY, result.token());
        } else {
            SettingRepository.delete(REMEMBER_KEY);
        }
    }
}
