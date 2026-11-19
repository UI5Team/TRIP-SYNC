package com.tripsync.nav;

import java.util.List;

import com.tripsync.data.DataAccessException;
import com.tripsync.data.NoticeRepository;
import com.tripsync.net.Messages.Notice;

/**
 * 상단 종 아이콘의 안 읽은 알림 수. 알림 자체는 서버의 알림함에 있어서, 앱을 껐다 켜거나 그동안
 * 앱이 꺼져 있었어도 다음 로그인 때 그대로 보인다. JavaFX 스레드에서만 쓴다.
 */
public final class Notices {

    private static int unread;
    private static Runnable listener = () -> { };

    private Notices() {
    }

    /** 로그인 · 다시 연결 직후: 서버에서 안 읽은 수를 다시 받는다. */
    public static void reload() {
        try {
            unread = NoticeRepository.unreadCount();
        } catch (DataAccessException e) {
            unread = 0;
        }
        listener.run();
    }

    /** 서버가 새 알림을 보냈다 (서버 알림함에는 이미 저장됨). */
    public static void arrived() {
        unread++;
        listener.run();
    }

    public static int unread() {
        return unread;
    }

    /** 종을 눌렀을 때: 최근 알림을 받아 오고 모두 읽은 것으로 표시한다. 받아 온 목록은 읽기 전 상태. */
    public static List<Notice> open() {
        List<Notice> notices = NoticeRepository.recent();
        if (notices.stream().anyMatch(notice -> !notice.read())) {
            NoticeRepository.markAllRead();
        }
        unread = 0;
        listener.run();
        return notices;
    }

    public static void clear() {
        unread = 0;
        listener.run();
    }

    /** 안 읽은 수가 바뀌면 부른다 (상단바의 숫자 표시). */
    static void setListener(Runnable onChange) {
        listener = onChange == null ? () -> { } : onChange;
    }
}
