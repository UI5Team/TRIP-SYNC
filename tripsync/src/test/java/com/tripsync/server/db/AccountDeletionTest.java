package com.tripsync.server.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.tripsync.data.DataAccessException;
import com.tripsync.model.AppUser;
import com.tripsync.model.Category;
import com.tripsync.model.Group;
import com.tripsync.model.ScheduleItem;
import com.tripsync.model.Trip;
import com.tripsync.net.Messages.Push;
import com.tripsync.net.Messages.Relation;

/** 회원 탈퇴: 실제 SQLite DB 파일에서 무엇이 지워지고 무엇이 남는지. */
class AccountDeletionTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 20);

    @TempDir
    Path dir;

    private AppUser minji;
    private AppUser seojun;

    @BeforeEach
    void openDatabase() {
        Database.init(dir.resolve("test-server.db"));
        minji = UserStore.register("minji", "김민지", "password1".toCharArray());
        seojun = UserStore.register("seojun", "이서준", "password1".toCharArray());
    }

    @AfterEach
    void closeDatabase() {
        Database.close();
    }

    @Test
    void deletesTheAccountAndCleansUpAroundIt() {
        // 민지 혼자 쓰는 모임 (여행 · 일정 포함)
        Group solo = GroupStore.create("혼자 여행", minji.id());
        Trip soloTrip = TripStore.create(solo.id(), "제주 혼행", DAY, DAY.plusDays(1));
        ScheduleStore.create(item(soloTrip.id(), "성산일출봉"), minji.id());

        // 민지가 만들고 서준이 참여한 모임 — 민지가 추가한 일정 1개
        Group shared = GroupStore.create("오사카 여행 모임", minji.id());
        GroupStore.join(shared.id(), seojun.id());
        Trip sharedTrip = TripStore.create(shared.id(), "오사카 3박 4일", DAY, DAY.plusDays(3));
        ScheduleItem castle = ScheduleStore.create(item(sharedTrip.id(), "오사카성"), minji.id());

        FriendStore.request(minji.id(), seojun.id());
        FriendStore.accept(seojun.id(), minji.id());
        String token = TokenStore.issue(minji.id());
        NoticeStore.add(minji.id(), new Push(Push.Kind.FRIEND, 0, 0, "이서준 님이 친구 요청을 수락했습니다."));

        int removedGroups = UserStore.deleteAccount(minji.id());

        assertEquals(1, removedGroups, "혼자 쓰던 모임만 함께 지운다");
        assertTrue(UserStore.findById(minji.id()).isEmpty(), "계정이 없다");
        assertTrue(UserStore.authenticate("minji", "password1".toCharArray()).isEmpty(), "로그인할 수 없다");
        assertFalse(UserStore.isLoginIdTaken("minji"), "같은 아이디로 다시 가입할 수 있다");
        assertTrue(TokenStore.resolve(token).isEmpty(), "로그인 유지 토큰도 지워진다");
        assertEquals(0, NoticeStore.unreadCount(minji.id()), "알림함도 지워진다");

        assertTrue(GroupStore.findById(solo.id()).isEmpty(), "혼자 쓰던 모임 삭제");
        assertTrue(TripStore.findById(soloTrip.id()).isEmpty(), "그 모임의 여행도 삭제");

        assertTrue(GroupStore.findById(shared.id()).isPresent(), "함께하던 모임은 남는다");
        assertEquals(seojun.id(), GroupStore.ownerId(shared.id()), "다음 참여자가 만든 사람이 된다");
        assertEquals(1, GroupStore.memberIds(shared.id()).size());
        ScheduleItem kept = ScheduleStore.findById(castle.id()).orElseThrow();
        assertFalse(kept.hasAuthor(), "민지가 추가한 일정은 남고 '추가한 사람' 만 비워진다");

        assertEquals(Relation.NONE, FriendStore.relation(seojun.id(), minji.id()), "친구 관계도 지워진다");
        assertTrue(UserStore.findById(seojun.id()).isPresent(), "다른 사람 계정은 그대로");
    }

    @Test
    void deletingAMissingAccountChangesNothing() {
        Group group = GroupStore.create("서준 모임", seojun.id());
        assertThrows(DataAccessException.class, () -> UserStore.deleteAccount(9999));
        assertTrue(GroupStore.findById(group.id()).isPresent());
        assertEquals(2, countUsers());
    }

    private static int countUsers() {
        int count = 0;
        for (String id : new String[] {"minji", "seojun"}) {
            if (UserStore.isLoginIdTaken(id)) {
                count++;
            }
        }
        return count;
    }

    private static ScheduleItem item(long tripId, String place) {
        return new ScheduleItem(ScheduleItem.UNSAVED, tripId, DAY, LocalTime.of(10, 0), place, Category.SIGHT, "",
                null, null);
    }
}
