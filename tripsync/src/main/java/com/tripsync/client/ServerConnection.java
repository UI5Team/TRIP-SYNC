package com.tripsync.client;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import javax.net.ssl.SSLSocket;

import com.tripsync.data.DataAccessException;
import com.tripsync.net.Messages.AuthResult;
import com.tripsync.net.Messages.Push;
import com.tripsync.net.Messages.Request;
import com.tripsync.net.Messages.Response;
import com.tripsync.net.Op;
import com.tripsync.net.Wire;

/**
 * 서버와의 TCP 연결 하나.
 *
 * - call(): 요청을 보내고 응답을 기다린다. 서버가 거절하면 그 이유를 담은 DataAccessException.
 * - 응답과 별개로 서버가 먼저 보내는 Push(친구가 일정을 바꿈 등)는 pushListener 로 전달한다.
 * - 연결이 끊기면 stateListener 에 바로 알리고, 로그인한 상태라면 뒤에서 몇 초마다 다시 접속해
 *   로그인 토큰으로 로그인 상태까지 되살린다. 그래야 서버가 다시 켜진 뒤에도 사용자가 아무것도
 *   누르지 않은 채로 친구의 변경 알림을 계속 받는다.
 */
public final class ServerConnection {

    /** 연결 상태 변화. */
    public enum State {
        /** (다시) 연결되었고, 로그인한 상태라면 로그인까지 되살렸다. */
        CONNECTED,
        /** 연결이 끊겼다. 로그인한 상태라면 뒤에서 다시 연결을 시도한다. */
        LOST,
        /** 다시 연결했지만 서버가 로그인 토큰을 받아 주지 않았다 (만료 · 서버 DB 초기화 등). */
        EXPIRED
    }

    private static final int CONNECT_TIMEOUT_MS = 3000;
    private static final int HANDSHAKE_TIMEOUT_MS = 8000;
    /** 연결 확인 간격. 서버는 이보다 넉넉히 오래(2분) 아무것도 오지 않으면 연결을 정리한다. */
    private static final long HEARTBEAT_MS = Long.getLong("tripsync.heartbeatMs", 30_000L);
    private static final int RESPONSE_TIMEOUT_MS = 10000;
    private static final long RETRY_INTERVAL_MS = 2000;

    private final String host;
    private final int port;

    private final Map<Long, CompletableFuture<Response>> pending = new ConcurrentHashMap<>();
    private final AtomicLong nextId = new AtomicLong(1);
    /** 다시 접속 + 로그인 되살리기를 한 번에 하나만 하도록. 그 사이 다른 요청이 먼저 나가지 않게 한다. */
    private final Object reconnectLock = new Object();

    private Socket socket;
    private ObjectOutputStream out;
    private volatile Consumer<Push> pushListener = push -> { };
    private volatile Consumer<State> stateListener = state -> { };
    private volatile String sessionToken;
    /** close() 로 닫았다 (앱 종료 · 서버 바꾸기). 이때는 뒤에서 다시 접속하지 않는다. */
    private volatile boolean retired;
    private Thread reconnector;
    private Thread heartbeat;

    public ServerConnection(String host, int port) {
        this.host = host;
        this.port = port;
    }

    public String host() {
        return host;
    }

    public int port() {
        return port;
    }

    public String address() {
        return host + ":" + port;
    }

    public void setPushListener(Consumer<Push> listener) {
        pushListener = listener == null ? push -> { } : listener;
    }

    /** 연결 상태가 바뀌면 부른다. 통신 스레드에서 불리므로 화면을 바꿀 때는 JavaFX 스레드로 넘길 것. */
    public void setStateListener(Consumer<State> listener) {
        stateListener = listener == null ? state -> { } : listener;
    }

    /** 로그인하면 정한다. 다시 접속할 때 이 토큰으로 로그인 상태를 되살린다. */
    public void setSessionToken(String token) {
        sessionToken = token;
    }

    public String sessionToken() {
        return sessionToken;
    }

    public synchronized boolean isConnected() {
        return socket != null && !socket.isClosed();
    }

    /** 서버에 요청하고 결과를 받는다. 결과 타입은 Op 의 설명을 따른다. */
    public Object call(Op op, Object... args) {
        boolean reconnected;
        synchronized (reconnectLock) {
            reconnected = ensureConnected();
            // 로그인 · 가입 · 로그아웃 요청은 그 자체가 로그인 상태를 정하므로 되살리지 않는다.
            if (reconnected && !op.name().startsWith("AUTH_")) {
                resumeLogin();
            }
        }
        if (reconnected) {
            stateListener.accept(State.CONNECTED);
        }
        return send(op, args);
    }

    /** 걸린 시간(ms). 연결 테스트용. */
    public long ping() {
        long started = System.nanoTime();
        call(Op.PING);
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    }

    /** 연결을 닫고, 뒤에서 다시 접속하지도 않는다 (앱 종료 · 서버 바꾸기). */
    public void close() {
        retired = true;
        Thread running;
        synchronized (this) {
            running = reconnector;
            reconnector = null;
            dropSocket();
        }
        if (running != null) {
            running.interrupt();
        }
        Thread beating;
        synchronized (this) {
            beating = heartbeat;
            heartbeat = null;
        }
        if (beating != null) {
            beating.interrupt();
        }
    }

    // ---- 내부 ------------------------------------------------------------------------

    /** 연결이 없으면 접속한다. 새로 접속했으면 true. */
    private synchronized boolean ensureConnected() {
        if (isConnected()) {
            return false;
        }
        Socket plain = new Socket();
        try {
            plain.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            plain.setTcpNoDelay(true);
            plain.setKeepAlive(true);
        } catch (IOException e) {
            closeQuietly(plain);
            dropSocket();
            throw new DataAccessException("서버(" + address() + ")에 연결할 수 없습니다. "
                    + "서버가 켜져 있는지, 주소가 맞는지 확인해 주세요.", e);
        }
        SSLSocket fresh;
        try {
            // 통신 암호화(TLS). 서버 인증서는 처음 접속할 때 기억하고 이후로는 같은지 확인한다 (ServerTrust).
            fresh = (SSLSocket) ServerTrust.socketFactory(host, port).createSocket(plain, host, port, true);
            fresh.setSoTimeout(HANDSHAKE_TIMEOUT_MS);
            fresh.startHandshake();
            fresh.setSoTimeout(0);
        } catch (IOException e) {
            closeQuietly(plain);
            dropSocket();
            ServerTrust.ChangedException changed = changedCertificate(e);
            if (changed != null) {
                throw new ServerTrust.CertificateChangedException(changed);
            }
            throw new DataAccessException("서버(" + address() + ")와 보안 연결을 맺지 못했습니다. "
                    + "주소가 TripSync 서버가 맞는지, 서버를 최신 버전으로 켰는지 확인해 주세요.", e);
        }
        try {
            ObjectOutputStream freshOut = Wire.output(fresh.getOutputStream());
            ObjectInputStream in = Wire.input(fresh.getInputStream());

            socket = fresh;
            out = freshOut;
            retired = false;
            Thread reader = new Thread(() -> readLoop(fresh, in), "tripsync-reader");
            reader.setDaemon(true);
            reader.start();
            startHeartbeat();
            return true;
        } catch (IOException e) {
            closeQuietly(fresh);
            dropSocket();
            throw new DataAccessException("서버(" + address() + ")에 연결할 수 없습니다. "
                    + "서버가 켜져 있는지, 주소가 맞는지 확인해 주세요.", e);
        }
    }

    /** 새로 접속한 연결에 로그인 상태를 되살린다. 토큰을 받아 주지 않으면 EXPIRED 를 알리고 예외. */
    private void resumeLogin() {
        String token = sessionToken;
        if (token == null) {
            return;
        }
        Object resumed = send(Op.AUTH_RESUME, token);
        if (!(resumed instanceof AuthResult)) {
            sessionToken = null;
            stateListener.accept(State.EXPIRED);
            throw new DataAccessException("로그인이 만료되었습니다. 다시 로그인해 주세요.");
        }
    }

    private Object send(Op op, Object... args) {
        long id = nextId.getAndIncrement();
        CompletableFuture<Response> future = new CompletableFuture<>();
        pending.put(id, future);
        Socket used = null;
        try {
            synchronized (this) {
                if (out == null) {
                    throw new IOException("연결이 없습니다.");
                }
                used = socket;
                Wire.send(out, new Request(id, op, args));
            }
            Response response = future.get(RESPONSE_TIMEOUT_MS, TimeUnit.MILLISECONDS);
            if (!response.ok()) {
                throw new DataAccessException(response.error());
            }
            return response.data();
        } catch (IOException | ExecutionException e) {
            connectionLost(used);
            throw new DataAccessException("서버와 연결이 끊겼습니다. 잠시 후 다시 시도해 주세요.", e);
        } catch (TimeoutException e) {
            throw new DataAccessException("서버가 응답하지 않습니다. 잠시 후 다시 시도해 주세요.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DataAccessException("요청이 중단되었습니다.", e);
        } finally {
            pending.remove(id);
        }
    }

    private void readLoop(Socket from, ObjectInputStream in) {
        try {
            while (!from.isClosed()) {
                Object message = in.readObject();
                if (message instanceof Response response) {
                    CompletableFuture<Response> future = pending.get(response.id());
                    if (future != null) {
                        future.complete(response);
                    }
                } else if (message instanceof Push push) {
                    pushListener.accept(push);
                }
            }
        } catch (IOException | ClassNotFoundException e) {
            // 서버가 꺼졌거나 연결이 끊겼다.
        } finally {
            connectionLost(from);
            IOException closed = new IOException("서버와 연결이 끊겼습니다.");
            pending.values().forEach(future -> future.completeExceptionally(closed));
        }
    }

    /**
     * 쓰던 연결이 끊겼을 때. 지금 연결이 그 연결일 때만(이미 다른 연결로 바뀌었거나 close() 로 닫은
     * 경우는 제외) 상태를 알리고, 로그인한 상태라면 뒤에서 다시 접속을 시작한다.
     */
    private void connectionLost(Socket which) {
        synchronized (this) {
            if (which == null || socket != which) {
                return;
            }
            dropSocket();
        }
        stateListener.accept(State.LOST);
        startReconnector();
    }

    private synchronized void startReconnector() {
        if (retired || sessionToken == null || (reconnector != null && reconnector.isAlive())) {
            return;
        }
        reconnector = new Thread(this::reconnectLoop, "tripsync-reconnect");
        reconnector.setDaemon(true);
        reconnector.start();
    }

    private void reconnectLoop() {
        while (!retired && sessionToken != null) {
            try {
                Thread.sleep(RETRY_INTERVAL_MS);
            } catch (InterruptedException e) {
                return;
            }
            boolean reconnected;
            try {
                synchronized (reconnectLock) {
                    reconnected = ensureConnected();
                    if (reconnected) {
                        resumeLogin();
                    }
                }
            } catch (DataAccessException e) {
                if (sessionToken == null) {
                    return;   // 토큰을 받아 주지 않음 (EXPIRED 는 이미 알렸다)
                }
                continue;     // 아직 서버가 꺼져 있다
            }
            if (reconnected) {
                stateListener.accept(State.CONNECTED);
            }
            return;           // 다시 연결됨 (또는 그 사이 다른 요청이 이미 다시 연결했다)
        }
    }

    private static ServerTrust.ChangedException changedCertificate(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof ServerTrust.ChangedException changed) {
                return changed;
            }
        }
        return null;
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
            // 이미 닫혔다.
        }
    }

    // ---- 연결 확인 (heartbeat) -------------------------------------------------------

    /**
     * 연결되어 있는 동안 30초마다 서버에 PING 을 보낸다. 와이파이가 끊기는 등으로 연결이 조용히 죽으면
     * 응답이 오지 않으므로 끊긴 것으로 보고 다시 접속한다. 서버도 한동안 아무것도 오지 않는 연결을 정리한다.
     */
    private synchronized void startHeartbeat() {
        if (heartbeat != null && heartbeat.isAlive()) {
            return;
        }
        heartbeat = new Thread(this::heartbeatLoop, "tripsync-heartbeat");
        heartbeat.setDaemon(true);
        heartbeat.start();
    }

    private void heartbeatLoop() {
        while (!retired) {
            try {
                Thread.sleep(HEARTBEAT_MS);
            } catch (InterruptedException e) {
                return;
            }
            Socket current;
            synchronized (this) {
                current = socket;
            }
            if (current == null) {
                continue;
            }
            try {
                send(Op.PING);
            } catch (DataAccessException e) {
                connectionLost(current);   // 응답이 없거나 끊겼다 → 다시 접속은 reconnector 가 한다
            }
        }
    }

    private synchronized void dropSocket() {
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException ignored) {
                // 이미 닫혔다.
            }
        }
        socket = null;
        out = null;
    }
}
