package com.tripsync.server;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.Certificate;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

/**
 * 서버 쪽 TLS (통신 암호화). 인터넷을 거쳐도 비밀번호 · 일정이 그대로 보이지 않게 한다.
 *
 * 처음 켤 때 서버 인증서(자체 서명, EC P-256, 10년)를 DB 파일 옆에 만들어 두고 계속 쓴다.
 * 도메인이나 구매한 인증서가 필요 없다. 앱은 처음 접속할 때 이 인증서의 지문을 기억하고,
 * 나중에 지문이 바뀌면 접속을 거부한다 (client/ServerTrust, SSH 와 같은 방식).
 *
 * 인증서 파일(tripsync-server.p12)을 지우면 새 인증서가 만들어지고, 앱들은 '서버 인증서가 바뀌었다' 는
 * 안내를 보게 된다. 서버를 옮길 때는 DB 파일과 함께 이 파일도 옮긴다.
 */
final class ServerTls {

    static final String KEYSTORE_FILE = "tripsync-server.p12";
    /** 인증서 파일의 암호. 파일 자체는 서버 PC 의 권한으로 지킨다 (서버 계정만 읽을 수 있게). */
    private static final char[] STORE_PASSWORD = "tripsync-server".toCharArray();
    private static final String ALIAS = "tripsync";

    private final SSLContext context;
    private final String fingerprint;
    private final Path keystore;

    private ServerTls(SSLContext context, String fingerprint, Path keystore) {
        this.context = context;
        this.fingerprint = fingerprint;
        this.keystore = keystore;
    }

    /** dataDir 의 인증서를 읽는다. 없으면 JDK 의 keytool 로 새로 만든다. */
    static ServerTls load(Path dataDir) throws IOException {
        Path file = dataDir.resolve(KEYSTORE_FILE);
        if (!Files.isRegularFile(file)) {
            generate(file);
        }
        try (InputStream in = Files.newInputStream(file)) {
            KeyStore store = KeyStore.getInstance("PKCS12");
            store.load(in, STORE_PASSWORD);
            KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            keys.init(store, STORE_PASSWORD);
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(keys.getKeyManagers(), null, null);
            Certificate certificate = store.getCertificate(ALIAS);
            return new ServerTls(context, fingerprint(certificate.getEncoded()), file);
        } catch (GeneralSecurityException e) {
            throw new IOException("서버 인증서를 읽지 못했습니다: " + file + " (" + e.getMessage() + ")", e);
        }
    }

    SSLContext context() {
        return context;
    }

    /** 인증서 지문 (SHA-256). 서버 콘솔에 보여 주고, 앱이 기억하는 값과 같다. */
    String fingerprint() {
        return fingerprint;
    }

    Path keystore() {
        return keystore;
    }

    static String fingerprint(byte[] encodedCertificate) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(encodedCertificate);
            return HexFormat.ofDelimiter(":").withUpperCase().formatHex(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void generate(Path file) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        boolean windows = System.getProperty("os.name", "").toLowerCase().startsWith("windows");
        Path keytool = Path.of(System.getProperty("java.home"), "bin", windows ? "keytool.exe" : "keytool");
        if (!Files.isExecutable(keytool)) {
            throw new IOException("서버 인증서를 만들 keytool 을 찾지 못했습니다: " + keytool
                    + " (JDK 또는 JRE 의 bin 폴더에 있어야 합니다)");
        }
        String password = new String(STORE_PASSWORD);
        Process process = new ProcessBuilder(keytool.toString(), "-genkeypair",
                "-alias", ALIAS, "-keyalg", "EC", "-groupname", "secp256r1", "-sigalg", "SHA256withECDSA",
                "-validity", "3650", "-dname", "CN=TripSync Server",
                "-storetype", "PKCS12", "-keystore", file.toString(),
                "-storepass", password, "-keypass", password)
                .redirectErrorStream(true)
                .start();
        try {
            String output = new String(process.getInputStream().readAllBytes());
            if (!process.waitFor(60, TimeUnit.SECONDS) || process.exitValue() != 0 || !Files.isRegularFile(file)) {
                throw new IOException("서버 인증서를 만들지 못했습니다: " + output.trim());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("서버 인증서를 만드는 중 중단되었습니다.", e);
        }
    }
}
