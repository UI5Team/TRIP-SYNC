package com.tripsync.server.db;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

import com.tripsync.data.DataAccessException;
import com.tripsync.model.AppUser;

/**
 * 로그인 토큰. 로그인하면 무작위 토큰을 발급하고, 앱은 다시 접속할 때 이 토큰으로 로그인 상태를
 * 이어 간다 ('로그인 상태 유지' 를 켜면 다음 실행 때도). 서버에는 토큰의 SHA-256 해시만 저장하므로
 * DB 파일이 새어도 토큰을 그대로 쓸 수 없다.
 */
public final class TokenStore {

    private static final int TOKEN_BYTES = 32;
    private static final int VALID_DAYS = 30;
    private static final SecureRandom RANDOM = new SecureRandom();

    private TokenStore() {
    }

    public static String issue(long userId) {
        byte[] raw = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        LocalDateTime now = LocalDateTime.now();

        String sql = "INSERT INTO login_token (token_hash, user_id, created_at, expires_at) VALUES (?, ?, ?, ?)";
        try (PreparedStatement ps = Database.connection().prepareStatement(sql)) {
            ps.setString(1, hash(token));
            ps.setLong(2, userId);
            ps.setString(3, now.toString());
            ps.setString(4, now.plusDays(VALID_DAYS).toString());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("로그인 정보를 저장하지 못했습니다.", e);
        }
        return token;
    }

    /** 유효한 토큰이면 그 계정. 만료됐거나 모르는 토큰이면 비어 있다. */
    public static Optional<AppUser> resolve(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String sql = "SELECT user_id, expires_at FROM login_token WHERE token_hash = ?";
        try (PreparedStatement ps = Database.connection().prepareStatement(sql)) {
            ps.setString(1, hash(token));
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                if (LocalDateTime.parse(rs.getString("expires_at")).isBefore(LocalDateTime.now())) {
                    revoke(token);
                    return Optional.empty();
                }
                return UserStore.findById(rs.getLong("user_id"));
            }
        } catch (SQLException e) {
            throw new DataAccessException("로그인 정보를 확인하지 못했습니다.", e);
        }
    }

    public static void revoke(String token) {
        if (token == null) {
            return;
        }
        try (PreparedStatement ps = Database.connection()
                .prepareStatement("DELETE FROM login_token WHERE token_hash = ?")) {
            ps.setString(1, hash(token));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("로그아웃 정보를 저장하지 못했습니다.", e);
        }
    }

    /** 비밀번호를 바꾸면 다른 PC 에 남아 있는 로그인을 모두 끊는다 (지금 쓰는 토큰은 남긴다). */
    public static void revokeOthers(long userId, String keepToken) {
        try (PreparedStatement ps = Database.connection()
                .prepareStatement("DELETE FROM login_token WHERE user_id = ? AND token_hash <> ?")) {
            ps.setLong(1, userId);
            ps.setString(2, keepToken == null ? "" : hash(keepToken));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("로그인 정보를 정리하지 못했습니다.", e);
        }
    }

    private static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
