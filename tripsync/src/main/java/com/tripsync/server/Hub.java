package com.tripsync.server;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.tripsync.net.Messages.Push;
import com.tripsync.model.AppUser;
import com.tripsync.server.db.GroupStore;
import com.tripsync.server.db.NoticeStore;

/**
 * 지금 접속해 있는 사용자 목록과 알림 보내기.
 *
 * 친구가 일정을 바꾸면 같은 모임 사람들의 앱으로 Push 를 보내 화면을 새로 고치게 한다.
 * 한 사람이 앱을 두 개 띄웠을 수도 있으므로 사용자마다 세션 여러 개를 둔다.
 */
final class Hub {

    private final Map<Long, Set<ClientSession>> online = new ConcurrentHashMap<>();

    void signedIn(long userId, ClientSession session) {
        online.computeIfAbsent(userId, id -> ConcurrentHashMap.newKeySet()).add(session);
    }

    void signedOut(long userId, ClientSession session) {
        Set<ClientSession> sessions = online.get(userId);
        if (sessions != null) {
            sessions.remove(session);
            if (sessions.isEmpty()) {
                online.remove(userId);
            }
        }
    }

    /** 이 사용자의 모든 연결을 로그아웃 상태로 (회원 탈퇴). 연결은 끊지 않고, 다음 요청부터 로그인을 요구한다. */
    void signOutEverywhere(long userId) {
        Set<ClientSession> sessions = online.remove(userId);
        if (sessions != null) {
            for (ClientSession session : List.copyOf(sessions)) {
                session.signOut();
            }
        }
    }

    int onlineCount() {
        return online.size();
    }

    /**
     * except: 변경을 만든 바로 그 세션 (자기 화면은 이미 갱신했으므로 보내지 않는다).
     * 글이 있는 알림은 받는 사람의 알림함(서버 DB)에도 남긴다. 변경을 만든 본인에게는 남기지 않는다.
     * DB 에 쓰므로 Database.LOCK 안에서 부른다 (RequestHandler 에서 부름).
     */
    void sendToUsers(Collection<Long> userIds, Push push, ClientSession except) {
        AppUser actor = except == null ? null : except.user();
        for (long userId : userIds) {
            if (push.message() != null && (actor == null || actor.id() != userId)) {
                try {
                    NoticeStore.add(userId, push);
                } catch (RuntimeException e) {
                    System.out.println("[알림] 알림함에 저장하지 못했습니다: " + e.getMessage());
                }
            }
            Set<ClientSession> sessions = online.get(userId);
            if (sessions == null) {
                continue;
            }
            for (ClientSession session : sessions) {
                if (session != except) {
                    session.push(push);
                }
            }
        }
    }

    /** 모임 참여자 전원에게. DB 를 읽으므로 Database.LOCK 안에서 부른다. */
    void sendToGroup(long groupId, Push push, ClientSession except) {
        sendToUsers(GroupStore.memberIds(groupId), push, except);
    }
}
