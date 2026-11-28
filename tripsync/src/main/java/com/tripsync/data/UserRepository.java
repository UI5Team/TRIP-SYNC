package com.tripsync.data;

import java.util.Optional;
import java.util.regex.Pattern;

import com.tripsync.client.Api;
import com.tripsync.model.AppUser;
import com.tripsync.net.Op;

/**
 * 로그인한 내 계정. 가입 · 로그인 자체는 nav.Session 이 서버와 처리하고, 여기에는 지금 로그인한
 * 사용자를 기억해 두며 이름 · 비밀번호 변경을 서버에 요청한다.
 */
public final class UserRepository {

    /** 영문 소문자로 시작, 영문 소문자 · 숫자 · 밑줄, 4~20자 (서버도 같은 규칙으로 다시 검사한다). */
    private static final Pattern LOGIN_ID = Pattern.compile("^[a-z][a-z0-9_]{3,19}$");

    public static final int MAX_NAME_LENGTH = 20;

    private static volatile AppUser current;

    private UserRepository() {
    }

    // ---- 입력 형식 -------------------------------------------------------------

    public static String normalizeLoginId(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase();
    }

    public static boolean isValidLoginId(String loginId) {
        return LOGIN_ID.matcher(loginId).matches();
    }

    public static boolean isLoginIdTaken(String loginId) {
        return Boolean.TRUE.equals(Api.call(Op.AUTH_ID_TAKEN, loginId));
    }

    public static boolean isDisplayNameTaken(String displayName) {
        return Boolean.TRUE.equals(Api.call(Op.AUTH_NAME_TAKEN, displayName));
    }

    // ---- 지금 로그인한 사용자 ----------------------------------------------------

    public static Optional<AppUser> currentUser() {
        return Optional.ofNullable(current);
    }

    public static long currentUserId() {
        AppUser user = current;
        if (user == null) {
            throw new IllegalStateException("로그인한 사용자가 없습니다.");
        }
        return user.id();
    }

    public static void setCurrent(AppUser user) {
        current = user;
    }

    public static void clearCurrent() {
        current = null;
    }

    // ---- 내 계정 바꾸기 ------------------------------------------------------------

    public static AppUser rename(String displayName) {
        AppUser updated = Api.call(Op.USER_RENAME, displayName);
        current = updated;
        return updated;
    }

    public static void changePassword(String currentPassword, String newPassword) {
        Api.call(Op.USER_CHANGE_PASSWORD, currentPassword, newPassword);
    }

    /** 회원 탈퇴. 비밀번호가 틀리면 DataAccessException. 되돌릴 수 없다. */
    public static void deleteAccount(String password) {
        Api.call(Op.USER_DELETE, password);
    }
}
