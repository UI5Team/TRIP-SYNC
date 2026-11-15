package com.tripsync.data;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * 이 PC 에만 두는 앱 설정 (서버 주소, 화면 테마, 로그인 상태 유지 토큰).
 *
 * 모임 · 일정 같은 데이터는 서버에 있고, 여기에는 PC 마다 다를 수 있는 값만 둔다.
 * 위치: 사용자 폴더\TripSync\client.properties (지우면 처음 설정으로 돌아간다).
 */
public final class SettingRepository {

    private static final Path FILE = Path.of(System.getProperty("user.home"), "TripSync", "client.properties");

    private static Properties cache;

    private SettingRepository() {
    }

    public static Path file() {
        return FILE;
    }

    /** 저장된 값이 없으면 null. */
    public static synchronized String get(String key) {
        return load().getProperty(key);
    }

    public static synchronized void put(String key, String value) {
        Properties properties = load();
        properties.setProperty(key, value);
        save(properties);
    }

    public static synchronized void delete(String key) {
        Properties properties = load();
        if (properties.remove(key) != null) {
            save(properties);
        }
    }

    private static Properties load() {
        if (cache != null) {
            return cache;
        }
        Properties properties = new Properties();
        if (Files.exists(FILE)) {
            try (Reader reader = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
                properties.load(reader);
            } catch (IOException e) {
                System.err.println("[경고] 앱 설정을 읽지 못했습니다: " + e.getMessage());
            }
        }
        cache = properties;
        return cache;
    }

    private static void save(Properties properties) {
        try {
            Files.createDirectories(FILE.getParent());
            try (Writer writer = Files.newBufferedWriter(FILE, StandardCharsets.UTF_8)) {
                properties.store(writer, "TripSync 앱 설정");
            }
        } catch (IOException e) {
            throw new DataAccessException("앱 설정을 저장하지 못했습니다: " + FILE, e);
        }
    }
}
