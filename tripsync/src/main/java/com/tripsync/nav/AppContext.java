package com.tripsync.nav;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

import com.tripsync.model.Category;
import com.tripsync.ui.MonthCalendar;

/**
 * 지금 보고 있는 모임 / 여행과, 여행 상세 화면의 보기 상태를 기억한다.
 *
 * Router 는 화면을 열 때마다 FXML 을 새로 읽어 컨트롤러를 새로 만든다. 그래서 보던 날짜,
 * 분류 필터, 일/주/월 보기는 여기에 두어야 일정 편집에서 돌아와도 그대로 유지된다.
 */
public final class AppContext {

    private static Long currentGroupId;
    private static String currentGroupName;

    private static Long currentTripId;
    private static String currentTripTitle;

    private static LocalDate selectedDate;
    private static final Set<Category> tripFilters = EnumSet.noneOf(Category.class);
    private static MonthCalendar.Mode calendarMode = MonthCalendar.Mode.MONTH;
    /** 여행 상세에서 사용자가 끌어 정한 패널 크기 (px). 화면을 다시 열어도 유지한다. */
    private static double leftPanelWidth = 366;
    private static double wishPanelHeight = 238;

    public static double leftPanelWidth() {
        return leftPanelWidth;
    }

    public static void setLeftPanelWidth(double width) {
        leftPanelWidth = width;
    }

    public static double wishPanelHeight() {
        return wishPanelHeight;
    }

    public static void setWishPanelHeight(double height) {
        wishPanelHeight = height;
    }

    private AppContext() {
    }

    public static void setCurrentGroup(long groupId, String groupName) {
        boolean changed = currentGroupId == null || currentGroupId != groupId;
        currentGroupId = groupId;
        currentGroupName = groupName;

        if (changed) {
            clearTrip();
        }
    }

    public static void setCurrentTrip(long tripId, String title) {
        if (currentTripId == null || currentTripId != tripId) {
            clearTripView();
        }
        currentTripId = tripId;
        currentTripTitle = title;
    }

    public static Optional<Long> currentGroupId() {
        return Optional.ofNullable(currentGroupId);
    }

    public static Optional<String> currentGroupName() {
        return Optional.ofNullable(currentGroupName);
    }

    public static Optional<Long> currentTripId() {
        return Optional.ofNullable(currentTripId);
    }

    public static Optional<String> currentTripTitle() {
        return Optional.ofNullable(currentTripTitle);
    }

    // ---- 여행 상세 화면의 보기 상태 -------------------------------------------------

    public static Optional<LocalDate> selectedDate() {
        return Optional.ofNullable(selectedDate);
    }

    public static void setSelectedDate(LocalDate date) {
        selectedDate = date;
    }

    public static Set<Category> tripFilters() {
        Set<Category> copy = EnumSet.noneOf(Category.class);
        copy.addAll(tripFilters);
        return copy;
    }

    public static void setTripFilters(Set<Category> filters) {
        tripFilters.clear();
        tripFilters.addAll(filters);
    }

    public static MonthCalendar.Mode calendarMode() {
        return calendarMode;
    }

    public static void setCalendarMode(MonthCalendar.Mode mode) {
        calendarMode = mode == null ? MonthCalendar.Mode.MONTH : mode;
    }

    public static void clear() {
        currentGroupId = null;
        currentGroupName = null;
        clearTrip();
    }

    /** 삭제된 여행을 계속 가리키지 않도록, 지금 여행이 그 여행이면 잊는다. */
    public static void forgetTrip(long tripId) {
        if (currentTripId != null && currentTripId == tripId) {
            clearTrip();
        }
    }

    private static void clearTrip() {
        currentTripId = null;
        currentTripTitle = null;
        clearTripView();
    }

    private static void clearTripView() {
        selectedDate = null;
        tripFilters.clear();
        calendarMode = MonthCalendar.Mode.MONTH;
    }
}
