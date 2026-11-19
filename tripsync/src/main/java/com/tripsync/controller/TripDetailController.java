package com.tripsync.controller;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import com.tripsync.data.DataAccessException;
import com.tripsync.data.GroupRepository;
import com.tripsync.data.SampleData;
import com.tripsync.data.ScheduleRepository;
import com.tripsync.data.TripRepository;
import com.tripsync.data.WishlistRepository;
import com.tripsync.model.Category;
import com.tripsync.model.ScheduleItem;
import com.tripsync.model.Trip;
import com.tripsync.model.WishlistItem;
import com.tripsync.nav.AppContext;
import com.tripsync.nav.Route;
import com.tripsync.nav.RoutedController;
import com.tripsync.nav.Router;
import com.tripsync.ui.Dialogs;
import com.tripsync.ui.EmptyState;
import com.tripsync.ui.Icons;
import com.tripsync.ui.MapPanel;
import com.tripsync.ui.MonthCalendar;
import com.tripsync.ui.TimelineRow;
import com.tripsync.ui.Toast;
import com.tripsync.util.Dates;

import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

public class TripDetailController implements RoutedController {

    @FXML private HBox viewModeBar;
    @FXML private VBox calendarHolder;
    @FXML private Label dayHeaderLabel;
    @FXML private Label scheduleCountLabel;
    @FXML private VBox timelineBox;
    @FXML private Button addScheduleButton;

    @FXML private Label tripTitleLabel;
    @FXML private Label tripPeriodLabel;
    @FXML private Pane filterBar;
    @FXML private StackPane mapHolder;

    @FXML private HBox wishTabBar;
    @FXML private HBox wishStrip;
    @FXML private Button manageWishlistButton;
    @FXML private SplitPane mainSplit;
    @FXML private SplitPane rightSplit;
    @FXML private VBox leftPanel;
    @FXML private VBox wishPanel;

    private final MonthCalendar calendar = new MonthCalendar();
    private final MapPanel map = new MapPanel();

    private Trip trip;
    private LocalDate selectedDate;
    private Long selectedScheduleId;
    private final Set<Category> activeFilters = EnumSet.noneOf(Category.class);

    /** 선택한 날짜의 일정과 여행 전체 위시리스트. 필터를 바꿀 때는 DB 를 다시 읽지 않는다. */
    private List<ScheduleItem> daySchedules = List.of();
    private List<WishlistItem> wishes = List.of();

    @FXML
    private void initialize() {
        calendarHolder.getChildren().add(calendar);
        calendar.setOnDateSelected(this::onDateSelected);

        mapHolder.getChildren().add(map);
        map.setOnScheduleSelected(this::selectSchedule);

        addScheduleButton.setOnAction(e -> openEditor(null, null));
        manageWishlistButton.setOnAction(e -> openWishlist());

        buildViewModeBar();
        buildFilterBar();
        installSplits();
    }

    /**
     * 패널 경계를 끌어 크기를 바꿀 수 있다. 창 크기가 바뀌면 지도가 늘고 줄며, 왼쪽 일정 패널과
     * 아래 위시리스트는 사용자가 정한 크기(px)를 유지한다. 친구의 변경으로 화면을 다시 그려도 그대로다.
     */
    private void installSplits() {
        SplitPane.setResizableWithParent(leftPanel, false);
        SplitPane.setResizableWithParent(wishPanel, false);
        keepSize(mainSplit, mainSplit.widthProperty(), true,
                AppContext::leftPanelWidth, AppContext::setLeftPanelWidth);
        keepSize(rightSplit, rightSplit.heightProperty(), false,
                AppContext::wishPanelHeight, AppContext::setWishPanelHeight);
    }

    /** leading: 고정 크기 패널이 앞(왼쪽 · 위)에 있으면 true, 뒤(아래)에 있으면 false. */
    private static void keepSize(SplitPane split, javafx.beans.value.ObservableDoubleValue length, boolean leading,
                                 java.util.function.DoubleSupplier saved,
                                 java.util.function.DoubleConsumer save) {
        boolean[] ready = {false};
        length.addListener((obs, old, now) -> {
            double total = now.doubleValue();
            if (total <= 0) {
                return;
            }
            double px = Math.min(saved.getAsDouble(), total * 0.8);
            split.setDividerPositions(leading ? px / total : 1 - px / total);
            ready[0] = true;
        });
        split.getDividers().get(0).positionProperty().addListener((obs, old, now) -> {
            double total = length.get();
            if (ready[0] && total > 0) {
                save.accept(leading ? now.doubleValue() * total : (1 - now.doubleValue()) * total);
            }
        });
    }

    @Override
    public void onEnter(Object param) {
        Optional<Trip> loaded = loadTrip(param);

        if (loaded.isEmpty()) {
            showMissingTrip();
            return;
        }

        trip = loaded.get();
        syncGroupContext(trip);
        AppContext.setCurrentTrip(trip.id(), trip.title());

        tripTitleLabel.setText(trip.title());
        tripPeriodLabel.setText(Dates.period(trip.startDate(), trip.endDate())
                + "  ·  " + Dates.duration(trip.startDate(), trip.endDate()));

        // 일정 편집 등에서 돌아왔다면 보던 날짜 · 필터 · 보기 방식을 그대로 복원한다.
        LocalDate today = LocalDate.now();
        selectedDate = AppContext.selectedDate()
                .filter(trip::covers)
                .orElse(trip.covers(today) ? today : trip.startDate());
        AppContext.setSelectedDate(selectedDate);
        selectedScheduleId = null;

        activeFilters.clear();
        activeFilters.addAll(AppContext.tripFilters());

        calendar.setRange(trip.startDate(), trip.endDate());
        calendar.setMode(AppContext.calendarMode());
        calendar.setSelected(selectedDate);
        buildViewModeBar();
        buildFilterBar();

        addScheduleButton.setDisable(false);
        manageWishlistButton.setDisable(false);
        refreshAll();
    }

    private Optional<Trip> loadTrip(Object param) {
        Long tripId = param instanceof Long id ? id : AppContext.currentTripId().orElse(null);
        if (tripId == null) {
            return Optional.empty();
        }
        try {
            return TripRepository.findById(tripId);
        } catch (DataAccessException e) {
            Toast.warn(e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * 검색 결과처럼 모임을 거치지 않고 여행을 연 경우에도, 사이드바가 이 여행의 모임을
     * 가리키도록 맞춘다.
     */
    private void syncGroupContext(Trip openedTrip) {
        boolean sameGroup = AppContext.currentGroupId()
                .map(id -> id == openedTrip.groupId())
                .orElse(false);
        if (sameGroup) {
            return;
        }
        try {
            GroupRepository.findById(openedTrip.groupId())
                    .ifPresent(group -> AppContext.setCurrentGroup(group.id(), group.name()));
        } catch (DataAccessException e) {
            Toast.warn(e.getMessage());
        }
    }

    private void buildViewModeBar() {
        viewModeBar.getChildren().clear();
        addModeButton("일", MonthCalendar.Mode.DAY);
        addModeButton("주", MonthCalendar.Mode.WEEK);
        addModeButton("월", MonthCalendar.Mode.MONTH);
    }

    private void addModeButton(String label, MonthCalendar.Mode mode) {
        Button button = new Button(label);
        button.getStyleClass().add("segment");
        if (calendar.getMode() == mode) {
            button.getStyleClass().add("segment-active");
        }
        button.setOnAction(e -> {
            calendar.setMode(mode);
            AppContext.setCalendarMode(mode);
            buildViewModeBar();
        });
        viewModeBar.getChildren().add(button);
    }

    private void buildFilterBar() {
        filterBar.getChildren().clear();
        filterBar.getChildren().add(filterChip("전체", null));
        for (Category category : Category.values()) {
            filterBar.getChildren().add(filterChip(category.label(), category));
        }
    }

    private Node filterChip(String text, Category category) {
        boolean active = category == null ? activeFilters.isEmpty() : activeFilters.contains(category);

        Label label = new Label(text);
        label.getStyleClass().add("filter-chip-label");

        HBox chip = new HBox(5);
        chip.setAlignment(Pos.CENTER);
        if (category != null) {
            chip.getChildren().add(Icons.of(Icons.forCategory(category), 13));
        }
        chip.getChildren().add(label);
        chip.getStyleClass().add("filter-chip");
        if (active) {
            chip.getStyleClass().add("filter-chip-active");
        }

        chip.setOnMouseClicked(e -> {
            if (category == null) {
                activeFilters.clear();
            } else if (!activeFilters.add(category)) {
                activeFilters.remove(category);
            }
            AppContext.setTripFilters(activeFilters);
            selectedScheduleId = null;
            buildFilterBar();
            refreshFiltered();
        });
        return chip;
    }

    private void onDateSelected(LocalDate date) {
        selectedDate = date;
        AppContext.setSelectedDate(date);
        selectedScheduleId = null;
        refreshAll();
    }

    private void refreshAll() {
        try {
            calendar.setMarkedDates(ScheduleRepository.findDatesByTrip(trip.id()));
            daySchedules = ScheduleRepository.findByTripAndDate(trip.id(), selectedDate);
            wishes = WishlistRepository.findAllByTrip(trip.id());
        } catch (DataAccessException e) {
            daySchedules = List.of();
            wishes = List.of();
            Toast.warn(e.getMessage());
        }
        dayHeaderLabel.setText(Dates.full(selectedDate));
        refreshFiltered();
    }

    private void refreshFiltered() {
        renderTimeline();
        renderMap();
        renderWishStrip();
    }

    private boolean passesFilter(Category category) {
        return activeFilters.isEmpty() || activeFilters.contains(category);
    }

    private List<ScheduleItem> visibleSchedules() {
        List<ScheduleItem> filtered = new ArrayList<>();
        for (ScheduleItem item : daySchedules) {
            if (passesFilter(item.category())) {
                filtered.add(item);
            }
        }
        return filtered;
    }

    private void renderTimeline() {
        timelineBox.getChildren().clear();

        List<ScheduleItem> items = visibleSchedules();
        scheduleCountLabel.setText(daySchedules.isEmpty() ? "" : daySchedules.size() + "개");

        if (daySchedules.isEmpty()) {
            timelineBox.getChildren().add(EmptyState
                    .of("이 날짜에 일정이 없습니다", "아래 버튼으로 장소와 시간을 추가해 보세요.")
                    .secondary("샘플 일정 채우기", this::fillSample)
                    .build());
            return;
        }

        if (items.isEmpty()) {
            timelineBox.getChildren().add(EmptyState
                    .of("선택한 분류의 일정이 없습니다", "위쪽 분류 칩을 눌러 전체를 다시 볼 수 있습니다.")
                    .primary("전체 보기", () -> {
                        activeFilters.clear();
                        AppContext.setTripFilters(activeFilters);
                        buildFilterBar();
                        refreshFiltered();
                    })
                    .build());
            return;
        }

        for (int i = 0; i < items.size(); i++) {
            ScheduleItem item = items.get(i);
            timelineBox.getChildren().add(new TimelineRow(
                    item,
                    Long.valueOf(item.id()).equals(selectedScheduleId),
                    i == 0,
                    i == items.size() - 1,
                    () -> selectSchedule(item.id()),
                    () -> openEditor(item.id(), null),
                    () -> deleteSchedule(item)));
        }
    }

    private void renderMap() {
        List<WishlistItem> visibleWishes = new ArrayList<>();
        for (WishlistItem item : wishes) {
            if (passesFilter(item.category())) {
                visibleWishes.add(item);
            }
        }
        map.setWishes(visibleWishes);
        map.setItems(visibleSchedules());
        map.select(selectedScheduleId);
    }

    /** 타임라인 행이나 지도 핀을 누르면 두 곳에서 함께 강조한다. */
    private void selectSchedule(long scheduleId) {
        selectedScheduleId = scheduleId;
        renderTimeline();
        map.select(scheduleId);
    }

    private void renderWishStrip() {
        wishStrip.getChildren().clear();
        buildWishTabs();

        List<WishlistItem> items = new ArrayList<>();
        for (WishlistItem item : wishes) {
            if (passesFilter(item.category())) {
                items.add(item);
            }
        }

        if (items.isEmpty()) {
            Label hint = new Label(wishes.isEmpty()
                    ? "후보 장소가 없습니다. ‘＋ 장소 추가’ 로 가고 싶은 곳을 모아 보세요."
                    : "선택한 분류에 해당하는 후보가 없습니다.");
            hint.getStyleClass().add("wish-empty");
            wishStrip.getChildren().add(hint);
            return;
        }

        for (WishlistItem item : items) {
            wishStrip.getChildren().add(wishCard(item));
        }
    }

    private void buildWishTabs() {
        wishTabBar.getChildren().clear();
        Label count = new Label("전체 " + wishes.size());
        count.getStyleClass().add("wish-count");
        wishTabBar.getChildren().add(count);
    }

    private Node wishCard(WishlistItem item) {
        Label name = new Label(item.placeName());
        name.getStyleClass().add("wish-card-title");
        name.setTextOverrun(OverrunStyle.ELLIPSIS);
        name.setMaxWidth(150);

        Label badge = new Label(item.category().label());
        badge.getStyleClass().addAll("category-badge", item.category().styleClass());

        Label note = new Label(item.hasNote() ? item.note() : " ");
        note.getStyleClass().add("wish-card-note");
        note.setWrapText(true);
        note.setMaxWidth(150);

        Button add = new Button("일정에 추가");
        add.getStyleClass().add("wish-card-button");
        add.setMaxWidth(Double.MAX_VALUE);
        add.setOnAction(e -> openEditor(null, item));

        VBox card = new VBox(6, name, badge, note);
        card.getStyleClass().add("wish-card");
        card.setPrefWidth(174);
        card.setMinWidth(174);

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);
        card.getChildren().addAll(spacer, add);
        card.setAlignment(Pos.TOP_LEFT);
        return card;
    }

    private void fillSample() {
        try {
            SampleData.fillDay(trip.id(), selectedDate);
            SampleData.fillWishes(trip.id());
            Toast.success("샘플 일정과 후보 장소를 채웠습니다. 레이아웃 확인용 데이터입니다.");
        } catch (DataAccessException e) {
            Toast.warn(e.getMessage());
        }
        refreshAll();
    }

    private void openEditor(Long scheduleId, WishlistItem fromWish) {
        if (trip == null) {
            return;
        }
        Router.navigate(Route.SCHEDULE_EDIT,
                new ScheduleEditController.Request(trip.id(), selectedDate, scheduleId, fromWish));
    }

    private void openWishlist() {
        if (trip != null) {
            Router.navigate(Route.WISHLIST, trip.id());
        }
    }

    private void deleteSchedule(ScheduleItem item) {
        if (!Dialogs.confirm("일정 삭제",
                "'" + item.placeName() + "' 일정을 삭제합니다.",
                "이 작업은 되돌릴 수 없습니다.",
                "삭제")) {
            return;
        }
        try {
            ScheduleRepository.delete(item.id());
            if (Long.valueOf(item.id()).equals(selectedScheduleId)) {
                selectedScheduleId = null;
            }
            Toast.success("일정을 삭제했습니다.");
        } catch (DataAccessException e) {
            Toast.warn(e.getMessage());
        }
        refreshAll();
    }

    private void showMissingTrip() {
        trip = null;
        tripTitleLabel.setText("여행을 찾을 수 없습니다");
        tripPeriodLabel.setText("요청한 여행이 삭제되었거나 번호가 올바르지 않습니다.");
        dayHeaderLabel.setText("");
        scheduleCountLabel.setText("");

        addScheduleButton.setDisable(true);
        manageWishlistButton.setDisable(true);

        timelineBox.getChildren().clear();
        timelineBox.getChildren().add(EmptyState
                .of("여행 정보를 불러올 수 없습니다", "모임으로 돌아가 여행을 다시 선택해 주세요.")
                .primary("모임 목록으로", () -> Router.resetTo(Route.GROUP_LIST, null))
                .build());

        wishStrip.getChildren().clear();
        wishTabBar.getChildren().clear();
        map.setItems(List.of());
    }
}
