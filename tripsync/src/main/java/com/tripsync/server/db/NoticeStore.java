package com.tripsync.server.db;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import com.tripsync.data.DataAccessException;
import com.tripsync.net.Messages.Notice;
import com.tripsync.net.Messages.Push;

/**
 * 사용자별 알림함 (상단 종 아이콘). 친구 요청 · 수락, 모임 초대, 친구가 바꾼 일정 등.
 * 서버에 남겨 두므로 그때 앱을 꺼 두었어도 다음에 로그인하면 볼 수 있다. 사람마다 최근 100개만 둔다.
 */
public final class NoticeStore {

    private static final int KEEP = 100;

    private NoticeStore() {
    }

    public static void add(long userId, Push push) {
        String insert = "INSERT INTO notice (user_id, kind, message, group_id, trip_id, created_at, is_read)"
                + " VALUES (?, ?, ?, ?, ?, ?, 0)";
        String prune = "DELETE FROM notice WHERE user_id = ? AND notice_id NOT IN"
                + " (SELECT notice_id FROM notice WHERE user_id = ? ORDER BY notice_id DESC LIMIT " + KEEP + ")";
        try (PreparedStatement ps = Database.connection().prepareStatement(insert);
             PreparedStatement old = Database.connection().prepareStatement(prune)) {
            ps.setLong(1, userId);
            ps.setString(2, push.kind().name());
            ps.setString(3, push.message());
            ps.setLong(4, push.groupId());
            ps.setLong(5, push.tripId());
            ps.setString(6, LocalDateTime.now().withNano(0).toString());
            ps.executeUpdate();
            old.setLong(1, userId);
            old.setLong(2, userId);
            old.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("알림을 저장하지 못했습니다.", e);
        }
    }

    /** 최근 것부터 limit 개. */
    public static List<Notice> recent(long userId, int limit) {
        String sql = "SELECT notice_id, kind, message, group_id, trip_id, created_at, is_read FROM notice"
                + " WHERE user_id = ? ORDER BY notice_id DESC LIMIT ?";
        List<Notice> notices = new ArrayList<>();
        try (PreparedStatement ps = Database.connection().prepareStatement(sql)) {
            ps.setLong(1, userId);
            ps.setInt(2, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Push.Kind kind;
                    try {
                        kind = Push.Kind.valueOf(rs.getString("kind"));
                    } catch (IllegalArgumentException e) {
                        kind = Push.Kind.CHANGED;
                    }
                    notices.add(new Notice(rs.getLong("notice_id"), kind, rs.getString("message"),
                            rs.getLong("group_id"), rs.getLong("trip_id"),
                            LocalDateTime.parse(rs.getString("created_at")), rs.getInt("is_read") != 0));
                }
            }
            return notices;
        } catch (SQLException e) {
            throw new DataAccessException("알림을 불러오지 못했습니다.", e);
        }
    }

    public static int unreadCount(long userId) {
        try (PreparedStatement ps = Database.connection()
                .prepareStatement("SELECT COUNT(*) FROM notice WHERE user_id = ? AND is_read = 0")) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException e) {
            throw new DataAccessException("알림 수를 확인하지 못했습니다.", e);
        }
    }

    public static void markAllRead(long userId) {
        try (PreparedStatement ps = Database.connection()
                .prepareStatement("UPDATE notice SET is_read = 1 WHERE user_id = ? AND is_read = 0")) {
            ps.setLong(1, userId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("알림을 읽음으로 바꾸지 못했습니다.", e);
        }
    }
}
