package com.tripsync.net;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;

/**
 * TCP 위에서 메시지를 주고받는 방식.
 *
 * 자바 기본 객체 직렬화(ObjectOutputStream)를 쓴다. 외부 라이브러리가 필요 없고 record ·
 * enum · java.time 을 그대로 보낼 수 있다. 대신 받는 쪽에서 아무 클래스나 만들지 못하도록
 * 허용 목록 필터를 건다 (이 프로젝트의 net · model 패키지와 기본 자료형 · 컬렉션 · 날짜만).
 */
public final class Wire {

    public static final int DEFAULT_PORT = 7070;

    private static final ObjectInputFilter FILTER = ObjectInputFilter.Config.createFilter(
            "maxdepth=20;maxrefs=200000;maxbytes=8000000;maxarray=100000;"
                    + "com.tripsync.net.*;com.tripsync.model.*;"
                    + "java.lang.*;java.util.*;java.time.*;!*");

    private Wire() {
    }

    /** 상대가 입력 스트림 머리말을 기다리지 않도록 출력 스트림을 먼저 만들고 바로 flush 한다. */
    public static ObjectOutputStream output(OutputStream raw) throws IOException {
        ObjectOutputStream out = new ObjectOutputStream(new BufferedOutputStream(raw));
        out.flush();
        return out;
    }

    public static ObjectInputStream input(InputStream raw) throws IOException {
        ObjectInputStream in = new ObjectInputStream(new BufferedInputStream(raw));
        in.setObjectInputFilter(FILTER);
        return in;
    }

    /** 메시지 하나를 보낸다. reset() 으로 이전에 보낸 객체를 기억하지 않게 해 메모리가 쌓이지 않는다. */
    public static void send(ObjectOutputStream out, Object message) throws IOException {
        out.writeObject(message);
        out.reset();
        out.flush();
    }
}
