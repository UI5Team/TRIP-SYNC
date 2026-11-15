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
 * - 연결이 끊기면 다음 call() 때 다시 접속하고, 로그인 토큰이 있으면 로그인 상태도 되살린다.
 */
public final class ServerConnection {

    private static final int CONNECT_TIMEOUT_MS = 3000;
    private static final int RESPONSE_TIMEOUT_MS = 10000;

    private final String host;
    private final int port;

    private final Map<Long, CompletableFuture<Response>> pending = new ConcurrentHashMap<>();
    private final AtomicLong nextId = new AtomicLong(1);

    private Socket socket;
    private ObjectOutputStream out;
    private volatile Consumer<Push> pushListener = push -> { };
    private volatile String sessionToken;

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
        boolean reconnected = ensureConnected();
        if (reconnected && sessionToken != null && !op.name().startsWith("AUTH_") && op != Op.PING) {
            Object resumed = send(Op.AUTH_RESUME, sessionToken);
            if (!(resumed instanceof AuthResult)) {
                sessionToken = null;
                throw new DataAccessException("로그인이 만료되었습니다. 다시 로그인해 주세요.");
            }
        }
        return send(op, args);
    }

    /** 걸린 시간(ms). 연결 테스트용. */
    public long ping() {
        long started = System.nanoTime();
        call(Op.PING);
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    }

    public synchronized void close() {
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

    // ---- 내부 ------------------------------------------------------------------------

    /** 연결이 없으면 접속한다. 새로 접속했으면 true. */
    private synchronized boolean ensureConnected() {
        if (isConnected()) {
            return false;
        }
        try {
            Socket fresh = new Socket();
            fresh.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            fresh.setTcpNoDelay(true);
            ObjectOutputStream freshOut = Wire.output(fresh.getOutputStream());
            ObjectInputStream in = Wire.input(fresh.getInputStream());

            socket = fresh;
            out = freshOut;
            Thread reader = new Thread(() -> readLoop(fresh, in), "tripsync-reader");
            reader.setDaemon(true);
            reader.start();
            return true;
        } catch (IOException e) {
            close();
            throw new DataAccessException("서버(" + address() + ")에 연결할 수 없습니다. "
                    + "서버가 켜져 있는지, 주소가 맞는지 확인해 주세요.", e);
        }
    }

    private Object send(Op op, Object... args) {
        long id = nextId.getAndIncrement();
        CompletableFuture<Response> future = new CompletableFuture<>();
        pending.put(id, future);
        try {
            synchronized (this) {
                if (out == null) {
                    throw new IOException("연결이 없습니다.");
                }
                Wire.send(out, new Request(id, op, args));
            }
            Response response = future.get(RESPONSE_TIMEOUT_MS, TimeUnit.MILLISECONDS);
            if (!response.ok()) {
                throw new DataAccessException(response.error());
            }
            return response.data();
        } catch (IOException | ExecutionException e) {
            close();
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
            synchronized (this) {
                if (socket == from) {
                    close();
                }
            }
            IOException lost = new IOException("서버와 연결이 끊겼습니다.");
            pending.values().forEach(future -> future.completeExceptionally(lost));
        }
    }
}
