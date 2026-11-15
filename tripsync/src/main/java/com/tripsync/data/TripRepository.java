package com.tripsync.data;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import com.tripsync.client.Api;
import com.tripsync.model.Trip;
import com.tripsync.net.Op;

/** 여행. 실제 저장은 서버(server.db.TripStore)가 한다. */
public final class TripRepository {

    private TripRepository() {
    }

    public static Trip create(long groupId, String title, LocalDate startDate, LocalDate endDate) {
        if (endDate.isBefore(startDate)) {
            throw new DataAccessException("종료일은 시작일보다 빠를 수 없습니다.");
        }
        return Api.call(Op.TRIP_CREATE, groupId, title, startDate, endDate);
    }

    public static List<Trip> findAllByGroup(long groupId) {
        return Api.call(Op.TRIP_LIST, groupId);
    }

    public static Optional<Trip> findById(long tripId) {
        return Optional.ofNullable(Api.call(Op.TRIP_GET, tripId));
    }

    public static void delete(long tripId) {
        Api.call(Op.TRIP_DELETE, tripId);
    }

    public static boolean hasContent(long tripId) {
        return Boolean.TRUE.equals(Api.call(Op.TRIP_HAS_CONTENT, tripId));
    }
}
