package com.tripsync.model;

import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalTime;

public record ScheduleItem(long id,
                           long tripId,
                           LocalDate date,
                           LocalTime time,
                           String placeName,
                           Category category,
                           String memo,
                           String authorName,
                           GeoPoint location) implements Serializable {

    private static final long serialVersionUID = 1L;

    public static final long UNSAVED = -1L;

    public boolean hasTime() {
        return time != null;
    }

    /** 일정을 추가한 사람의 이름. 일정 공유 화면에서 누가 넣었는지 보여 준다. */
    public boolean hasAuthor() {
        return authorName != null && !authorName.isBlank();
    }

    /** 지도에 표시할 위치가 있는지. 위치는 선택 항목이다. */
    public boolean hasLocation() {
        return location != null;
    }

    public boolean hasMemo() {
        return memo != null && !memo.isBlank();
    }

    public ScheduleItem withId(long newId) {
        return new ScheduleItem(newId, tripId, date, time, placeName, category, memo, authorName, location);
    }
}
