package com.tripsync.server;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import com.tripsync.data.DataAccessException;
import com.tripsync.model.AppUser;
import com.tripsync.model.Category;
import com.tripsync.model.GeoPoint;
import com.tripsync.model.Group;
import com.tripsync.model.ScheduleItem;
import com.tripsync.model.Trip;
import com.tripsync.model.WishlistItem;
import com.tripsync.net.Messages.AuthResult;
import com.tripsync.net.Messages.JoinResult;
import com.tripsync.net.Messages.Push;
import com.tripsync.net.Messages.Relation;
import com.tripsync.net.Messages.SearchResult;
import com.tripsync.net.Op;
import com.tripsync.server.db.FriendStore;
import com.tripsync.server.db.GroupStore;
import com.tripsync.server.db.NoticeStore;
import com.tripsync.server.db.Samples;
import com.tripsync.server.db.ScheduleStore;
import com.tripsync.server.db.TokenStore;
import com.tripsync.server.db.TripStore;
import com.tripsync.server.db.UserStore;
import com.tripsync.server.db.WishlistStore;
import com.tripsync.util.Passwords;

/**
 * 요청 하나를 처리한다. ClientSession 이 Database.LOCK 을 잡은 채로 부른다.
 *
 * 권한 원칙: 모임 · 여행 · 일정 · 위시리스트는 그 모임의 참여자만 보고 바꿀 수 있다.
 * 앱이 보낸 번호만 믿지 않고 매번 DB 에서 참여 여부를 확인한다.
 */
final class RequestHandler {

    private final ClientSession session;
    private final Hub hub;

    RequestHandler(ClientSession session, Hub hub) {
        this.session = session;
        this.hub = hub;
    }

    Object handle(Op op, Object[] a) {
        switch (op) {
            case PING:
                return "pong";
            case AUTH_ID_TAKEN:
                return UserStore.isLoginIdTaken(str(a, 0));
            case AUTH_NAME_TAKEN:
                return UserStore.isDisplayNameTaken(str(a, 0));
            case AUTH_REGISTER:
                return register(str(a, 0), str(a, 1), str(a, 2));
            case AUTH_LOGIN:
                return login(str(a, 0), str(a, 1));
            case AUTH_RESUME:
                return resume(str(a, 0));
            case AUTH_LOGOUT:
                TokenStore.revoke(str(a, 0));
                session.signOut();
                return true;
            default:
                return handleSignedIn(op, a, requireUser());
        }
    }

    private Object handleSignedIn(Op op, Object[] a, AppUser me) {
        switch (op) {
            // ---- 내 계정 ----
            case USER_RENAME: {
                String name = checkName(str(a, 0));
                if (!name.equals(me.displayName()) && UserStore.isDisplayNameTaken(name)) {
                    throw new DataAccessException("이미 사용 중인 이름입니다.");
                }
                AppUser updated = UserStore.rename(me.id(), name);
                session.updateUser(updated);
                return updated;
            }
            case USER_CHANGE_PASSWORD: {
                if (UserStore.authenticate(me.loginId(), str(a, 0).toCharArray()).isEmpty()) {
                    throw new DataAccessException("현재 비밀번호가 올바르지 않습니다.");
                }
                UserStore.setPassword(me.id(), checkPassword(str(a, 1)).toCharArray());
                TokenStore.revokeOthers(me.id(), session.token());
                return true;
            }

            case USER_DELETE: {
                String address = remoteAddress();
                LoginGuard.checkLogin(me.loginId(), address);   // 비밀번호 맞히기 시도도 로그인처럼 막는다
                String password = str(a, 0);
                char[] secret = password == null ? new char[0] : password.toCharArray();
                try {
                    if (UserStore.authenticate(me.loginId(), secret).isEmpty()) {
                        LoginGuard.loginFailed(me.loginId(), address);
                        throw new DataAccessException("비밀번호가 올바르지 않습니다.");
                    }
                } finally {
                    Passwords.wipe(secret);
                }
                // 함께하던 모임 사람들에게 알릴 목록은 지우기 전에 만든다.
                List<Group> shared = GroupStore.findAllForUser(me.id()).stream()
                        .filter(group -> GroupStore.memberIds(group.id()).size() > 1)
                        .toList();
                int removedGroups = UserStore.deleteAccount(me.id());
                for (Group group : shared) {
                    hub.sendToGroup(group.id(), changed(group.id(), 0,
                            me.displayName() + " 님이 탈퇴해 '" + group.name() + "' 모임에서 나갔습니다."), session);
                }
                hub.signOutEverywhere(me.id());   // 이 PC 와 다른 PC 의 로그인 모두
                session.signOut();
                System.out.println(" [탈퇴] " + me.loginId() + " (혼자 쓰던 모임 " + removedGroups + "개 함께 삭제)");
                return true;
            }

            // ---- 알림함 ----
            case NOTICE_LIST:
                return NoticeStore.recent(me.id(), 30);
            case NOTICE_UNREAD:
                return NoticeStore.unreadCount(me.id());
            case NOTICE_READ_ALL:
                NoticeStore.markAllRead(me.id());
                return true;

            // ---- 모임 ----
            case GROUP_LIST:
                return GroupStore.findAllForUser(me.id());
            case GROUP_GET:
                return isMember(lng(a, 0), me) ? GroupStore.findById(lng(a, 0)).orElse(null) : null;
            case GROUP_CREATE:
                return GroupStore.create(str(a, 0), me.id());
            case GROUP_DELETE: {
                Group group = requireGroup(lng(a, 0), me);
                if (GroupStore.ownerId(group.id()) != me.id()) {
                    throw new DataAccessException("모임은 만든 사람만 삭제할 수 있습니다. 대신 '모임 나가기' 를 써 주세요.");
                }
                List<Long> members = GroupStore.memberIds(group.id());
                GroupStore.delete(group.id());
                hub.sendToUsers(members, changed(0, 0, me.displayName() + " 님이 '" + group.name() + "' 모임을 삭제했습니다."), session);
                return true;
            }
            case GROUP_LEAVE: {
                Group group = requireGroup(lng(a, 0), me);
                if (GroupStore.ownerId(group.id()) == me.id()) {
                    throw new DataAccessException("모임을 만든 사람은 나갈 수 없습니다. 모임을 삭제해 주세요.");
                }
                GroupStore.leave(group.id(), me.id());
                hub.sendToGroup(group.id(), changed(group.id(), 0,
                        me.displayName() + " 님이 '" + group.name() + "' 모임에서 나갔습니다."), session);
                return true;
            }
            case GROUP_IS_OWNER:
                return GroupStore.ownerId(requireGroup(lng(a, 0), me).id()) == me.id();
            case GROUP_JOIN_BY_CODE: {
                Optional<Group> found = GroupStore.findByInviteCode(str(a, 0));
                if (found.isEmpty()) {
                    return null;
                }
                boolean newly = GroupStore.join(found.get().id(), me.id());
                Group group = GroupStore.findById(found.get().id()).orElseThrow();
                if (newly) {
                    hub.sendToGroup(group.id(), changed(group.id(), 0,
                            me.displayName() + " 님이 '" + group.name() + "' 모임에 참여했습니다."), session);
                }
                return new JoinResult(group, newly);
            }
            case GROUP_MEMBERS:
                return GroupStore.findMemberNames(requireGroup(lng(a, 0), me).id());
            case GROUP_COUNT_TRIPS:
                return GroupStore.countTrips(requireGroup(lng(a, 0), me).id());

            // ---- 여행 ----
            case TRIP_LIST:
                return TripStore.findAllByGroup(requireGroup(lng(a, 0), me).id());
            case TRIP_GET:
                return visibleTrip(lng(a, 0), me).orElse(null);
            case TRIP_CREATE: {
                Group group = requireGroup(lng(a, 0), me);
                Trip trip = TripStore.create(group.id(), str(a, 1), date(a, 2), date(a, 3));
                hub.sendToGroup(group.id(), changed(group.id(), trip.id(),
                        me.displayName() + " 님이 '" + trip.title() + "' 여행을 만들었습니다."), session);
                return trip;
            }
            case TRIP_DELETE: {
                Trip trip = requireTrip(lng(a, 0), me);
                TripStore.delete(trip.id());
                hub.sendToGroup(trip.groupId(), changed(trip.groupId(), trip.id(),
                        me.displayName() + " 님이 '" + trip.title() + "' 여행을 삭제했습니다."), session);
                return true;
            }
            case TRIP_HAS_CONTENT:
                return TripStore.hasContent(requireTrip(lng(a, 0), me).id());

            // ---- 일정 ----
            case SCHEDULE_LIST:
                return ScheduleStore.findAllByTrip(requireTrip(lng(a, 0), me).id());
            case SCHEDULE_LIST_DAY:
                return ScheduleStore.findByTripAndDate(requireTrip(lng(a, 0), me).id(), date(a, 1));
            case SCHEDULE_DATES:
                return ScheduleStore.findDatesByTrip(requireTrip(lng(a, 0), me).id());
            case SCHEDULE_GET: {
                Optional<ScheduleItem> item = ScheduleStore.findById(lng(a, 0));
                return item.isPresent() && visibleTrip(item.get().tripId(), me).isPresent() ? item.get() : null;
            }
            case SCHEDULE_CREATE: {
                ScheduleItem item = (ScheduleItem) a[0];
                Trip trip = requireTrip(item.tripId(), me);
                ScheduleItem saved = ScheduleStore.create(item, me.id());
                notifyTrip(trip, me, "'" + saved.placeName() + "' 일정을 추가했습니다.");
                return saved;
            }
            case SCHEDULE_UPDATE: {
                ScheduleItem item = (ScheduleItem) a[0];
                ScheduleItem existing = ScheduleStore.findById(item.id())
                        .orElseThrow(() -> new DataAccessException("수정할 일정을 찾지 못했습니다. 이미 삭제되었을 수 있습니다."));
                Trip trip = requireTrip(existing.tripId(), me);
                // 다른 여행으로 옮기지는 못하게 원래 여행 번호를 유지한다.
                ScheduleStore.update(new ScheduleItem(item.id(), existing.tripId(), item.date(), item.time(),
                        item.placeName(), item.category(), item.memo(), existing.authorName(), item.location()));
                notifyTrip(trip, me, "'" + item.placeName() + "' 일정을 수정했습니다.");
                return true;
            }
            case SCHEDULE_DELETE: {
                Optional<ScheduleItem> existing = ScheduleStore.findById(lng(a, 0));
                if (existing.isEmpty()) {
                    return true;
                }
                Trip trip = requireTrip(existing.get().tripId(), me);
                ScheduleStore.delete(existing.get().id());
                notifyTrip(trip, me, "'" + existing.get().placeName() + "' 일정을 삭제했습니다.");
                return true;
            }

            // ---- 위시리스트 ----
            case WISH_LIST:
                return WishlistStore.findAllByTrip(requireTrip(lng(a, 0), me).id());
            case WISH_EXISTS:
                return WishlistStore.exists(requireTrip(lng(a, 0), me).id(), str(a, 1));
            case WISH_CREATE: {
                Trip trip = requireTrip(lng(a, 0), me);
                GeoPoint location = a.length > 4 && a[4] instanceof GeoPoint point ? point : null;
                WishlistItem item = WishlistStore.create(trip.id(), str(a, 1), (Category) a[2], str(a, 3),
                        location, me.id());
                notifyTrip(trip, me, "후보 장소 '" + item.placeName() + "' 을(를) 추가했습니다.");
                return item;
            }
            case WISH_DELETE: {
                Optional<WishlistItem> existing = WishlistStore.findById(lng(a, 0));
                if (existing.isEmpty()) {
                    return true;
                }
                Trip trip = requireTrip(existing.get().tripId(), me);
                WishlistStore.delete(existing.get().id());
                notifyTrip(trip, me, "후보 장소 '" + existing.get().placeName() + "' 을(를) 삭제했습니다.");
                return true;
            }
            case SAMPLE_FILL_DAY: {
                Trip trip = requireTrip(lng(a, 0), me);
                Samples.fillDay(trip.id(), date(a, 1), me.id());
                notifyTrip(trip, me, "샘플 일정을 채웠습니다.");
                return true;
            }
            case SAMPLE_FILL_WISHES: {
                Trip trip = requireTrip(lng(a, 0), me);
                Samples.fillWishes(trip.id(), me.id());
                notifyTrip(trip, me, "샘플 후보 장소를 채웠습니다.");
                return true;
            }

            // ---- 친구 ----
            case FRIEND_OVERVIEW:
                return FriendStore.overview(me.id());
            case FRIEND_SEARCH: {
                Optional<AppUser> found = UserStore.findByLoginId(str(a, 0).trim().toLowerCase());
                return found.map(user -> new SearchResult(FriendStore.card(me.id(), user.id()),
                        FriendStore.relation(me.id(), user.id()))).orElse(null);
            }
            case FRIEND_REQUEST:
                return requestFriend(me, str(a, 0).trim().toLowerCase());
            case FRIEND_ACCEPT: {
                long other = lng(a, 0);
                if (!FriendStore.accept(me.id(), other)) {
                    throw new DataAccessException("수락할 친구 요청이 없습니다. 상대가 요청을 취소했을 수 있습니다.");
                }
                hub.sendToUsers(List.of(other), friendPush(me.displayName() + " 님이 친구 요청을 수락했습니다."), session);
                return true;
            }
            case FRIEND_REMOVE: {
                long other = lng(a, 0);
                FriendStore.remove(me.id(), other);
                hub.sendToUsers(List.of(other), friendPush(null), session);
                return true;
            }
            case FRIEND_INVITE_TO_GROUP: {
                Group group = requireGroup(lng(a, 0), me);
                long friendId = lng(a, 1);
                if (FriendStore.relation(me.id(), friendId) != Relation.FRIEND) {
                    throw new DataAccessException("친구로 등록된 사람만 초대할 수 있습니다.");
                }
                boolean newly = GroupStore.join(group.id(), friendId);
                if (newly) {
                    hub.sendToUsers(List.of(friendId), friendPush(
                            me.displayName() + " 님이 '" + group.name() + "' 모임에 초대했습니다."), session);
                    hub.sendToGroup(group.id(), changed(group.id(), 0, null), session);
                }
                return newly;
            }
            case PLACE_SEARCH:
                // ClientSession 이 DB 잠금 밖에서 직접 처리한다 (외부 서비스 대기).
                return PlaceSearch.search(str(a, 0));
            default:
                throw new DataAccessException("알 수 없는 요청입니다: " + op);
        }
    }

    // ---- 계정 ------------------------------------------------------------------------

    private AuthResult register(String rawLoginId, String rawName, String password) {
        String loginId = rawLoginId == null ? "" : rawLoginId.trim().toLowerCase();
        if (!UserStore.LOGIN_ID.matcher(loginId).matches()) {
            throw new DataAccessException("아이디 형식이 올바르지 않습니다.");
        }
        String name = checkName(rawName);
        LoginGuard.checkRegistration(remoteAddress());
        if (UserStore.isLoginIdTaken(loginId)) {
            throw new DataAccessException("이미 사용 중인 아이디입니다.");
        }
        if (UserStore.isDisplayNameTaken(name)) {
            throw new DataAccessException("이미 사용 중인 이름입니다.");
        }
        AppUser user = UserStore.register(loginId, name, checkPassword(password).toCharArray());
        return signIn(user);
    }

    private AuthResult login(String rawLoginId, String password) {
        String loginId = rawLoginId == null ? "" : rawLoginId.trim().toLowerCase();
        char[] secret = password == null ? new char[0] : password.toCharArray();
        String address = remoteAddress();
        LoginGuard.checkLogin(loginId, address);
        try {
            AuthResult result = UserStore.authenticate(loginId, secret).map(this::signIn).orElse(null);
            if (result == null) {
                LoginGuard.loginFailed(loginId, address);
            } else {
                LoginGuard.loginSucceeded(loginId);
            }
            return result;
        } finally {
            Passwords.wipe(secret);
        }
    }

    private String remoteAddress() {
        return session.address() == null ? "?" : session.address().getHostAddress();
    }

    private AuthResult resume(String token) {
        Optional<AppUser> user = TokenStore.resolve(token);
        if (user.isEmpty()) {
            return null;
        }
        session.signIn(user.get(), token);
        return new AuthResult(user.get(), token);
    }

    private AuthResult signIn(AppUser user) {
        String token = TokenStore.issue(user.id());
        session.signIn(user, token);
        return new AuthResult(user, token);
    }

    private String requestFriend(AppUser me, String loginId) {
        AppUser other = UserStore.findByLoginId(loginId)
                .orElseThrow(() -> new DataAccessException("'" + loginId + "' 아이디를 찾지 못했습니다."));
        switch (FriendStore.relation(me.id(), other.id())) {
            case SELF:
                throw new DataAccessException("나에게는 친구 요청을 보낼 수 없습니다.");
            case FRIEND:
                throw new DataAccessException(other.displayName() + " 님과는 이미 친구입니다.");
            case REQUEST_SENT:
                throw new DataAccessException(other.displayName() + " 님에게 이미 요청을 보냈습니다.");
            case REQUEST_RECEIVED:
                // 상대도 나에게 요청했다면 바로 친구가 된다.
                FriendStore.accept(me.id(), other.id());
                hub.sendToUsers(List.of(other.id()),
                        friendPush(me.displayName() + " 님과 친구가 되었습니다."), session);
                return other.displayName() + " 님과 친구가 되었습니다.";
            default:
                FriendStore.request(me.id(), other.id());
                hub.sendToUsers(List.of(other.id()),
                        friendPush(me.displayName() + " 님이 친구 요청을 보냈습니다."), session);
                return other.displayName() + " 님에게 친구 요청을 보냈습니다.";
        }
    }

    // ---- 권한 확인 ---------------------------------------------------------------------

    private AppUser requireUser() {
        AppUser user = session.user();
        if (user == null) {
            throw new DataAccessException("로그인이 필요합니다. 다시 로그인해 주세요.");
        }
        return user;
    }

    private boolean isMember(long groupId, AppUser me) {
        return GroupStore.isMember(groupId, me.id());
    }

    private Group requireGroup(long groupId, AppUser me) {
        if (!isMember(groupId, me)) {
            throw new DataAccessException("이 모임에 참여하고 있지 않습니다.");
        }
        return GroupStore.findById(groupId).orElseThrow(() -> new DataAccessException("모임을 찾지 못했습니다."));
    }

    private Optional<Trip> visibleTrip(long tripId, AppUser me) {
        return TripStore.findById(tripId).filter(trip -> isMember(trip.groupId(), me));
    }

    private Trip requireTrip(long tripId, AppUser me) {
        return visibleTrip(tripId, me)
                .orElseThrow(() -> new DataAccessException("여행을 찾을 수 없거나 이 여행의 모임에 참여하고 있지 않습니다."));
    }

    private static String checkName(String raw) {
        String name = raw == null ? "" : raw.trim();
        if (name.isEmpty() || name.length() > UserStore.MAX_NAME_LENGTH) {
            throw new DataAccessException("이름은 1~" + UserStore.MAX_NAME_LENGTH + "자로 입력해 주세요.");
        }
        return name;
    }

    private static String checkPassword(String password) {
        if (password == null || password.length() < Passwords.MIN_LENGTH) {
            throw new DataAccessException("비밀번호는 " + Passwords.MIN_LENGTH + "자 이상이어야 합니다.");
        }
        return password;
    }

    // ---- 알림 -------------------------------------------------------------------------

    private void notifyTrip(Trip trip, AppUser me, String what) {
        hub.sendToGroup(trip.groupId(),
                changed(trip.groupId(), trip.id(), me.displayName() + " 님이 '" + trip.title() + "'에서 " + what),
                session);
    }

    private static Push changed(long groupId, long tripId, String message) {
        return new Push(Push.Kind.CHANGED, groupId, tripId, message);
    }

    private static Push friendPush(String message) {
        return new Push(Push.Kind.FRIEND, 0, 0, message);
    }

    // ---- 인자 꺼내기 --------------------------------------------------------------------

    private static String str(Object[] a, int i) {
        return i < a.length && a[i] != null ? a[i].toString() : null;
    }

    private static long lng(Object[] a, int i) {
        if (i < a.length && a[i] instanceof Number number) {
            return number.longValue();
        }
        throw new DataAccessException("요청 형식이 올바르지 않습니다.");
    }

    private static LocalDate date(Object[] a, int i) {
        if (i < a.length && a[i] instanceof LocalDate value) {
            return value;
        }
        throw new DataAccessException("요청 형식이 올바르지 않습니다.");
    }
}
