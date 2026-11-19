package com.tripsync.data;

import java.util.List;

import com.tripsync.client.Api;
import com.tripsync.net.Messages.Notice;
import com.tripsync.net.Op;

/** 알림함 (상단 종). 서버가 사용자별로 보관한다. */
public final class NoticeRepository {

    private NoticeRepository() {
    }

    /** 최근 알림 (최근 것부터, 최대 30개). */
    public static List<Notice> recent() {
        return Api.call(Op.NOTICE_LIST);
    }

    public static int unreadCount() {
        Integer count = Api.call(Op.NOTICE_UNREAD);
        return count == null ? 0 : count;
    }

    public static void markAllRead() {
        Api.call(Op.NOTICE_READ_ALL);
    }
}
