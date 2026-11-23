package com.tripsync.client;

import java.util.function.Consumer;

import com.tripsync.data.SettingRepository;
import com.tripsync.net.Messages.Push;
import com.tripsync.net.Op;

/**
 * 앱 전체가 함께 쓰는 서버 연결. data 패키지의 저장소들이 이것으로 서버에 요청한다.
 * 서버 주소는 앱 설정(client.properties)의 serverHost / serverPort 에서 읽는다.
 */
public final class Api {

    public static final String HOST_KEY = "serverHost";
    public static final String PORT_KEY = "serverPort";
    /**
     * 처음 켠 앱이 접속할 기본 서버: 팀 서버 PC 를 Tailscale Funnel 로 연 주소 (packaging/funnel).
     * 서버 PC 를 바꾸면 이 값을 바꾼다. 혼자 테스트할 때는 로그인 화면에서 localhost : 7070 으로 바꾼다.
     */
    public static final String DEFAULT_HOST = "desktop-gtv1jgr.tail53d91e.ts.net";
    public static final int DEFAULT_PORT = 443;

    private static ServerConnection connection;
    private static Consumer<Push> pushListener = push -> { };
    private static Consumer<ServerConnection.State> stateListener = state -> { };

    private Api() {
    }

    /** 저장된 서버 주소로 연결을 준비한다 (실제 접속은 첫 요청 때). */
    public static synchronized void configureFromSettings() {
        configure(savedHost(), savedPort());
    }

    public static synchronized void configure(String host, int port) {
        if (connection != null && connection.host().equals(host) && connection.port() == port) {
            return;
        }
        if (connection != null) {
            connection.close();
        }
        connection = new ServerConnection(host, port);
        connection.setPushListener(pushListener);
        connection.setStateListener(stateListener);
    }

    /** 연결이 끊기거나 다시 연결될 때 알림을 받을 곳. 서버 주소를 바꿔 새로 연결해도 유지된다. */
    public static synchronized void setStateListener(Consumer<ServerConnection.State> listener) {
        stateListener = listener == null ? state -> { } : listener;
        if (connection != null) {
            connection.setStateListener(stateListener);
        }
    }

    /** 서버가 먼저 보내는 알림을 받을 곳. 서버 주소를 바꿔 새로 연결해도 유지된다. */
    public static synchronized void setPushListener(Consumer<Push> listener) {
        pushListener = listener == null ? push -> { } : listener;
        if (connection != null) {
            connection.setPushListener(pushListener);
        }
    }

    public static synchronized ServerConnection connection() {
        if (connection == null) {
            configureFromSettings();
        }
        return connection;
    }

    @SuppressWarnings("unchecked")
    public static <T> T call(Op op, Object... args) {
        return (T) connection().call(op, args);
    }

    public static void close() {
        ServerConnection current;
        synchronized (Api.class) {
            current = connection;
        }
        if (current != null) {
            current.close();
        }
    }

    public static String savedHost() {
        String host = SettingRepository.get(HOST_KEY);
        return host == null || host.isBlank() ? DEFAULT_HOST : host.trim();
    }

    public static int savedPort() {
        try {
            String port = SettingRepository.get(PORT_KEY);
            return port == null ? DEFAULT_PORT : Integer.parseInt(port.trim());
        } catch (NumberFormatException e) {
            return DEFAULT_PORT;
        }
    }

    public static void saveAddress(String host, int port) {
        SettingRepository.put(HOST_KEY, host);
        SettingRepository.put(PORT_KEY, String.valueOf(port));
    }
}
