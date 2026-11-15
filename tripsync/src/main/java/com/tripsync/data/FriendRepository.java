package com.tripsync.data;

import com.tripsync.client.Api;
import com.tripsync.net.Messages.FriendOverview;
import com.tripsync.net.Messages.SearchResult;
import com.tripsync.net.Op;

/**
 * 친구. 친구 관계는 서버(server.db.FriendStore)에 저장되고, 요청 · 수락은 상대 앱에도 바로 알림이 간다.
 */
public final class FriendRepository {

    private FriendRepository() {
    }

    /** 친구 · 받은 요청 · 보낸 요청. */
    public static FriendOverview overview() {
        return Api.call(Op.FRIEND_OVERVIEW);
    }

    /** 아이디가 정확히 일치하는 사용자. 없으면 null. */
    public static SearchResult search(String loginId) {
        return Api.call(Op.FRIEND_SEARCH, loginId);
    }

    /** 결과를 사용자에게 보여 줄 문장으로 돌려준다 (요청을 보냄 / 서로 요청해 바로 친구가 됨). */
    public static String request(String loginId) {
        return Api.call(Op.FRIEND_REQUEST, loginId);
    }

    public static void accept(long userId) {
        Api.call(Op.FRIEND_ACCEPT, userId);
    }

    /** 친구 삭제 · 받은 요청 거절 · 보낸 요청 취소. */
    public static void remove(long userId) {
        Api.call(Op.FRIEND_REMOVE, userId);
    }

    /** 친구를 모임에 바로 넣는다. 이미 참여 중이면 false. */
    public static boolean inviteToGroup(long groupId, long userId) {
        return Boolean.TRUE.equals(Api.call(Op.FRIEND_INVITE_TO_GROUP, groupId, userId));
    }
}
