package com.tripsync.data;

import java.time.LocalDate;
import java.time.LocalTime;

import com.tripsync.model.Category;
import com.tripsync.model.ScheduleItem;

/**
 * 발표 시연용 샘플 데이터. '샘플 일정 채우기' / '샘플 채우기' 버튼이 사용한다.
 * 실제 DB 에 저장되므로 프로그램을 껐다 켜도 남는다.
 */
public final class SampleData {

    private SampleData() {
    }

    public static void fillDay(long tripId, LocalDate date) {
        schedule(tripId, date, LocalTime.of(9, 0), "인천공항 출발", Category.MOVE, "인천국제공항 제1터미널");
        schedule(tripId, date, LocalTime.of(11, 0), "숙소 체크인", Category.STAY, "오사카 호텔");
        schedule(tripId, date, LocalTime.of(13, 0), "점심 식사", Category.FOOD, "도톤보리");
        schedule(tripId, date, LocalTime.of(15, 0), "오사카성 관광", Category.SIGHT, "천수각 전망대 포함");
        schedule(tripId, date, LocalTime.of(19, 0), "저녁 식사", Category.FOOD, "우메다 맛집");
    }

    public static void fillWishes(long tripId) {
        wish(tripId, "오사카성", Category.SIGHT, "천수각 전망대");
        wish(tripId, "도톤보리", Category.FOOD, "글리코 간판 앞");
        wish(tripId, "우메다 스카이빌딩", Category.SIGHT, "야경 추천");
        wish(tripId, "난바 쇼핑거리", Category.SHOP, "기념품");
        wish(tripId, "신사이바시 카페", Category.CAFE, "아침 일찍 오픈");
    }

    private static void schedule(long tripId, LocalDate date, LocalTime time,
                                 String placeName, Category category, String memo) {
        ScheduleRepository.create(
                new ScheduleItem(ScheduleItem.UNSAVED, tripId, date, time, placeName, category, memo));
    }

    private static void wish(long tripId, String placeName, Category category, String note) {
        if (!WishlistRepository.exists(tripId, placeName)) {
            WishlistRepository.create(tripId, placeName, category, note);
        }
    }
}
