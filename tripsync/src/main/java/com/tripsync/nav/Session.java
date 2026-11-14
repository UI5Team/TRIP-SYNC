package com.tripsync.nav;

import java.util.Optional;

import com.tripsync.data.DataAccessException;
import com.tripsync.data.SettingRepository;
import com.tripsync.data.UserRepository;
import com.tripsync.model.AppUser;

/**
 * 로그인 상태.
 *
 * - 로그인하면 UserRepository 의 현재 사용자가 그 계정으로 바뀐다. 다른 화면은 지금처럼
 *   UserRepository.currentUserId() 만 쓰면 된다.
 * - '로그인 상태 유지' 를 켜면 계정 번호를 rememberedUserId 설정에 남겨, 다음 실행 때
 *   로그인 화면을 건너뛴다. 로그아웃하면 지운다.
 */
public final class Session {

    private static final String REMEMBER_KEY = "rememberedUserId";

    private static Runnable onLogout;

    private Session() {
    }

    /** 로그아웃했을 때 할 일 (TripSyncApp 이 로그인 화면으로 바꾼다). */
    public static void setOnLogout(Runnable listener) {
        onLogout = listener;
    }

    /** '로그인 상태 유지' 로 저장된 계정이 있으면 그 계정으로 바로 로그인한다. */
    public static Optional<AppUser> restore() {
        try {
            String raw = SettingRepository.get(REMEMBER_KEY);
            if (raw == null || raw.isBlank()) {
                return Optional.empty();
            }
            Optional<AppUser> user = UserRepository.findById(Long.parseLong(raw))
                    .filter(AppUser::hasAccount);
            if (user.isPresent()) {
                UserRepository.setCurrentUser(user.get().id());
            } else {
                SettingRepository.delete(REMEMBER_KEY);
            }
            return user;
        } catch (NumberFormatException | DataAccessException e) {
            return Optional.empty();
        }
    }

    public static void loggedIn(AppUser user, boolean remember) {
        AppContext.clear();
        UserRepository.setCurrentUser(user.id());
        if (remember) {
            SettingRepository.put(REMEMBER_KEY, String.valueOf(user.id()));
        } else {
            SettingRepository.delete(REMEMBER_KEY);
        }
    }

    public static void logout() {
        try {
            SettingRepository.delete(REMEMBER_KEY);
            UserRepository.clearCurrentUser();
        } catch (DataAccessException e) {
            // 설정을 지우지 못해도 화면은 로그인 화면으로 돌아간다.
            System.err.println("[경고] 로그아웃 정보를 저장하지 못했습니다: " + e.getMessage());
        }
        AppContext.clear();
        if (onLogout != null) {
            onLogout.run();
        }
    }
}
