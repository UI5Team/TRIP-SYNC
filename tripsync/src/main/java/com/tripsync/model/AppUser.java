package com.tripsync.model;

import java.io.Serializable;

/**
 * 사용자 계정.
 *
 * @param loginId 로그인 아이디. 로그인 기능 이전 버전에서 만든 프로필은 null 이며,
 *                비밀번호가 없으므로 로그인할 수 없다.
 */
public record AppUser(long id, String loginId, String displayName) implements Serializable {

    private static final long serialVersionUID = 1L;

    public boolean hasAccount() {
        return loginId != null && !loginId.isBlank();
    }
}
