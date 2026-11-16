package com.tripsync.server.db;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Set;

import com.tripsync.data.DataAccessException;

/**
 * 서버 DB (SQLite 파일 하나).
 *
 * 연결은 하나만 열고, 여러 앱이 동시에 접속해도 요청은 LOCK 으로 한 번에 하나씩 처리한다
 * (ClientSession 참고). 모임 단위 여행 앱의 요청량에서는 이 방식으로 충분하고, 트랜잭션이
 * 서로 섞이는 문제를 원천적으로 막는다.
 */
public final class Database {

    /** 모든 DB 작업은 이 객체로 동기화한다. */
    public static final Object LOCK = new Object();

    private static final String SCHEMA_RESOURCE = "/com/tripsync/db/schema.sql";

    private static Connection connection;
    private static Path databasePath;

    private Database() {
    }

    public static void init(Path path) {
        if (connection != null) {
            return;
        }
        try {
            databasePath = path.toAbsolutePath();
            if (databasePath.getParent() != null) {
                Files.createDirectories(databasePath.getParent());
            }

            connection = DriverManager.getConnection("jdbc:sqlite:" + databasePath);

            try (Statement statement = connection.createStatement()) {
                statement.execute("PRAGMA foreign_keys = ON");
            }

            applySchema();
            migrate();

        } catch (SQLException | IOException e) {
            throw new DataAccessException("데이터베이스를 준비하지 못했습니다: " + databasePath, e);
        }
    }

    public static Connection connection() {
        if (connection == null) {
            throw new IllegalStateException("Database.init() 이 먼저 호출되어야 합니다.");
        }
        return connection;
    }

    public static void close() {
        if (connection == null) {
            return;
        }
        try {
            connection.close();
        } catch (SQLException e) {
            System.err.println("[경고] 데이터베이스를 닫는 중 오류: " + e.getMessage());
        } finally {
            connection = null;
        }
    }

    public static Path path() {
        return databasePath;
    }

    private static void applySchema() throws SQLException {
        String sql = readSchema();

        try (Statement statement = connection.createStatement()) {
            for (String rawStatement : stripComments(sql).split(";")) {
                String trimmed = rawStatement.trim();
                if (!trimmed.isEmpty()) {
                    statement.execute(trimmed);
                }
            }
        }
    }

    /**
     * 예전 버전이 만든 DB 파일을 지금 구조로 맞춘다. schema.sql 은 CREATE TABLE IF NOT EXISTS 라서
     * 이미 있는 테이블에는 새 열이 생기지 않기 때문이다. 몇 번을 실행해도 결과가 같다.
     */
    private static void migrate() throws SQLException {
        addColumnIfMissing("app_user", "login_id", "TEXT");
        addColumnIfMissing("app_user", "password_hash", "TEXT");
        addColumnIfMissing("app_user", "password_salt", "TEXT");
        addColumnIfMissing("schedule_item", "created_by",
                "INTEGER REFERENCES app_user(user_id) ON DELETE SET NULL");
        addColumnIfMissing("wishlist_item", "created_by",
                "INTEGER REFERENCES app_user(user_id) ON DELETE SET NULL");
        // 지도: 일정 · 후보 장소의 위치 (선택)
        addColumnIfMissing("schedule_item", "lat", "REAL");
        addColumnIfMissing("schedule_item", "lng", "REAL");
        addColumnIfMissing("wishlist_item", "lat", "REAL");
        addColumnIfMissing("wishlist_item", "lng", "REAL");

        try (Statement statement = connection.createStatement()) {
            // ALTER TABLE 로는 UNIQUE 를 붙일 수 없어서 인덱스로 아이디 중복을 막는다 (NULL 은 여러 개 허용).
            statement.execute("CREATE UNIQUE INDEX IF NOT EXISTS idx_user_login ON app_user(login_id)");
        }
    }

    private static void addColumnIfMissing(String table, String column, String definition) throws SQLException {
        if (columnsOf(table).contains(column)) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
        }
    }

    private static Set<String> columnsOf(String table) throws SQLException {
        Set<String> columns = new HashSet<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (rs.next()) {
                columns.add(rs.getString("name"));
            }
        }
        return columns;
    }

    private static String readSchema() {
        try (InputStream in = Database.class.getResourceAsStream(SCHEMA_RESOURCE)) {
            if (in == null) {
                throw new DataAccessException("스키마 파일을 찾을 수 없습니다: " + SCHEMA_RESOURCE);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new DataAccessException("스키마 파일을 읽지 못했습니다: " + SCHEMA_RESOURCE, e);
        }
    }

    private static String stripComments(String sql) {
        StringBuilder out = new StringBuilder();
        for (String line : sql.split("\\R")) {
            int comment = line.indexOf("--");
            out.append(comment >= 0 ? line.substring(0, comment) : line).append('\n');
        }
        return out.toString();
    }
}
