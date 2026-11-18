package com.tripsync.data;

import java.util.List;
import java.util.Optional;

import com.tripsync.client.Api;
import com.tripsync.model.Group;
import com.tripsync.net.Messages.JoinResult;
import com.tripsync.net.Op;

/**
 * 모임. 실제 저장은 서버(server.db.GroupStore)가 하고, 여기서는 서버에 요청만 한다.
 * 사용자 번호 인자는 예전 코드와 모양을 맞추기 위한 것이며, 서버는 로그인한 사용자 기준으로 처리한다.
 */
public final class GroupRepository {

    private GroupRepository() {
    }

    public static Group create(String name, long creatorUserId) {
        return Api.call(Op.GROUP_CREATE, name);
    }

    public static List<Group> findAllForUser(long userId) {
        return Api.call(Op.GROUP_LIST);
    }

    public static Optional<Group> findById(long groupId) {
        return Optional.ofNullable(Api.call(Op.GROUP_GET, groupId));
    }

    /** 초대 코드로 참여. 코드에 맞는 모임이 없으면 null. */
    public static JoinResult joinByCode(String inviteCode) {
        return Api.call(Op.GROUP_JOIN_BY_CODE, inviteCode);
    }

    public static void delete(long groupId) {
        Api.call(Op.GROUP_DELETE, groupId);
    }

    public static void leave(long groupId) {
        Api.call(Op.GROUP_LEAVE, groupId);
    }

    /** 내가 만든 모임인지 (만든 사람만 삭제할 수 있다). */
    public static boolean isOwner(long groupId) {
        return Boolean.TRUE.equals(Api.call(Op.GROUP_IS_OWNER, groupId));
    }

    public static int countTrips(long groupId) {
        Integer count = Api.call(Op.GROUP_COUNT_TRIPS, groupId);
        return count == null ? 0 : count;
    }

    public static List<String> findMemberNames(long groupId) {
        return Api.call(Op.GROUP_MEMBERS, groupId);
    }
}
