package com.tripsync.server;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.tripsync.data.DataAccessException;

/**
 * 인터넷에 열린 서버를 위한 최소한의 보호.
 * - 같은 아이디나 같은 주소(IP)에서 10분 안에 로그인을 5번 틀리면 1분 동안 로그인을 막는다.
 * - 같은 주소에서 1시간에 가입은 10번까지.
 * 서버 메모리에만 두므로 서버를 다시 켜면 초기화된다.
 */
final class LoginGuard {

    private static final int MAX_FAILURES = 5;
    private static final long FAILURE_WINDOW_MS = 10 * 60_000L;
    private static final long LOCK_MS = 60_000L;
    private static final int MAX_REGISTRATIONS = 10;
    private static final long REGISTRATION_WINDOW_MS = 60 * 60_000L;

    private static final Map<String, Deque<Long>> failures = new ConcurrentHashMap<>();
    private static final Map<String, Deque<Long>> registrations = new ConcurrentHashMap<>();

    private LoginGuard() {
    }

    /** 로그인 전에 부른다. 막혀 있으면 남은 시간을 알려 주는 예외. */
    static void checkLogin(String loginId, String address) {
        long now = System.currentTimeMillis();
        for (String key : new String[] {"id:" + loginId, "ip:" + address}) {
            Deque<Long> times = recent(failures, key, FAILURE_WINDOW_MS, now);
            if (times.size() >= MAX_FAILURES) {
                long wait = times.peekLast() + LOCK_MS - now;
                if (wait > 0) {
                    throw new DataAccessException("로그인을 여러 번 실패해 잠시 막았습니다. "
                            + (wait / 1000 + 1) + "초 뒤에 다시 시도해 주세요.");
                }
            }
        }
    }

    static void loginFailed(String loginId, String address) {
        long now = System.currentTimeMillis();
        for (String key : new String[] {"id:" + loginId, "ip:" + address}) {
            Deque<Long> times = recent(failures, key, FAILURE_WINDOW_MS, now);
            synchronized (times) {
                times.addLast(now);
            }
        }
    }

    static void loginSucceeded(String loginId) {
        failures.remove("id:" + loginId);
    }

    /** 가입 전에 부른다. 너무 많으면 예외, 아니면 기록한다. */
    static void checkRegistration(String address) {
        long now = System.currentTimeMillis();
        Deque<Long> times = recent(registrations, "ip:" + address, REGISTRATION_WINDOW_MS, now);
        synchronized (times) {
            if (times.size() >= MAX_REGISTRATIONS) {
                throw new DataAccessException("이 주소에서 가입이 너무 많습니다. 잠시 후 다시 시도해 주세요.");
            }
            times.addLast(now);
        }
    }

    private static Deque<Long> recent(Map<String, Deque<Long>> map, String key, long window, long now) {
        Deque<Long> times = map.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (times) {
            while (!times.isEmpty() && now - times.peekFirst() > window) {
                times.pollFirst();
            }
        }
        return times;
    }
}
