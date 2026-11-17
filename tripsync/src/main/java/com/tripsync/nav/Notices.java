package com.tripsync.nav;

import java.time.LocalTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * 상단 종 아이콘에 모아 두는 최근 알림 (친구가 일정을 바꿈, 친구 요청 등).
 * 서버 알림(Push)이 올 때마다 쌓고, 종을 눌러 열면 읽은 것으로 친다.
 * 이 PC 의 앱이 켜져 있는 동안만 보관한다. JavaFX 스레드에서만 쓴다.
 */
public final class Notices {

    public record Notice(LocalTime at, String message) {
    }

    private static final int MAX = 30;

    private static final Deque<Notice> recent = new ArrayDeque<>();
    private static int unread;
    private static Runnable listener = () -> { };

    private Notices() {
    }

    public static void add(String message) {
        if (message == null || message.isBlank()) {
            return;
        }
        recent.addFirst(new Notice(LocalTime.now().withNano(0), message));
        while (recent.size() > MAX) {
            recent.removeLast();
        }
        unread++;
        listener.run();
    }

    /** 최근 것부터. */
    public static List<Notice> recent() {
        return List.copyOf(recent);
    }

    public static int unread() {
        return unread;
    }

    public static void markRead() {
        unread = 0;
        listener.run();
    }

    /** 다른 계정으로 로그인할 때 이전 사용자의 알림을 지운다. */
    public static void clear() {
        recent.clear();
        unread = 0;
        listener.run();
    }

    /** 안 읽은 수가 바뀌면 부른다 (상단바의 숫자 표시). */
    static void setListener(Runnable onChange) {
        listener = onChange == null ? () -> { } : onChange;
    }
}
