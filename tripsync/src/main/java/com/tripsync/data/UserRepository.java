package com.tripsync.data;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.regex.Pattern;

import com.tripsync.model.AppUser;
import com.tripsync.util.Passwords;

/**
 * 계정 저장소. 비밀번호는 util.Passwords 로 해시한 값과 salt 만 저장한다.
 *
 * 서버가 없으므로 계정은 이 PC 의 tripsync.db 안에만 있다. 한 PC 에서 계정을 여러 개 만들어
 * 로그아웃 / 로그인하며 초대 코드 참여 흐름을 시연할 수 있다.
 */
public final class UserRepository {

    /** 영문 소문자로 시작, 영문 소문자 · 숫자 · 밑줄, 4~20자. */
    private static final Pattern LOGIN_ID = Pattern.compile("^[a-z][a-z0-9_]{3,19}$");

    public static final int MAX_NAME_LENGTH = 20;

    private static final String CURRENT_USER_KEY = "currentUserId";
    private static final String COLUMNS = "user_id, login_id, display_name";

    private UserRepository() {
    }

    // ---- 입력 형식 -------------------------------------------------------------

    public static String normalizeLoginId(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase();
    }

    public static boolean isValidLoginId(String loginId) {
        return LOGIN_ID.matcher(loginId).matches();
    }

    // ---- 가입 · 로그인 ------------------------------------------------------------

    public static boolean isLoginIdTaken(String loginId) {
        return exists("SELECT 1 FROM app_user WHERE login_id = ?", loginId);
    }

    public static boolean isDisplayNameTaken(String displayName) {
        return exists("SELECT 1 FROM app_user WHERE display_name = ?", displayName);
    }

    /** 새 계정을 만든다. 아이디 · 이름 중복은 호출 전에 확인하지만, DB 제약으로도 한 번 더 막는다. */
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

    // ---- 현재 로그인한 사용자 -----------------------------------------------------

    public static Optional<AppUser> currentUser() {
        String raw = SettingRepository.get(CURRENT_USER_KEY);
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        try {
            return findById(Long.parseLong(raw));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    public static long currentUserId() {
        return currentUser()
                .orElseThrow(() -> new IllegalStateException("로그인한 사용자가 없습니다."))
                .id();
    }

    public static void setCurrentUser(long userId) {
        SettingRepository.put(CURRENT_USER_KEY, String.valueOf(userId));
    }

    public static void clearCurrentUser() {
        SettingRepository.delete(CURRENT_USER_KEY);
    }

    public static Optional<AppUser> findById(long userId) {
        String sql = "SELECT " + COLUMNS + " FROM app_user WHERE user_id = ?";

        try (PreparedStatement ps = Database.connection().prepareStatement(sql)) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DataAccessException("계정을 불러오지 못했습니다.", e);
        }
    }

    // ---- 내부 -------------------------------------------------------------------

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
