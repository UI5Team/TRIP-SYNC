package com.tripsync.ui;

import java.net.URL;

import com.tripsync.data.DataAccessException;
import com.tripsync.data.SettingRepository;

import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.ObservableList;
import javafx.scene.Scene;
import javafx.scene.control.DialogPane;

/**
 * 라이트 / 다크 테마.
 *
 * app.css 는 모든 색을 .root 의 색 변수(-ts-bg, -ts-ink …)로만 쓴다. dark.css 는 그 변수만
 * 어두운 값으로 다시 정의하므로, 다크 모드는 dark.css 를 스타일시트 목록 끝에 붙였다 떼는 것으로
 * 끝난다. 선택한 테마는 SQLite 의 app_setting(theme) 에 저장되어 다음 실행 때도 유지된다.
 */
public final class Theme {

    private static final String BASE_CSS = "/com/tripsync/css/app.css";
    private static final String DARK_CSS = "/com/tripsync/css/dark.css";
    private static final String SETTING_KEY = "theme";

    private static final SimpleBooleanProperty dark = new SimpleBooleanProperty(false);
    private static Scene mainScene;

    private Theme() {
    }

    /** 저장된 테마를 읽는다. Database.init() 다음에 호출한다. */
    public static void load() {
        try {
            dark.set("dark".equals(SettingRepository.get(SETTING_KEY)));
        } catch (DataAccessException e) {
            dark.set(false);
        }
    }

    /** 메인 창에 스타일시트를 붙인다. 이후 테마를 바꾸면 이 창에 바로 반영된다. */
    public static void attach(Scene scene) {
        mainScene = scene;
        apply(scene.getStylesheets());
    }

    /**
     * 확인 창 등 별도 창의 DialogPane 에도 같은 테마를 입힌다. ts-themed 클래스에도 색 변수가
     * 정의되어 있어서, 대화상자의 장면 구조와 상관없이 변수를 찾을 수 있다.
     */
    public static void styleDialog(DialogPane pane) {
        if (!pane.getStyleClass().contains("ts-themed")) {
            pane.getStyleClass().add("ts-themed");
        }
        apply(pane.getStylesheets());
    }

    public static boolean isDark() {
        return dark.get();
    }

    public static ReadOnlyBooleanProperty darkProperty() {
        return dark;
    }

    public static void toggle() {
        setDark(!isDark());
    }

    public static void setDark(boolean value) {
        dark.set(value);
        if (mainScene != null) {
            apply(mainScene.getStylesheets());
        }
        try {
            SettingRepository.put(SETTING_KEY, value ? "dark" : "light");
        } catch (DataAccessException e) {
            Toast.warn("테마는 바꿨지만 저장하지 못했습니다. 다음 실행 때는 이전 테마로 열립니다.");
        }
    }

    private static void apply(ObservableList<String> sheets) {
        String base = external(BASE_CSS);
        String darkSheet = external(DARK_CSS);

        if (base != null && !sheets.contains(base)) {
            sheets.add(0, base);
        }
        if (darkSheet != null) {
            sheets.remove(darkSheet);
            if (dark.get()) {
                sheets.add(darkSheet);
            }
        }
    }

    private static String external(String resource) {
        URL url = Theme.class.getResource(resource);
        if (url == null) {
            System.err.println("[경고] 스타일시트를 찾지 못했습니다: " + resource);
            return null;
        }
        return url.toExternalForm();
    }
}
