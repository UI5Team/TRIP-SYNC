package com.tripsync.server;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import com.tripsync.server.db.Database;

/**
 * TripSync 서버. 웹 서버가 아니라 TCP 소켓 서버다.
 *
 * 앱이 접속할 때마다 ClientSession 스레드를 하나 만든다. 데이터는 서버 PC 의 SQLite 파일
 * 하나에 저장되므로, 같은 서버에 접속한 친구들은 같은 모임 · 일정을 보게 된다.
 */
public final class TripSyncServer {

    private final ServerSocket serverSocket;
    private final Hub hub = new Hub();
    private final Thread acceptThread;
    private final AtomicInteger connectionCount = new AtomicInteger();
    private final Set<Socket> openSockets = ConcurrentHashMap.newKeySet();

    private TripSyncServer(ServerSocket serverSocket) {
        this.serverSocket = serverSocket;
        this.acceptThread = new Thread(this::acceptLoop, "tripsync-accept");
    }

    /** port 가 0 이면 비어 있는 포트를 아무거나 쓴다 (테스트용). */
    public static TripSyncServer start(int port, Path databaseFile) throws IOException {
        Database.init(databaseFile);
        TripSyncServer server = new TripSyncServer(new ServerSocket(port));
        server.acceptThread.start();
        return server;
    }

    public int port() {
        return serverSocket.getLocalPort();
    }

    public void stop() {
        try {
            serverSocket.close();
        } catch (IOException ignored) {
            // 이미 닫혔다.
        }
        // 접속해 있던 앱들의 연결도 끊는다. 앱은 '서버와 연결이 끊겼습니다' 로 안내한다.
        for (Socket socket : openSockets) {
            try {
                socket.close();
            } catch (IOException ignored) {
                // 이미 닫혔다.
            }
        }
        synchronized (Database.LOCK) {
            Database.close();
        }
    }

    private void acceptLoop() {
        while (!serverSocket.isClosed()) {
            try {
                Socket socket = serverSocket.accept();
                socket.setTcpNoDelay(true);
                openSockets.add(socket);
                ClientSession session = new ClientSession(socket, hub);
                Thread thread = new Thread(() -> {
                    try {
                        session.run();
                    } finally {
                        openSockets.remove(socket);
                    }
                }, "tripsync-client-" + connectionCount.incrementAndGet());
                thread.setDaemon(true);
                thread.start();
            } catch (SocketException e) {
                // stop() 으로 닫혔다.
                return;
            } catch (IOException e) {
                System.err.println("[경고] 접속을 받지 못했습니다: " + e.getMessage());
            }
        }
    }
}
