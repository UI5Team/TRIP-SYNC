package com.tripsync.data;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import com.tripsync.client.Api;
import com.tripsync.model.ScheduleItem;
import com.tripsync.net.Op;

/**
 * 일정. 실제 저장은 서버(server.db.ScheduleStore)가 하고, 저장하면 같은 모임 친구들의 화면도
 * 서버 알림으로 새로 고쳐진다.
 */
public final class ScheduleRepository {

    private ScheduleRepository() {
    }

    public static List<ScheduleItem> findAllByTrip(long tripId) {
        return Api.call(Op.SCHEDULE_LIST, tripId);
    }

    public static List<ScheduleItem> findByTripAndDate(long tripId, LocalDate date) {
        return Api.call(Op.SCHEDULE_LIST_DAY, tripId, date);
    }

    public static Set<LocalDate> findDatesByTrip(long tripId) {
        return Api.call(Op.SCHEDULE_DATES, tripId);
    }

    public static Optional<ScheduleItem> findById(long scheduleId) {
        return Optional.ofNullable(Api.call(Op.SCHEDULE_GET, scheduleId));
    }

    public static ScheduleItem create(ScheduleItem item) {
        return Api.call(Op.SCHEDULE_CREATE, item);
    }

    public static void update(ScheduleItem item) {
        Api.call(Op.SCHEDULE_UPDATE, item);
    }

    public static void delete(long scheduleId) {
        Api.call(Op.SCHEDULE_DELETE, scheduleId);
    }
}
