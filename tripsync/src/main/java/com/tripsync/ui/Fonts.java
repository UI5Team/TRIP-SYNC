package com.tripsync.ui;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import javafx.scene.text.Font;

/**
 * 앱에 함께 넣은 글꼴(Pretendard, SIL Open Font License)을 불러온다. PC 에 설치돼 있지 않아도
 * 같은 모양으로 보이게 하려는 것이다. CSS 에서는 "Pretendard Medium" · "Pretendard SemiBold" 로 쓴다.
 * 불러오지 못하면 CSS 의 다음 글꼴(맑은 고딕)로 대신 그린다.
 */
public final class Fonts {

    private static final String[] FILES = {
        "/com/tripsync/font/Pretendard-Medium.otf",
        "/com/tripsync/font/Pretendard-SemiBold.otf",
    };

    private static boolean loaded;

    private Fonts() {
    }

    /** 장면을 만들기 전에 한 번 부른다. 불러온 글꼴 이름을 돌려준다. */
    public static synchronized List<String> load() {
        List<String> names = new ArrayList<>();
        if (loaded) {
            return names;
        }
        loaded = true;
        for (String file : FILES) {
            try (InputStream in = Fonts.class.getResourceAsStream(file)) {
                Font font = in == null ? null : Font.loadFont(in, 13);
                if (font == null) {
                    System.err.println("[알림] 글꼴을 불러오지 못했습니다: " + file);
                } else {
                    names.add(font.getName() + " (" + font.getFamily() + ")");
                }
            } catch (IOException e) {
                System.err.println("[알림] 글꼴을 불러오지 못했습니다: " + file + " " + e.getMessage());
            }
        }
        return names;
    }
}
