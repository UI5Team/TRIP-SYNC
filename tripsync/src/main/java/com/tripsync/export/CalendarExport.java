package com.tripsync.export;

import java.io.IOException;
import java.io.OutputStream;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;

import com.tripsync.model.ScheduleItem;
import com.tripsync.model.Trip;

import biweekly.Biweekly;
import biweekly.ICalendar;
import biweekly.component.VEvent;
import biweekly.property.Geo;

/**
 * 여행 일정을 캘린더 파일(.ics, iCalendar 표준)로 내보낸다. biweekly 라이브러리로 만든다.
 * 구글 캘린더 · Outlook · 휴대폰 캘린더에서 '가져오기' 하면 일정이 그대로 들어간다.
 * - 시간이 있는 일정: 그 시각부터 1시간짜리 일정
 * - 시간이 없는 일정: 그날 '하루 종일' 일정
 * 위치를 정한 일정은 좌표(GEO)도 넣어 지도 앱에서 열 수 있게 한다.
 */
public final class CalendarExport {

    private CalendarExport() {
    }

    public static ICalendar build(Trip trip, List<ScheduleItem> items, ZoneId zone) {
        ICalendar calendar = new ICalendar();
        calendar.setProductId("-//UI5Team//TripSync//KO");
        calendar.setName(trip.title());
        calendar.addExperimentalProperty("X-WR-CALNAME", trip.title());   // 구글 · 애플 캘린더가 쓰는 이름
        for (ScheduleItem item : items) {
            VEvent event = new VEvent();
            event.setUid("tripsync-schedule-" + item.id() + "@tripsync");
            event.setSummary(item.placeName());
            event.setLocation(item.placeName());
            StringBuilder description = new StringBuilder("[" + item.category().label() + "] " + trip.title());
            if (item.hasMemo()) {
                description.append("\n").append(item.memo());
            }
            if (item.hasAuthor()) {
                description.append("\n").append(item.authorName()).append(" 님이 추가 (TripSync)");
            }
            event.setDescription(description.toString());
            event.addCategories(item.category().label());
            if (item.hasLocation()) {
                event.setGeo(new Geo(item.location().lat(), item.location().lng()));
            }
            if (item.hasTime()) {
                Date start = Date.from(item.date().atTime(item.time()).atZone(zone).toInstant());
                event.setDateStart(start, true);
                event.setDateEnd(Date.from(item.date().atTime(item.time()).plusHours(1).atZone(zone).toInstant()), true);
            } else {
                event.setDateStart(day(item.date(), zone), false);
                event.setDateEnd(day(item.date().plusDays(1), zone), false);   // 하루 종일: 끝 날짜는 다음 날(미포함)
            }
            calendar.addEvent(event);
        }
        return calendar;
    }

    public static void write(Trip trip, List<ScheduleItem> items, ZoneId zone, OutputStream out) throws IOException {
        Biweekly.write(build(trip, items, zone)).tz(TimeZone.getTimeZone(zone), false).go(out);
    }

    private static Date day(LocalDate date, ZoneId zone) {
        return Date.from(date.atStartOfDay(zone).toInstant());
    }
}
