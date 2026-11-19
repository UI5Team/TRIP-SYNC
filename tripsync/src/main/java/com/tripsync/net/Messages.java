package com.tripsync.net;

import java.io.Serializable;
import java.util.List;

import com.tripsync.model.AppUser;
import com.tripsync.model.GeoPoint;
import com.tripsync.model.Group;

/**
 * 앱과 서버가 주고받는 메시지. 모두 불변 record 이고 자바 직렬화로 전송된다 (Wire 참고).
 */
public final class Messages {

    private Messages() {
    }

    /** 앱 → 서버. id 로 응답을 짝지어 준다. */
    public record Request(long id, Op op, Object[] args) implements Serializable {
        private static final long serialVersionUID = 1L;
    }

    /** 서버 → 앱. ok 가 false 면 error 에 사용자에게 보여 줄 문장이 들어 있다. */
    public record Response(long id, boolean ok, Object data, String error) implements Serializable {
        private static final long serialVersionUID = 1L;
    }

    /**
     * 서버 → 앱으로 먼저 보내는 알림. 친구가 일정을 바꾸면 같은 모임 사람들에게 CHANGED 를 보내
     * 화면을 새로 고치게 한다. groupId / tripId 는 해당하지 않으면 0.
     */
    public record Push(Kind kind, long groupId, long tripId, String message) implements Serializable {
        private static final long serialVersionUID = 1L;

        public enum Kind { CHANGED, FRIEND }
    }

    /** 로그인 결과. token 은 다시 접속하거나 '로그인 상태 유지' 에 쓰는 값이다. */
    public record AuthResult(AppUser user, String token) implements Serializable {
        private static final long serialVersionUID = 1L;
    }

    /** 알림함의 알림 하나. kind 가 FRIEND 면 친구 화면, tripId 가 있으면 그 여행, groupId 가 있으면 그 모임. */
    public record Notice(long id, Push.Kind kind, String message, long groupId, long tripId,
                         java.time.LocalDateTime at, boolean read) implements Serializable {
    }

    public record JoinResult(Group group, boolean newlyJoined) implements Serializable {
        private static final long serialVersionUID = 1L;
    }

    /** 다른 사용자에 대해 공개하는 정보. sharedGroups 는 나와 함께 속한 모임 수. */
    public record UserCard(long userId, String loginId, String displayName, int sharedGroups)
            implements Serializable {
        private static final long serialVersionUID = 1L;
    }

    public record FriendOverview(List<UserCard> friends, List<UserCard> incoming, List<UserCard> outgoing)
            implements Serializable {
        private static final long serialVersionUID = 1L;
    }

    public enum Relation { SELF, NONE, FRIEND, REQUEST_SENT, REQUEST_RECEIVED }

    /** 장소 검색 결과 하나. name 은 짧은 이름, address 는 지역까지 포함한 전체 주소. */
    public record Place(String name, String address, GeoPoint location) implements Serializable {
        private static final long serialVersionUID = 1L;
    }

    public record SearchResult(UserCard user, Relation relation) implements Serializable {
        private static final long serialVersionUID = 1L;
    }
}
