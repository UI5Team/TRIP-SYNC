package com.tripsync.server.db;

import java.time.LocalDate;
import java.time.LocalTime;

import com.tripsync.model.Category;
import com.tripsync.model.GeoPoint;
import com.tripsync.model.ScheduleItem;

/**
 * 발표 시연용 샘플 데이터. 앱의 '샘플 일정 채우기' / '샘플 채우기' 버튼이 서버에 요청하면 만든다.
 * 추가한 사람은 버튼을 누른 사람으로 기록된다. 좌표는 실제 장소의 대략적인 위치다 (지도 시연용).
 */
public final class Samples {

    private Samples() {
    }

    public static void fillDay(long tripId, LocalDate date, long authorId) {
        schedule(tripId, date, LocalTime.of(9, 0), "간사이공항 도착", Category.MOVE, "간사이국제공항 제1터미널",
                new GeoPoint(34.4347, 135.2440), authorId);
        schedule(tripId, date, LocalTime.of(11, 0), "숙소 체크인", Category.STAY, "난바역 근처 호텔",
                new GeoPoint(34.6654, 135.5011), authorId);
        schedule(tripId, date, LocalTime.of(13, 0), "점심 식사", Category.FOOD, "도톤보리",
                new GeoPoint(34.6687, 135.5013), authorId);
        schedule(tripId, date, LocalTime.of(15, 0), "오사카성 관광", Category.SIGHT, "천수각 전망대 포함",
                new GeoPoint(34.6873, 135.5259), authorId);
        schedule(tripId, date, LocalTime.of(19, 0), "저녁 식사", Category.FOOD, "우메다 맛집",
                new GeoPoint(34.7025, 135.4959), authorId);
    }

    public static void fillWishes(long tripId, long authorId) {
        wish(tripId, "오사카성", Category.SIGHT, "천수각 전망대", new GeoPoint(34.6873, 135.5259), authorId);
        wish(tripId, "도톤보리", Category.FOOD, "글리코 간판 앞", new GeoPoint(34.6687, 135.5013), authorId);
        wish(tripId, "우메다 스카이빌딩", Category.SIGHT, "야경 추천", new GeoPoint(34.7053, 135.4906), authorId);
        wish(tripId, "난바 쇼핑거리", Category.SHOP, "기념품", new GeoPoint(34.6621, 135.5021), authorId);
        wish(tripId, "신사이바시 카페", Category.CAFE, "아침 일찍 오픈", new GeoPoint(34.6751, 135.5010), authorId);
    }

    private static void schedule(long tripId, LocalDate date, LocalTime time, String placeName,
                                 Category category, String memo, GeoPoint location, long authorId) {
        ScheduleStore.create(new ScheduleItem(
                ScheduleItem.UNSAVED, tripId, date, time, placeName, category, memo, null, location), authorId);
    }

    private static void wish(long tripId, String placeName, Category category, String note,
                             GeoPoint location, long authorId) {
        if (!WishlistStore.exists(tripId, placeName)) {
            WishlistStore.create(tripId, placeName, category, note, location, authorId);
        }
    }
}
