package com.tripsync.server;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.nio.file.Path;
import java.util.Collections;

import com.tripsync.net.Wire;

/**
 * 서버 실행 진입점.
 *
 * <pre>
 *   IntelliJ: ServerMain 우클릭 → Run 'ServerMain.main()'
 *   터미널  : mvn compile exec:java
 *   옵션    : --port 7070  --db C:\경로\tripsync-server.db
 * </pre>
 *
 * 친구들의 앱은 로그인 화면(또는 설정)의 서버 주소에 이 PC 의 IP 와 포트를 넣고 접속한다.
 */
public final class ServerMain {

    private ServerMain() {
    }

    public static void main(String[] args) throws Exception {
        int port = Wire.DEFAULT_PORT;
        Path db = Path.of(System.getProperty("user.home"), "TripSyncServer", "tripsync-server.db");

        for (int i = 0; i + 1 < args.length; i += 2) {
            switch (args[i]) {
                case "--port" -> port = Integer.parseInt(args[i + 1]);
                case "--db" -> db = Path.of(args[i + 1]);
                default -> System.err.println("모르는 옵션: " + args[i]);
            }
        }

        TripSyncServer server = TripSyncServer.start(port, db);

        System.out.println("==============================================");
        System.out.println(" TripSync 서버 실행 중   포트 " + server.port());
        System.out.println(" 데이터 파일: " + db.toAbsolutePath());
        System.out.println(" 친구들은 앱의 서버 주소에 아래 중 하나를 입력하세요:");
        System.out.println("   localhost:" + server.port() + "   (이 PC 에서 실행할 때)");
        for (String address : lanAddresses()) {
            System.out.println("   " + address + ":" + server.port());
        }
        System.out.println(" 통신 암호화(TLS) 인증서 지문 (SHA-256):");
        System.out.println("   " + server.certificateFingerprint());
        System.out.println("   (앱은 처음 접속할 때 이 지문을 기억합니다. 인증서 파일: " + server.certificateFile() + ")");
        System.out.println(" DB 백업: " + db.toAbsolutePath().getParent().resolve("backups") + " (켤 때 · 하루마다, 최근 10개)");
        System.out.println(" 종료: Ctrl+C");
        System.out.println("==============================================");

        Runtime.getRuntime().addShutdownHook(new Thread(server::stop));
        Thread.currentThread().join();
    }

    private static java.util.List<String> lanAddresses() {
        java.util.List<String> result = new java.util.ArrayList<>();
        try {
            for (NetworkInterface nic : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nic.isUp() || nic.isLoopback() || nic.isVirtual() || isVirtualAdapter(nic)) {
                    continue;
                }
                for (InetAddress address : Collections.list(nic.getInetAddresses())) {
                    if (address instanceof java.net.Inet4Address) {
                        result.add(address.getHostAddress());
                    }
                }
            }
        } catch (Exception e) {
            // 주소를 못 찾아도 서버는 동작한다.
        }
        return result;
    }

    /**
     * VMware · VirtualBox · Hyper-V · WSL · Docker 같은 가상 네트워크 장치. 이 주소로는 다른 PC 가
     * 들어올 수 없어서, 친구에게 알려 줄 주소 목록에서 뺀다.
     */
    private static boolean isVirtualAdapter(NetworkInterface nic) {
        String name = (nic.getDisplayName() + " " + nic.getName()).toLowerCase(java.util.Locale.ROOT);
        for (String marker : new String[] {"vmware", "virtualbox", "hyper-v", "vethernet", "wsl", "docker",
                "virtual", "loopback", "tap-", "tunnel"}) {
            if (name.contains(marker)) {
                return true;
            }
        }
        return false;
    }
}
