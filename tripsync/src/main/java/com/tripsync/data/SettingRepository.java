package com.tripsync.data;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * app_setting 테이블의 키-값 설정. 로그인한 계정(currentUserId), 로그인 상태 유지
 * (rememberedUserId), 화면 테마(theme) 등을 저장한다.
 */
public final class SettingRepository {

    private SettingRepository() {
    }

    /** 저장된 값이 없으면 null. */
    public static String get(String key) {
        String sql = "SELECT setting_value FROM app_setting WHERE setting_key = ?";

        try (PreparedStatement ps = Database.connection().prepareStatement(sql)) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        } catch (SQLException e) {
            throw new DataAccessException("설정값을 읽지 못했습니다: " + key, e);
        }
    }

    public static void put(String key, String value) {
        String sql = """
                INSERT INTO app_setting (setting_key, setting_value) VALUES (?, ?)
                ON CONFLICT(setting_key) DO UPDATE SET setting_value = excluded.setting_value
                """;

        try (PreparedStatement ps = Database.connection().prepareStatement(sql)) {
            ps.setString(1, key);
            ps.setString(2, value);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("설정값을 저장하지 못했습니다: " + key, e);
        }
    }

    public static void delete(String key) {
        try (PreparedStatement ps = Database.connection()
                .prepareStatement("DELETE FROM app_setting WHERE setting_key = ?")) {
            ps.setString(1, key);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("설정값을 지우지 못했습니다: " + key, e);
        }
    }
}
