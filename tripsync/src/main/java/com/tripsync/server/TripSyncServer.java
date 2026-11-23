package com.tripsync.server;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.tripsync.server.db.Database;

/**
 * TripSync 서버. 웹 서버가 아니라 TCP 소켓 서버다 (TLS 로 암호화).
 *
 * 앱이 접속할 때마다 ClientSession 스레드를 하나 만든다. 데이터는 서버 PC 의 SQLite 파일
 * 하나에 저장되므로, 같은 서버에 접속한 친구들은 같은 모임 · 일정을 보게 된다.
 *
 * 인터넷에 열어 둘 수 있도록: 전체 · 주소(IP)별 동시 접속 수를 제한하고, 2분 동안 아무것도 오지 않는
 * 연결은 정리하며(앱은 30초마다 확인 신호를 보냄), DB 는 켤 때와 하루마다 자동으로 백업한다.
 */
public final class TripSyncServer {

    /** 동시에 열어 둘 수 있는 연결 수. */
    static final int MAX_CONNECTIONS = 300;
    /** 한 주소(IP)에서 동시에 열 수 있는 연결 수 (한 PC 에서 앱을 여러 개 띄우는 정도는 넉넉히). */
    static final int MAX_CONNECTIONS_PER_ADDRESS = 30;
    /** 이 시간 동안 아무것도 오지 않으면 끊어진 연결로 보고 정리한다. */
    static final int IDLE_TIMEOUT_MS = Integer.getInteger("tripsync.idleTimeoutMs", 120_000);
    private static final int BACKUPS_TO_KEEP = 10;

    private final ServerSocket serverSocket;
    private final ServerTls tls;
    private final Hub hub = new Hub();
    private final Thread acceptThread;
    private final AtomicInteger connectionCount = new AtomicInteger();
    private final Set<Socket> openSockets = ConcurrentHashMap.newKeySet();
    private final Map<InetAddress, AtomicInteger> perAddress = new ConcurrentHashMap<>();
    private final ScheduledExecutorService backups = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "tripsync-backup");
        thread.setDaemon(true);
        return thread;
    });

    private TripSyncServer(ServerSocket serverSocket, ServerTls tls) {
        this.serverSocket = serverSocket;
        this.tls = tls;
        this.acceptThread = new Thread(this::acceptLoop, "tripsync-accept");
    }

    /** port 가 0 이면 비어 있는 포트를 아무거나 쓴다 (테스트용). */
    public static TripSyncServer start(int port, Path databaseFile) throws IOException {
        Database.init(databaseFile);
        Path dataDir = Database.path().getParent();
        ServerTls tls = ServerTls.load(dataDir);
        TripSyncServer server = new TripSyncServer(
                tls.context().getServerSocketFactory().createServerSocket(port), tls);
        server.backupNow();
        server.backups.scheduleAtFixedRate(server::backupNow, 24, 24, TimeUnit.HOURS);
        server.acceptThread.start();
        return server;
    }

    public int port() {
        return serverSocket.getLocalPort();
    }

    /** 서버 인증서 지문. 앱이 처음 접속할 때 기억하는 값과 같다. */
    public String certificateFingerprint() {
        return tls.fingerprint();
    }

    public Path certificateFile() {
        return tls.keystore();
    }

    public void stop() {
        backups.shutdownNow();
        try {
            serverSocket.close();
        } catch (IOException ignored) {
            // 이미 닫혔다.
        }
        // 접속해 있던 앱들의 연결도 끊는다. 앱은 '서버와 연결이 끊겼습니다' 로 안내한다.
        for (Socket socket : openSockets) {
            closeQuietly(socket);
        }
        synchronized (Database.LOCK) {
            Database.close();
        }
    }

    private void backupNow() {
        try {
            Path file;
            synchronized (Database.LOCK) {
                file = Database.backup(BACKUPS_TO_KEEP);
            }
            System.out.println(" [백업] " + file);
        } catch (RuntimeException e) {
            System.err.println("[경고] DB 백업에 실패했습니다: " + e.getMessage());
        }
    }

    private void acceptLoop() {
        while (!serverSocket.isClosed()) {
            Socket socket;
            try {
                socket = serverSocket.accept();
            } catch (SocketException e) {
                // stop() 으로 닫혔다.
                return;
            } catch (IOException e) {
                System.err.println("[경고] 접속을 받지 못했습니다: " + e.getMessage());
                continue;
            }
            InetAddress address = socket.getInetAddress();
            AtomicInteger fromAddress = perAddress.computeIfAbsent(address, a -> new AtomicInteger());
            // 같은 PC 에서 온 접속(이 PC 의 앱, 또는 Tailscale Funnel 같은 중계 프로그램이 넘겨 준 바깥 사용자들)은
            // 모두 127.0.0.1 로 보이므로 주소별 제한을 걸지 않는다. 전체 제한은 그대로.
            boolean limitByAddress = !address.isLoopbackAddress();
            if (openSockets.size() >= MAX_CONNECTIONS
                    || (limitByAddress && fromAddress.get() >= MAX_CONNECTIONS_PER_ADDRESS)) {
                System.err.println("[경고] 접속이 너무 많아 거절했습니다: " + address);
                closeQuietly(socket);
                continue;
            }
            try {
                socket.setTcpNoDelay(true);
                socket.setKeepAlive(true);
                socket.setSoTimeout(IDLE_TIMEOUT_MS);
            } catch (SocketException e) {
                closeQuietly(socket);
                continue;
            }
            openSockets.add(socket);
            fromAddress.incrementAndGet();
            ClientSession session = new ClientSession(socket, hub);
            Thread thread = new Thread(() -> {
                try {
                    session.run();
                } finally {
                    openSockets.remove(socket);
                    if (fromAddress.decrementAndGet() <= 0) {
                        perAddress.remove(address, fromAddress);
                    }
                }
            }, "tripsync-client-" + connectionCount.incrementAndGet());
            thread.setDaemon(true);
            thread.start();
        }
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
            // 이미 닫혔다.
        }
    }
}
