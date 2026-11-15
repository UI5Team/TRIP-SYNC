package com.tripsync.server.db;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import com.tripsync.data.DataAccessException;
import com.tripsync.net.Messages.FriendOverview;
import com.tripsync.net.Messages.Relation;
import com.tripsync.net.Messages.UserCard;

/**
 * 친구 관계 (friendship). 한 쌍의 사용자 사이에는 한 줄만 둔다.
 * PENDING: requester 가 addressee 에게 요청한 상태 / ACCEPTED: 서로 친구.
 */
public final class FriendStore {

    private static final String PENDING = "PENDING";
    private static final String ACCEPTED = "ACCEPTED";

    /** 나와 함께 속한 모임 수를 함께 센다. */
    private static final String CARD = """
            SELECT u.user_id, u.login_id, u.display_name,
                   (SELECT COUNT(*) FROM group_member a
                      JOIN group_member b ON b.group_id = a.group_id
                     WHERE a.user_id = ? AND b.user_id = u.user_id) AS shared_groups
            FROM app_user u
            """;

    private FriendStore() {
    }

    public static Relation relation(long me, long other) {
        if (me == other) {
            return Relation.SELF;
        }
        String sql = """
                SELECT requester_id, status FROM friendship
                WHERE (requester_id = ? AND addressee_id = ?) OR (requester_id = ? AND addressee_id = ?)
                """;
        try (PreparedStatement ps = Database.connection().prepareStatement(sql)) {
            ps.setLong(1, me);
            ps.setLong(2, other);
            ps.setLong(3, other);
            ps.setLong(4, me);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Relation.NONE;
                }
                if (ACCEPTED.equals(rs.getString("status"))) {
                    return Relation.FRIEND;
                }
                return rs.getLong("requester_id") == me ? Relation.REQUEST_SENT : Relation.REQUEST_RECEIVED;
            }
        } catch (SQLException e) {
            throw new DataAccessException("친구 관계를 확인하지 못했습니다.", e);
        }
    }

    public static UserCard card(long me, long userId) {
        try (PreparedStatement ps = Database.connection().prepareStatement(CARD + " WHERE u.user_id = ?")) {
            ps.setLong(1, me);
            ps.setLong(2, userId);
            List<UserCard> cards = readCards(ps);
            if (cards.isEmpty()) {
                throw new DataAccessException("사용자를 찾지 못했습니다.");
            }
            return cards.get(0);
        } catch (SQLException e) {
            throw new DataAccessException("사용자 정보를 불러오지 못했습니다.", e);
        }
    }

    public static void request(long me, long other) {
        String sql = "INSERT INTO friendship (requester_id, addressee_id, status, created_at) VALUES (?, ?, ?, ?)";
        try (PreparedStatement ps = Database.connection().prepareStatement(sql)) {
            ps.setLong(1, me);
            ps.setLong(2, other);
            ps.setString(3, PENDING);
            ps.setString(4, LocalDateTime.now().toString());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("친구 요청을 보내지 못했습니다.", e);
        }
    }

    /** 나에게 온 요청을 수락한다. 수락할 요청이 없으면 false. */
    public static boolean accept(long me, long requester) {
        String sql = "UPDATE friendship SET status = ? WHERE requester_id = ? AND addressee_id = ? AND status = ?";
        try (PreparedStatement ps = Database.connection().prepareStatement(sql)) {
            ps.setString(1, ACCEPTED);
            ps.setLong(2, requester);
            ps.setLong(3, me);
            ps.setString(4, PENDING);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new DataAccessException("친구 요청을 수락하지 못했습니다.", e);
        }
    }

    /** 친구 삭제 · 받은 요청 거절 · 보낸 요청 취소를 모두 이것으로 한다. */
    public static void remove(long me, long other) {
        String sql = """
                DELETE FROM friendship
                WHERE (requester_id = ? AND addressee_id = ?) OR (requester_id = ? AND addressee_id = ?)
                """;
        try (PreparedStatement ps = Database.connection().prepareStatement(sql)) {
            ps.setLong(1, me);
            ps.setLong(2, other);
            ps.setLong(3, other);
            ps.setLong(4, me);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("친구 관계를 정리하지 못했습니다.", e);
        }
    }

    public static FriendOverview overview(long me) {
        List<UserCard> friends = cardsWhere("""
                 WHERE u.user_id IN (
                     SELECT CASE WHEN requester_id = ? THEN addressee_id ELSE requester_id END
                     FROM friendship
                     WHERE status = 'ACCEPTED' AND (requester_id = ? OR addressee_id = ?))
                 ORDER BY u.display_name
                """, me, me, me, me);
        List<UserCard> incoming = cardsWhere("""
                 WHERE u.user_id IN (
                     SELECT requester_id FROM friendship WHERE addressee_id = ? AND status = 'PENDING')
                 ORDER BY u.display_name
                """, me, me);
        List<UserCard> outgoing = cardsWhere("""
                 WHERE u.user_id IN (
                     SELECT addressee_id FROM friendship WHERE requester_id = ? AND status = 'PENDING')
                 ORDER BY u.display_name
                """, me, me);
        return new FriendOverview(friends, incoming, outgoing);
    }

    /** 첫 번째 인자는 CARD 의 '나'(함께 속한 모임 수), 나머지는 where 절의 인자. */
    private static List<UserCard> cardsWhere(String where, long... args) {
        try (PreparedStatement ps = Database.connection().prepareStatement(CARD + where)) {
            for (int i = 0; i < args.length; i++) {
                ps.setLong(i + 1, args[i]);
            }
            return readCards(ps);
        } catch (SQLException e) {
            throw new DataAccessException("친구 목록을 불러오지 못했습니다.", e);
        }
    }

    private static List<UserCard> readCards(PreparedStatement ps) throws SQLException {
        List<UserCard> cards = new ArrayList<>();
        try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                cards.add(new UserCard(rs.getLong("user_id"), rs.getString("login_id"),
                        rs.getString("display_name"), rs.getInt("shared_groups")));
            }
        }
        return cards;
    }
}
