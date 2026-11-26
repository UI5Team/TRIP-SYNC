package com.tripsync.controller;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import com.tripsync.data.DataAccessException;
import com.tripsync.data.GroupRepository;
import com.tripsync.data.RouteService;
import com.tripsync.data.SampleData;
import com.tripsync.data.ScheduleRepository;
import com.tripsync.data.TripRepository;
import com.tripsync.data.WeatherService;
import com.tripsync.data.WishlistRepository;
import com.tripsync.export.CalendarExport;
import com.tripsync.export.ItineraryPdf;
import com.tripsync.export.PngImages;
import com.tripsync.model.Category;
import com.tripsync.model.GeoPoint;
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
import com.tripsync.ui.Roulette;
import com.tripsync.ui.MonthCalendar;
import com.tripsync.ui.TimelineRow;
import com.tripsync.ui.Toast;
import com.tripsync.ui.TripCard;
import com.tripsync.ui.WeatherChip;
import com.tripsync.util.Dates;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.SplitPane;
import javafx.scene.image.WritableImage;
import javafx.scene.image.WritablePixelFormat;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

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
    @FXML private Button rouletteButton;
    @FXML private HBox weatherHolder;
    @FXML private MenuButton exportMenu;
    @FXML private SplitPane mainSplit;
    @FXML private SplitPane rightSplit;
    @FXML private VBox leftPanel;
    @FXML private VBox wishPanel;

    private final MonthCalendar calendar = new MonthCalendar();
    private final MapPanel map = new MapPanel();
    private final WeatherChip weather = new WeatherChip();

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
        weatherHolder.getChildren().add(weather);
        map.setOnScheduleSelected(this::selectSchedule);

        addScheduleButton.setOnAction(e -> openEditor(null, null));
        manageWishlistButton.setOnAction(e -> openWishlist());
        rouletteButton.setTooltip(new javafx.scene.control.Tooltip("후보 중 하나를 룰렛으로 골라 이 날짜 일정에 넣습니다"));
        rouletteButton.setOnAction(e -> {
            if (trip == null) {
                return;
            }
            Roulette.show(rouletteButton.getScene().getWindow(), wishes).ifPresent(item -> Router.navigate(
                    Route.SCHEDULE_EDIT, new ScheduleEditController.Request(trip.id(), selectedDate, null, item)));
        });

        buildViewModeBar();
        buildFilterBar();
        installSplits();
        buildExportMenu();
    }

    // ---- 내보내기: PDF 일정표 (OpenPDF) · 캘린더 파일 (biweekly) ------------------------------

    private void buildExportMenu() {
        MenuItem pdf = new MenuItem("PDF 일정표로 저장");
        pdf.setOnAction(e -> export("PDF 일정표", "일정표.pdf", "PDF 문서", "*.pdf", file -> {
            try (OutputStream out = Files.newOutputStream(file.toPath())) {
                ItineraryPdf.write(trip, groupName(), ScheduleRepository.findAllByTrip(trip.id()),
                        WishlistRepository.findAllByTrip(trip.id()), out);
            }
        }));
        MenuItem ics = new MenuItem("캘린더 파일(.ics)로 저장 — 구글 · Outlook · 휴대폰");
        ics.setOnAction(e -> export("캘린더 파일", "일정.ics", "iCalendar 파일", "*.ics", file -> {
            try (OutputStream out = Files.newOutputStream(file.toPath())) {
                CalendarExport.write(trip, ScheduleRepository.findAllByTrip(trip.id()), ZoneId.systemDefault(), out);
            }
        }));
        MenuItem card = new MenuItem("여행 카드 이미지로 저장 — 인스타 · 카톡 공유");
        card.setOnAction(e -> exportCard());
        exportMenu.getItems().setAll(pdf, ics, card);
    }

    /**
     * 지금 보고 있는 날의 여행 카드(1080×1920 PNG)를 만든다. 저장할 곳을 고르면 지도 타일을 기다려 카드를 찍고,
     * 파일로 저장하면서 클립보드에도 넣는다 (카톡 · 인스타에 바로 붙여넣기).
     */
    private void exportCard() {
        if (trip == null) {
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("여행 카드 이미지 저장");
        chooser.setInitialFileName(trip.title().replaceAll("[\\\\/:*?\"<>|]", "_") + " 여행카드.png");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PNG 이미지", "*.png"));
        File file = chooser.showSaveDialog(exportMenu.getScene().getWindow());
        if (file == null) {
            return;
        }
        exportMenu.setDisable(true);
        Toast.notice("여행 카드를 만드는 중입니다… 지도를 불러오는 데 몇 초 걸립니다.");
        TripCard.render(cardData(), map.copyForCard(2.0), image -> saveCard(image, file));
    }

    private void saveCard(WritableImage image, File file) {
        int width = (int) image.getWidth();
        int height = (int) image.getHeight();
        int[] argb = new int[width * height];
        image.getPixelReader().getPixels(0, 0, width, height, WritablePixelFormat.getIntArgbInstance(), argb, 0, width);
        ClipboardContent content = new ClipboardContent();
        content.putImage(image);
        boolean copied = Clipboard.getSystemClipboard().setContent(content);
        CompletableFuture.runAsync(() -> {
            try {
                PngImages.write(argb, width, height, file);
            } catch (IOException e) {
                throw new DataAccessException("여행 카드를 저장하지 못했습니다: " + e.getMessage(), e);
            }
        }).whenComplete((done, error) -> Platform.runLater(() -> {
            exportMenu.setDisable(false);
            if (error != null) {
                Throwable cause = error.getCause() != null ? error.getCause() : error;
                Toast.warn(cause.getMessage());
                return;
            }
            Toast.success("여행 카드를 저장했습니다: " + file.getName()
                    + (copied ? " — 클립보드에도 복사했으니 카톡 · 인스타에 바로 붙여넣을 수 있습니다." : ""));
            openFile(file);
        }));
    }

    /** 카드에 넣을 내용: 지도와 같은 일정(분류 필터 반영)과 번호, 구간 이동 시간, 날씨, 하루 합계. */
    public TripCard.Data cardData() {
        List<ScheduleItem> items = visibleSchedules();
        RouteService.DayRoute route = map.dayRoute().orElse(null);
        long locatedCount = items.stream().filter(ScheduleItem::hasLocation).count();
        List<TripCard.Stop> stops = new ArrayList<>();
        int located = 0;
        for (int i = 0; i < items.size(); i++) {
            ScheduleItem item = items.get(i);
            int number = 0;
            String move = null;
            if (item.hasLocation()) {
                number = i + 1;   // 지도 핀 번호와 같다
                if (route != null && located < locatedCount - 1 && located < route.legs().size()) {
                    RouteService.Leg leg = route.legs().get(located);
                    move = leg.mode().label() + " " + leg.detail();
                }
                located++;
            }
            stops.add(new TripCard.Stop(number, item.hasTime() ? Dates.time(item.time()) : null, item.placeName(),
                    item.category(), move));
        }
        long day = ChronoUnit.DAYS.between(trip.startDate(), selectedDate) + 1;
        return new TripCard.Data(trip.title(),
                Dates.period(trip.startDate(), trip.endDate()) + "  ·  " + Dates.duration(trip.startDate(), trip.endDate()),
                groupName(), day + "일차  ·  " + Dates.full(selectedDate),
                weather.hasForecast() ? weather.summary() : null, stops,
                route == null ? null : route.summary());
    }

    /** 테스트 · 시연 도구용: 화면의 지도 패널. */
    public MapPanel mapPanel() {
        return map;
    }

    /** 저장할 곳을 고르면 뒤에서 파일을 만들고, 다 되면 알려 주고 바로 연다. */
    private void export(String what, String suffix, String typeName, String pattern, Exporter exporter) {
        if (trip == null) {
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle(what + " 저장");
        // 파일 이름에 쓸 수 없는 글자(\ / : * ? " < > |)는 _ 로 바꾼다.
        chooser.setInitialFileName(trip.title().replaceAll("[\\\\/:*?\"<>|]", "_") + " " + suffix);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(typeName, pattern));
        File file = chooser.showSaveDialog(exportMenu.getScene().getWindow());
        if (file == null) {
            return;
        }
        exportMenu.setDisable(true);
        CompletableFuture.runAsync(() -> {
            try {
                exporter.write(file);
            } catch (IOException e) {
                throw new DataAccessException(e.getMessage(), e);
            }
        }).whenComplete((done, error) -> Platform.runLater(() -> {
            exportMenu.setDisable(false);
            if (error != null) {
                Throwable cause = error.getCause() != null ? error.getCause() : error;
                Toast.warn(what + "을(를) 만들지 못했습니다. " + cause.getMessage());
                return;
            }
            Toast.success(what + "을(를) 저장했습니다: " + file.getName());
            openFile(file);
        }));
    }

    @FunctionalInterface
    private interface Exporter {
        void write(File file) throws IOException;
    }

    private String groupName() {
        try {
            return GroupRepository.findById(trip.groupId()).map(group -> group.name()).orElse(null);
        } catch (DataAccessException e) {
            return null;
        }
    }

    /** 만든 파일을 기본 프로그램(PDF 뷰어 · 캘린더)으로 연다. 열 수 없으면 조용히 넘어간다. */
    private static void openFile(File file) {
        Thread opener = new Thread(() -> {
            try {
                if (java.awt.Desktop.isDesktopSupported()) {
                    java.awt.Desktop.getDesktop().open(file);
                }
            } catch (IOException | RuntimeException e) {
                // 연결된 프로그램이 없으면 파일만 남긴다.
            }
        }, "tripsync-open-file");
        opener.setDaemon(true);
        opener.start();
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
        refreshWeather();
    }

    /**
     * 고른 날의 날씨 (Open-Meteo). 장소는 그날 위치가 있는 첫 일정, 없으면 위치가 있는 후보 장소.
     * 네트워크를 기다리는 동안 화면이 멈추지 않도록 뒤에서 불러오고, 그사이 날짜를 바꿨으면 결과를 버린다.
     */
    private void refreshWeather() {
        GeoPoint place = null;
        String placeName = "";
        for (ScheduleItem item : daySchedules) {
            if (item.hasLocation()) {
                place = item.location();
                placeName = item.placeName();
                break;
            }
        }
        if (place == null) {
            for (WishlistItem wish : wishes) {
                if (wish.hasLocation()) {
                    place = wish.location();
                    placeName = wish.placeName();
                    break;
                }
            }
        }
        if (place == null) {
            weather.hide();   // 위치를 정한 곳이 없으면 날씨를 알 수 없다
            return;
        }
        LocalDate date = selectedDate;
        if (!WeatherService.inForecastRange(date, LocalDate.now())) {
            weather.showOutOfRange(date);
            return;
        }
        weather.showLoading();
        GeoPoint where = place;
        String name = placeName;
        Trip asked = trip;
        CompletableFuture.supplyAsync(() -> WeatherService.daily(where, date))
                .whenComplete((forecast, error) -> Platform.runLater(() -> {
                    if (trip != asked || !date.equals(selectedDate)) {
                        return;   // 그사이 다른 날 · 여행으로 옮겼다
                    }
                    if (error != null) {
                        Throwable cause = error.getCause() != null ? error.getCause() : error;
                        weather.showError(cause.getMessage());
                    } else if (forecast.isPresent()) {
                        weather.showForecast(forecast.get(), name);
                    } else {
                        weather.showOutOfRange(date);
                    }
                }));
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
