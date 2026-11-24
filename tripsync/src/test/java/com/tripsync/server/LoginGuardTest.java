package com.tripsync.server;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

import com.tripsync.data.DataAccessException;

/** 로그인 제한: 5번 틀리면 1분 차단, Funnel 처럼 같은 PC 에서 온 접속은 아이디 기준으로만. */
class LoginGuardTest {

    @Test
    void fiveFailuresBlockTheAccount() {
        String id = "guard-" + System.nanoTime();
        for (int i = 0; i < 5; i++) {
            LoginGuard.checkLogin(id, "203.0.113.10");
            LoginGuard.loginFailed(id, "203.0.113.10");
        }
        assertThrows(DataAccessException.class, () -> LoginGuard.checkLogin(id, "203.0.113.10"));
        assertThrows(DataAccessException.class, () -> LoginGuard.checkLogin(id, "198.51.100.7"),
                "다른 곳에서도 그 아이디는 막힌다");
    }

    @Test
    void anOutsideAddressThatKeepsFailingIsBlockedForOtherAccountsToo() {
        String address = "203.0.113." + (System.nanoTime() % 200 + 20);
        for (int i = 0; i < 5; i++) {
            LoginGuard.loginFailed("guess" + i + "-" + System.nanoTime(), address);
        }
        assertThrows(DataAccessException.class, () -> LoginGuard.checkLogin("someone-else", address));
    }

    @Test
    void localProxyAddressIsNotBlockedAsAWhole() {
        for (int i = 0; i < 6; i++) {
            LoginGuard.loginFailed("local-guess" + i + "-" + System.nanoTime(), "127.0.0.1");
        }
        assertDoesNotThrow(() -> LoginGuard.checkLogin("innocent-" + System.nanoTime(), "127.0.0.1"),
                "Funnel 로 들어온 다른 사용자까지 막지 않는다");
    }

    @Test
    void successClearsTheAccountCounter() {
        String id = "clear-" + System.nanoTime();
        for (int i = 0; i < 4; i++) {
            LoginGuard.loginFailed(id, "127.0.0.1");
        }
        LoginGuard.loginSucceeded(id);
        LoginGuard.loginFailed(id, "127.0.0.1");
        assertDoesNotThrow(() -> LoginGuard.checkLogin(id, "127.0.0.1"));
    }
}
