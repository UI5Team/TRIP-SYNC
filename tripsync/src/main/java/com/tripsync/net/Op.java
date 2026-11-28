package com.tripsync.net;

/**
 * 앱 → 서버 요청 종류. 인자와 결과는 RequestHandler(서버) 와 data 패키지의 각 저장소(앱) 에서
 * 함께 정한다. 이름은 '대상_동작' 형식이다.
 */
public enum Op {

    PING,

    // ---- 계정 (로그인 전에도 쓸 수 있음) ----
    AUTH_ID_TAKEN,          // (loginId) → Boolean
    AUTH_NAME_TAKEN,        // (displayName) → Boolean
    AUTH_REGISTER,          // (loginId, displayName, password) → AuthResult
    AUTH_LOGIN,             // (loginId, password) → AuthResult 또는 null
    AUTH_RESUME,            // (token) → AuthResult 또는 null
    AUTH_LOGOUT,            // (token) → Boolean

    // ---- 내 계정 ----
    USER_RENAME,            // (displayName) → AppUser
    USER_CHANGE_PASSWORD,   // (currentPassword, newPassword) → Boolean
    USER_DELETE,            // (password) → Boolean   회원 탈퇴 (되돌릴 수 없음)

    // ---- 모임 ----
    NOTICE_LIST,            // () → List<Messages.Notice>  최근 30개
    NOTICE_UNREAD,          // () → Integer
    NOTICE_READ_ALL,        // () → Boolean
    GROUP_LIST,             // () → List<Group>
    GROUP_GET,              // (groupId) → Group 또는 null
    GROUP_CREATE,           // (name) → Group
    GROUP_DELETE,           // (groupId) → Boolean   만든 사람만
    GROUP_LEAVE,            // (groupId) → Boolean   만든 사람이 아닌 참여자만
    GROUP_IS_OWNER,         // (groupId) → Boolean   내가 만든 모임인지
    GROUP_JOIN_BY_CODE,     // (inviteCode) → JoinResult 또는 null
    GROUP_MEMBERS,          // (groupId) → List<String>
    GROUP_COUNT_TRIPS,      // (groupId) → Integer

    // ---- 여행 ----
    TRIP_LIST,              // (groupId) → List<Trip>
    TRIP_GET,               // (tripId) → Trip 또는 null
    TRIP_CREATE,            // (groupId, title, start, end) → Trip
    TRIP_DELETE,            // (tripId) → Boolean
    TRIP_HAS_CONTENT,       // (tripId) → Boolean

    // ---- 일정 ----
    SCHEDULE_LIST,          // (tripId) → List<ScheduleItem>
    SCHEDULE_LIST_DAY,      // (tripId, date) → List<ScheduleItem>
    SCHEDULE_DATES,         // (tripId) → Set<LocalDate>
    SCHEDULE_GET,           // (scheduleId) → ScheduleItem 또는 null
    SCHEDULE_CREATE,        // (ScheduleItem) → ScheduleItem
    SCHEDULE_UPDATE,        // (ScheduleItem) → Boolean
    SCHEDULE_DELETE,        // (scheduleId) → Boolean

    // ---- 위시리스트 ----
    WISH_LIST,              // (tripId) → List<WishlistItem>
    WISH_EXISTS,            // (tripId, placeName) → Boolean
    WISH_CREATE,            // (tripId, placeName, category, note, GeoPoint 또는 null) → WishlistItem
    WISH_DELETE,            // (itemId) → Boolean

    SAMPLE_FILL_DAY,        // (tripId, date) → Boolean
    SAMPLE_FILL_WISHES,     // (tripId) → Boolean

    // ---- 장소 검색 (서버가 OpenStreetMap Nominatim 에 대신 물어본다) ----
    PLACE_SEARCH,           // (query) → List<Messages.Place>

    // ---- 친구 ----
    FRIEND_OVERVIEW,        // () → FriendOverview
    FRIEND_SEARCH,          // (loginId) → SearchResult 또는 null
    FRIEND_REQUEST,         // (loginId) → String (안내 문구)
    FRIEND_ACCEPT,          // (userId) → Boolean
    FRIEND_REMOVE,          // (userId) → Boolean   친구 삭제 · 요청 거절 · 보낸 요청 취소
    FRIEND_INVITE_TO_GROUP  // (groupId, userId) → Boolean (새로 참여했으면 true)
}
