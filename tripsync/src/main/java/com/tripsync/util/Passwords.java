package com.tripsync.util;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * 비밀번호 해시. 비밀번호 원문은 어디에도 저장하지 않는다.
 *
 * PBKDF2-HMAC-SHA256 (JDK 기본 제공, 외부 라이브러리 없음) 에 계정마다 다른 무작위 salt 를 쓴다.
 * 저장 형식은 "pbkdf2_sha256$반복횟수$해시(Base64)" 라서 나중에 반복 횟수를 올려도
 * 기존 계정을 그대로 검증할 수 있다.
 */
public final class Passwords {

    public static final int MIN_LENGTH = 8;

    private static final String ALGORITHM = "PBKDF2WithHmacSHA256";
    private static final String PREFIX = "pbkdf2_sha256";
    private static final int ITERATIONS = 120_000;
    private static final int KEY_BITS = 256;
    private static final int SALT_BYTES = 16;

    private static final SecureRandom RANDOM = new SecureRandom();

    /** DB 에 저장할 값. */
    public record Hashed(String hash, String salt) {
    }

    private Passwords() {
    }

    public static Hashed hash(char[] password) {
        byte[] salt = new byte[SALT_BYTES];
        RANDOM.nextBytes(salt);
        byte[] derived = derive(password, salt, ITERATIONS);
        return new Hashed(
                PREFIX + "$" + ITERATIONS + "$" + Base64.getEncoder().encodeToString(derived),
                Base64.getEncoder().encodeToString(salt));
    }

    public static boolean verify(char[] password, String storedHash, String storedSalt) {
        if (password == null || storedHash == null || storedSalt == null) {
            return false;
        }
        String[] parts = storedHash.split("\\$");
        if (parts.length != 3 || !PREFIX.equals(parts[0])) {
            return false;
        }
        try {
            int iterations = Integer.parseInt(parts[1]);
            byte[] expected = Base64.getDecoder().decode(parts[2]);
            byte[] salt = Base64.getDecoder().decode(storedSalt);
            byte[] actual = derive(password, salt, iterations);
            // 비교에 걸리는 시간으로 정답을 추측할 수 없도록 상수 시간 비교를 쓴다.
            return MessageDigest.isEqual(expected, actual);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static byte[] derive(char[] password, byte[] salt, int iterations) {
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, KEY_BITS);
        try {
            return SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("비밀번호 해시를 만들 수 없습니다: " + ALGORITHM, e);
        } finally {
            spec.clearPassword();
        }
    }

    /** 다 쓴 비밀번호 배열을 지운다. */
    public static void wipe(char[] password) {
        if (password != null) {
            Arrays.fill(password, '\0');
        }
    }
}
