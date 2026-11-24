package com.tripsync.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

import com.tripsync.model.GeoPoint;

/** 비밀번호 해시 · 초대 코드 · 좌표 검사. */
class CoreLogicTest {

    @Test
    void passwordHashVerifiesOnlyTheRightPassword() {
        Passwords.Hashed hashed = Passwords.hash("trip2026!".toCharArray());
        assertTrue(Passwords.verify("trip2026!".toCharArray(), hashed.hash(), hashed.salt()));
        assertFalse(Passwords.verify("trip2027!".toCharArray(), hashed.hash(), hashed.salt()));
        assertFalse(Passwords.verify(null, hashed.hash(), hashed.salt()));
    }

    @Test
    void samePasswordGetsDifferentSaltAndHash() {
        Passwords.Hashed a = Passwords.hash("password1".toCharArray());
        Passwords.Hashed b = Passwords.hash("password1".toCharArray());
        assertNotEquals(a.salt(), b.salt());
        assertNotEquals(a.hash(), b.hash(), "원문이 같아도 저장되는 값은 다르다");
        assertFalse(a.hash().contains("password1"));
    }

    @Test
    void generatedInviteCodesAreValid() {
        for (int i = 0; i < 200; i++) {
            String code = InviteCode.generate();
            assertTrue(InviteCode.isValidFormat(code), code);
            assertTrue(code.startsWith("TS"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {" ts4k7q ", "TS 4K7Q", "ts4K7q"})
    void inviteCodeIgnoresSpacesAndCase(String typed) {
        assertEquals("TS4K7Q", InviteCode.normalize(typed));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "TS", "TS4K7", "AB4K7Q", "TS4K7QQ"})
    void wrongInviteCodesAreRejected(String typed) {
        assertFalse(InviteCode.isValidFormat(typed));
    }

    @Test
    void coordinatesMustBeOnEarth() {
        new GeoPoint(34.6873, 135.5259);
        assertThrows(IllegalArgumentException.class, () -> new GeoPoint(91, 0));
        assertThrows(IllegalArgumentException.class, () -> new GeoPoint(0, 181));
    }
}
