package com.tripsync.client;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.HexFormat;
import java.util.Locale;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

import com.tripsync.data.DataAccessException;
import com.tripsync.data.SettingRepository;

/**
 * 앱 쪽 TLS: 서버 인증서를 처음 접속할 때 기억하고(지문), 다음부터는 같은 인증서인지 확인한다.
 * SSH 가 처음 접속한 서버를 기억하는 것과 같은 방식이라 도메인 · 구매한 인증서가 필요 없다.
 * 지문은 이 PC 의 앱 설정(client.properties)에 서버 주소별로 남는다.
 */
public final class ServerTrust {

    private static final String KEY_PREFIX = "serverCert.";

    /** 기억한 지문과 다른 인증서를 받았다. 서버를 새로 설치했거나, 중간에서 누가 가로채는 경우. */
    public static final class ChangedException extends CertificateException {
        private static final long serialVersionUID = 1L;
        private final String host;
        private final int port;
        private final String fingerprint;

        ChangedException(String host, int port, String fingerprint) {
            super("서버 인증서가 예전과 다릅니다.");
            this.host = host;
            this.port = port;
            this.fingerprint = fingerprint;
        }

        public String host() {
            return host;
        }

        public int port() {
            return port;
        }

        public String fingerprint() {
            return fingerprint;
        }
    }

    /** 앱에 보여 줄 오류: 서버 인증서가 바뀌었음. 로그인 화면에서 '새 인증서 믿기' 를 고를 수 있다. */
    public static final class CertificateChangedException extends DataAccessException {
        private static final long serialVersionUID = 1L;
        private final transient ChangedException detail;

        CertificateChangedException(ChangedException detail) {
            super("서버(" + detail.host() + ":" + detail.port() + ")의 인증서가 예전과 다릅니다. "
                    + "서버를 새로 설치했다면 로그인 화면의 서버 '변경' → '연결 확인' 에서 새 인증서를 믿을 수 있습니다. "
                    + "그런 적이 없다면 접속하지 마세요.", detail);
            this.detail = detail;
        }

        public String host() {
            return detail.host();
        }

        public int port() {
            return detail.port();
        }

        public String fingerprint() {
            return detail.fingerprint();
        }
    }

    private ServerTrust() {
    }

    static SSLSocketFactory socketFactory(String host, int port) {
        try {
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, new TrustManager[] {new Pinning(host, port)}, null);
            return context.getSocketFactory();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("TLS 를 준비하지 못했습니다.", e);
        }
    }

    /** 이 서버에 대해 기억한 인증서를 잊는다. 다음 접속 때 새 인증서를 기억한다. */
    public static void forget(String host, int port) {
        SettingRepository.delete(key(host, port));
    }

    /** 이 PC 가 기억하는 이 서버의 인증서 지문 (없으면 null). */
    public static String remembered(String host, int port) {
        return SettingRepository.get(key(host, port));
    }

    static String fingerprint(byte[] encoded) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(encoded);
            return HexFormat.ofDelimiter(":").withUpperCase().formatHex(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String key(String host, int port) {
        return KEY_PREFIX + host.trim().toLowerCase(Locale.ROOT) + ":" + port;
    }

    /** 처음 본 인증서는 기억하고, 기억한 것과 다르면 거부한다. */
    private static final class Pinning implements X509TrustManager {
        private final String host;
        private final int port;

        Pinning(String host, int port) {
            this.host = host;
            this.port = port;
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            if (chain == null || chain.length == 0) {
                throw new CertificateException("서버가 인증서를 보내지 않았습니다.");
            }
            String seen = fingerprint(chain[0].getEncoded());
            String known = remembered(host, port);
            if (known == null) {
                SettingRepository.put(key(host, port), seen);   // 처음 접속: 기억한다
            } else if (!known.equals(seen)) {
                throw new ChangedException(host, port, seen);
            }
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            throw new CertificateException("앱은 클라이언트 인증서를 받지 않습니다.");
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    }
}
