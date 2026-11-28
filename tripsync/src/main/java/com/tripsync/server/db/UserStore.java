package com.tripsync.server.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import com.tripsync.data.DataAccessException;
import com.tripsync.model.AppUser;
import com.tripsync.util.Passwords;

/**
 * 계정 (app_user). 비밀번호는 util.Passwords 로 해시한 값과 salt 만 저장한다.
 * 비밀번호 확인은 서버에서만 하므로 해시는 앱으로 나가지 않는다.
 */
public final class UserStore {

    /** 영문 소문자로 시작, 영문 소문자 · 숫자 · 밑줄, 4~20자. 앱도 같은 규칙으로 먼저 검사한다. */
    public static final Pattern LOGIN_ID = Pattern.compile("^[a-z][a-z0-9_]{3,19}$");

    public static final int MAX_NAME_LENGTH = 20;

    private static final String COLUMNS = "user_id, login_id, display_name";

    private UserStore() {
    }

    public static boolean isLoginIdTaken(String loginId) {
        return exists("SELECT 1 FROM app_user WHERE login_id = ?", loginId);
    }

    public static boolean isDisplayNameTaken(String displayName) {
        return exists("SELECT 1 FROM app_user WHERE display_name = ?", displayName);
    }

    public static AppUser register(String loginId, String displayName, char[] password) {
        Passwords.Hashed hashed = Passwords.hash(password);
        String sql = """
                INSERT INTO app_user (login_id, display_name, password_hash, password_salt, created_at)
                VALUES (?, ?, ?, ?, ?)
                """;

        try (PreparedStatement ps = Database.connection()
                .prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {

            ps.setString(1, loginId);
            ps.setString(2, displayName);
            ps.setString(3, hashed.hash());
            ps.setString(4, hashed.salt());
            ps.setString(5, LocalDateTime.now().toString());
            ps.executeUpdate();

            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new DataAccessException("계정 번호를 발급받지 못했습니다.");
                }
                return new AppUser(keys.getLong(1), loginId, displayName);
            }
        } catch (SQLException e) {
            if (isUniqueViolation(e)) {
                throw new DataAccessException("이미 사용 중인 아이디 또는 이름입니다.", e);
            }
            throw new DataAccessException("계정을 만들지 못했습니다.", e);
        }
    }

    /** 아이디와 비밀번호가 맞으면 그 계정을 돌려준다. 어느 쪽이 틀렸는지는 알려주지 않는다. */
    public static Optional<AppUser> authenticate(String loginId, char[] password) {
        String sql = "SELECT " + COLUMNS + ", password_hash, password_salt FROM app_user WHERE login_id = ?";

        try (PreparedStatement ps = Database.connection().prepareStatement(sql)) {
            ps.setString(1, loginId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                boolean ok = Passwords.verify(password,
                        rs.getString("password_hash"), rs.getString("password_salt"));
                return ok ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DataAccessException("로그인 정보를 확인하지 못했습니다.", e);
        }
    }

    public static Optional<AppUser> findById(long userId) {
        return queryOne("SELECT " + COLUMNS + " FROM app_user WHERE user_id = ?", userId);
    }

    public static Optional<AppUser> findByLoginId(String loginId) {
        String sql = "SELECT " + COLUMNS + " FROM app_user WHERE login_id = ?";
        try (PreparedStatement ps = Database.connection().prepareStatement(sql)) {
            ps.setString(1, loginId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DataAccessException("계정을 찾지 못했습니다.", e);
        }
    }

    public static AppUser rename(long userId, String displayName) {
        try (PreparedStatement ps = Database.connection()
                .prepareStatement("UPDATE app_user SET display_name = ? WHERE user_id = ?")) {
            ps.setString(1, displayName);
            ps.setLong(2, userId);
            ps.executeUpdate();
        } catch (SQLException e) {
            if (isUniqueViolation(e)) {
                throw new DataAccessException("이미 사용 중인 이름입니다.", e);
            }
            throw new DataAccessException("이름을 바꾸지 못했습니다.", e);
        }
        return findById(userId).orElseThrow(() -> new DataAccessException("계정을 찾지 못했습니다."));
    }

    /**
     * 회원 탈퇴: 계정을 지운다 (한 트랜잭션, 중간에 실패하면 아무것도 바뀌지 않는다).
     *
     * <p>혼자 참여한 모임은 그 여행 · 일정 · 위시리스트와 함께 지운다 (아무도 볼 수 없는 찌꺼기가 남지 않게).
     * 나머지는 DB 규칙으로 정리된다: 로그인 토큰 · 알림함 · 친구 관계 · 모임 참여 기록은 삭제(ON DELETE CASCADE),
     * 다른 사람과 함께하는 모임에 내가 추가한 일정 · 후보는 남기고 '추가한 사람' 만 비운다(ON DELETE SET NULL).
     * 모임을 만든 사람이 탈퇴하면 그다음으로 먼저 참여한 사람이 만든 사람이 된다 (GroupStore.ownerId).
     *
     * @return 함께 지운 모임 수
     */
    public static int deleteAccount(long userId) {
        Connection conn = Database.connection();
        String soloGroups = "SELECT gm.group_id FROM group_member gm WHERE gm.user_id = ?"
                + " AND (SELECT COUNT(*) FROM group_member other WHERE other.group_id = gm.group_id) = 1";
        try {
            conn.setAutoCommit(false);
            List<Long> solo = new ArrayList<>();
            try (PreparedStatement ps = conn.prepareStatement(soloGroups)) {
                ps.setLong(1, userId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        solo.add(rs.getLong(1));
                    }
                }
            }
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM travel_group WHERE group_id = ?")) {
                for (long groupId : solo) {
                    ps.setLong(1, groupId);
                    ps.executeUpdate();
                }
            }
            int removed;
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM app_user WHERE user_id = ?")) {
                ps.setLong(1, userId);
                removed = ps.executeUpdate();
            }
            if (removed != 1) {
                conn.rollback();
                throw new DataAccessException("계정을 찾지 못했습니다.");
            }
            conn.commit();
            return solo.size();
        } catch (SQLException e) {
            rollbackQuietly(conn);
            throw new DataAccessException("계정을 삭제하지 못했습니다.", e);
        } finally {
            try {
                conn.setAutoCommit(true);
            } catch (SQLException e) {
                System.err.println("[경고] 자동 저장 모드를 되돌리지 못했습니다: " + e.getMessage());
            }
        }
    }

    private static void rollbackQuietly(Connection conn) {
        try {
            conn.rollback();
        } catch (SQLException e) {
            System.err.println("[경고] 되돌리기(rollback) 실패: " + e.getMessage());
        }
    }

    public static void setPassword(long userId, char[] password) {
        Passwords.Hashed hashed = Passwords.hash(password);
        try (PreparedStatement ps = Database.connection().prepareStatement(
                "UPDATE app_user SET password_hash = ?, password_salt = ? WHERE user_id = ?")) {
            ps.setString(1, hashed.hash());
            ps.setString(2, hashed.salt());
            ps.setLong(3, userId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("비밀번호를 바꾸지 못했습니다.", e);
        }
    }

    private static Optional<AppUser> queryOne(String sql, long id) {
        try (PreparedStatement ps = Database.connection().prepareStatement(sql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DataAccessException("계정을 불러오지 못했습니다.", e);
        }
    }

    private static boolean exists(String sql, String value) {
        try (PreparedStatement ps = Database.connection().prepareStatement(sql)) {
            ps.setString(1, value);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            throw new DataAccessException("계정 정보를 확인하지 못했습니다.", e);
        }
    }

    private static AppUser mapRow(ResultSet rs) throws SQLException {
        return new AppUser(rs.getLong("user_id"), rs.getString("login_id"), rs.getString("display_name"));
    }

    static boolean isUniqueViolation(SQLException e) {
        String message = e.getMessage();
        return message != null && message.contains("UNIQUE constraint failed");
    }
}
