package com.tripsync.server;

import java.io.EOFException;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import com.tripsync.data.DataAccessException;
import com.tripsync.model.AppUser;
import com.tripsync.net.Messages.Push;
import com.tripsync.net.Messages.Request;
import com.tripsync.net.Messages.Response;
import com.tripsync.net.Op;
import com.tripsync.net.Wire;
import com.tripsync.server.db.Database;

/**
 * 앱 하나와의 연결. 접속마다 스레드 하나가 이 run() 을 돌며 요청을 읽고 응답을 보낸다.
 * 로그인하면 user 가 정해지고, 그 뒤의 요청은 모두 이 사용자 권한으로 처리한다
 * (앱이 보낸 사용자 번호를 믿지 않는다).
 */
final class ClientSession implements Runnable {

    private final Socket socket;
    private final Hub hub;
    private final RequestHandler handler;
    private final String remote;

    private static final int MAX_QUEUED_PUSHES = 500;
    private final ExecutorService pushWriter;
    private final AtomicInteger queuedPushes = new AtomicInteger();
    private ObjectOutputStream out;
    private volatile AppUser user;
    private volatile String token;

    ClientSession(Socket socket, Hub hub) {
        this.socket = socket;
        this.hub = hub;
        this.handler = new RequestHandler(this, hub);
        this.remote = socket.getRemoteSocketAddress().toString();
        this.pushWriter = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "tripsync-push");
            thread.setDaemon(true);
            return thread;
        });
    }

    @Override
    public void run() {
        log("접속");
        try {
            out = Wire.output(socket.getOutputStream());
            ObjectInputStream in = Wire.input(socket.getInputStream());

            while (!socket.isClosed()) {
                Object message = in.readObject();
                if (message instanceof Request request) {
                    send(handle(request));
                }
            }
        } catch (SocketTimeoutException e) {
            log("2분 동안 아무것도 오지 않아 연결을 정리했습니다");
        } catch (EOFException | SocketException e) {
            // 앱이 연결을 끊었다.
        } catch (IOException | ClassNotFoundException e) {
            log("연결 오류: " + e.getMessage());
        } finally {
            signOut();
            close();
            log("접속 종료");
        }
    }

    private Response handle(Request request) {
        try {
            Object data;
            Object[] args = request.args() == null ? new Object[0] : request.args();
            if (request.op() == Op.PLACE_SEARCH) {
                // 외부 서비스를 기다리는 동안 다른 사람의 DB 요청이 막히지 않도록 잠금 밖에서 처리한다.
                if (user == null) {
                    throw new DataAccessException("로그인이 필요합니다. 다시 로그인해 주세요.");
                }
                data = PlaceSearch.search(args.length > 0 && args[0] != null ? args[0].toString() : "");
            } else {
                synchronized (Database.LOCK) {
                    data = handler.handle(request.op(), args);
                }
            }
            return new Response(request.id(), true, data, null);
        } catch (DataAccessException e) {
            return new Response(request.id(), false, null, e.getMessage());
        } catch (RuntimeException e) {
            log("요청 처리 실패 " + request.op() + ": " + e);
            return new Response(request.id(), false, null, "서버에서 요청을 처리하지 못했습니다.");
        }
    }

    // ---- 로그인 상태 ---------------------------------------------------------------

    void signIn(AppUser signedIn, String sessionToken) {
        signOut();
        user = signedIn;
        token = sessionToken;
        hub.signedIn(signedIn.id(), this);
        log(signedIn.loginId() + " 로그인");
    }

    void signOut() {
        AppUser current = user;
        if (current != null) {
            hub.signedOut(current.id(), this);
        }
        user = null;
        token = null;
    }

    void updateUser(AppUser updated) {
        user = updated;
    }

    AppUser user() {
        return user;
    }

    String token() {
        return token;
    }

    // ---- 보내기 ---------------------------------------------------------------------

    /**
     * 알림은 이 연결 전용 스레드로 보낸다. 상대가 조용히 끊긴 연결이면 쓰기가 오래 걸릴 수 있는데,
     * 알림은 DB 잠금을 잡은 채 보내므로 직접 보내면 서버 전체가 그동안 멈추기 때문이다.
     * 보내지 못한 알림이 너무 쌓이면 끊긴 연결로 보고 정리한다.
     */
    void push(Push push) {
        if (queuedPushes.incrementAndGet() > MAX_QUEUED_PUSHES) {
            log("알림이 너무 밀려 연결을 정리합니다");
            close();
            return;
        }
        try {
            pushWriter.execute(() -> {
                try {
                    send(push);
                } finally {
                    queuedPushes.decrementAndGet();
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException e) {
            queuedPushes.decrementAndGet();   // 이미 닫힌 연결
        }
    }

    InetAddress address() {
        return socket.getInetAddress();
    }

    private synchronized void send(Object message) {
        if (out == null || socket.isClosed()) {
            return;
        }
        try {
            Wire.send(out, message);
        } catch (IOException e) {
            close();
        }
    }

    private void close() {
        pushWriter.shutdownNow();
        try {
            socket.close();
        } catch (IOException ignored) {
            // 이미 닫혔다.
        }
    }

    private void log(String message) {
        System.out.println("[" + remote + "] " + message);
    }
}
