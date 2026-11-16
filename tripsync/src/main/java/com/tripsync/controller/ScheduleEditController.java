package com.tripsync.controller;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.tripsync.data.DataAccessException;
import com.tripsync.data.ScheduleRepository;
import com.tripsync.data.TripRepository;
import com.tripsync.model.Category;
import com.tripsync.model.GeoPoint;
import com.tripsync.model.ScheduleItem;
import com.tripsync.model.Trip;
import com.tripsync.model.WishlistItem;
import com.tripsync.nav.AppContext;
import com.tripsync.nav.RoutedController;
import com.tripsync.nav.Router;
import com.tripsync.ui.Icons;
import com.tripsync.ui.PlacePicker;
import com.tripsync.ui.Toast;
import com.tripsync.util.Dates;

import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DateCell;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;

public class ScheduleEditController implements RoutedController {

    /**
     * @param date 미리 채울 날짜. null 이면 여행 상세에서 보던 날짜, 그것도 없으면 여행 첫날.
     */
    public record Request(long tripId, LocalDate date, Long scheduleId, WishlistItem fromWish) {

        public Request(long tripId, LocalDate date, Long scheduleId) {
            this(tripId, date, scheduleId, null);
        }
    }

    private static final int MAX_PLACE_LENGTH = 50;
    private static final String OUTSIDE_TRIP = "date-cell-outside";

    @FXML private Label headingLabel;
    @FXML private DatePicker datePicker;
    @FXML private ComboBox<String> timeComboBox;
    @FXML private Label dateErrorLabel;
    @FXML private TextField placeNameField;
    @FXML private ComboBox<String> categoryComboBox;
    @FXML private Label placeErrorLabel;
    @FXML private Label locationLabel;
    @FXML private Button pickLocationButton;
    @FXML private Button clearLocationButton;
    @FXML private TextArea memoArea;
    @FXML private Button cancelButton;
    @FXML private Button saveButton;

    private Trip trip;
    private Long editingId;
    /** 지도에 표시할 위치 (선택). */
    private GeoPoint location;
    private String locationName;

    @FXML
    private void initialize() {
        List<String> categoryLabels = new ArrayList<>();
        for (Category category : Category.values()) {
            categoryLabels.add(category.label());
        }
        categoryComboBox.setItems(FXCollections.observableArrayList(categoryLabels));
        timeComboBox.setItems(FXCollections.observableArrayList(buildTimeOptions()));

        // 여행 기간 밖의 날짜는 고를 수 없게 한다. 저장해도 캘린더에서 볼 수 없는 날짜이기 때문.
        datePicker.setDayCellFactory(picker -> new DateCell() {
            @Override
            public void updateItem(LocalDate item, boolean empty) {
                super.updateItem(item, empty);
                boolean outside = !empty && item != null && trip != null && !trip.covers(item);
                setDisable(outside);
                getStyleClass().remove(OUTSIDE_TRIP);
                if (outside) {
                    getStyleClass().add(OUTSIDE_TRIP);
                }
            }
        });

        cancelButton.setOnAction(e -> Router.back());
        saveButton.setOnAction(e -> handleSave());

        placeNameField.textProperty().addListener((obs, old, now) -> hidePlaceError());

        locationLabel.setGraphic(Icons.of(Icons.Glyph.PIN, 15));
        pickLocationButton.setOnAction(e -> pickLocation());
        clearLocationButton.setOnAction(e -> {
            location = null;
            locationName = null;
            refreshLocation();
        });
        datePicker.valueProperty().addListener((obs, old, now) -> hideDateError());
    }

    @Override
    public void onEnter(Object param) {
        Request request = param instanceof Request value ? value : null;

        Long tripId = request != null ? Long.valueOf(request.tripId()) : AppContext.currentTripId().orElse(null);
        editingId = request != null ? request.scheduleId() : null;
        trip = loadTrip(tripId);

        Optional<ScheduleItem> existing = Optional.empty();
        if (trip != null && editingId != null) {
            try {
                existing = ScheduleRepository.findById(editingId)
                        .filter(item -> item.tripId() == trip.id());
            } catch (DataAccessException e) {
                Toast.warn(e.getMessage());
            }
        }

        if (existing.isPresent()) {
            ScheduleItem item = existing.get();
            headingLabel.setText("일정 수정");
            datePicker.setValue(item.date());
            timeComboBox.getEditor().setText(item.hasTime() ? Dates.time(item.time()) : "");
            placeNameField.setText(item.placeName());
            categoryComboBox.setValue(item.category().label());
            memoArea.setText(item.memo() == null ? "" : item.memo());
            location = item.location();
            locationName = item.placeName();
        } else {
            editingId = null;
            WishlistItem seed = request == null ? null : request.fromWish();

            headingLabel.setText(seed == null ? "일정 추가" : "위시리스트에서 일정 추가");
            datePicker.setValue(defaultDate(request));
            timeComboBox.setValue(null);
            timeComboBox.getEditor().clear();
            placeNameField.setText(seed == null ? "" : seed.placeName());
            categoryComboBox.setValue(seed == null
                    ? Category.SIGHT.label()
                    : seed.category().label());
            memoArea.setText(seed == null || !seed.hasNote() ? "" : seed.note());
            location = seed == null ? null : seed.location();
            locationName = seed == null ? null : seed.placeName();
        }
        refreshLocation();

        saveButton.setDisable(trip == null);
        hideDateError();
        hidePlaceError();
        placeNameField.requestFocus();
    }

    private Trip loadTrip(Long tripId) {
        if (tripId == null) {
            return null;
        }
        try {
            return TripRepository.findById(tripId).orElse(null);
        } catch (DataAccessException e) {
            Toast.warn(e.getMessage());
            return null;
        }
    }

    /** 요청한 날짜 → 여행 상세에서 보던 날짜 → 여행 첫날 순으로, 여행 기간 안의 날짜를 고른다. */
    private LocalDate defaultDate(Request request) {
        if (trip == null) {
            return request != null ? request.date() : null;
        }
        if (request != null && trip.covers(request.date())) {
            return request.date();
        }
        boolean viewingThisTrip = AppContext.currentTripId().map(id -> id == trip.id()).orElse(false);
        if (viewingThisTrip) {
            Optional<LocalDate> viewed = AppContext.selectedDate().filter(trip::covers);
            if (viewed.isPresent()) {
                return viewed.get();
            }
        }
        return trip.startDate();
    }

    private static List<String> buildTimeOptions() {
        List<String> options = new ArrayList<>();
        for (int hour = 6; hour <= 23; hour++) {
            options.add(String.format("%02d:00", hour));
            options.add(String.format("%02d:30", hour));
        }
        return options;
    }

    private void handleSave() {
        LocalDate date = datePicker.getValue();
        String placeName = placeNameField.getText() == null ? "" : placeNameField.getText().trim();

        if (trip == null) {
            Toast.warn("여행을 먼저 선택해 주세요.");
            return;
        }
        if (date == null) {
            showDateError("날짜를 선택해 주세요.");
            return;
        }
        if (!trip.covers(date)) {
            showDateError("여행 기간(" + Dates.period(trip.startDate(), trip.endDate())
                    + ") 안의 날짜를 선택해 주세요.");
            return;
        }
        if (placeName.isEmpty()) {
            showPlaceError("장소명을 입력해 주세요.");
            return;
        }
        if (placeName.length() > MAX_PLACE_LENGTH) {
            showPlaceError("장소명은 " + MAX_PLACE_LENGTH + "자 이내로 입력해 주세요.");
            return;
        }

        String rawTime = timeComboBox.getEditor().getText();
        LocalTime time = null;
        if (rawTime != null && !rawTime.isBlank()) {
            time = Dates.parseTime(rawTime);
            if (time == null) {
                showDateError("시간은 HH:mm 형식으로 입력해 주세요. (예: 14:30)");
                return;
            }
        }

        Category category = Category.fromLabel(categoryComboBox.getValue());
        String memo = memoArea.getText() == null ? "" : memoArea.getText().trim();

        try {
            if (editingId == null) {
                // 추가한 사람은 서버가 로그인한 계정으로 채운다.
                ScheduleRepository.create(new ScheduleItem(
                        ScheduleItem.UNSAVED, trip.id(), date, time, placeName, category, memo, null, location));
                Toast.success("일정을 추가했습니다. " + placeName);
            } else {
                ScheduleRepository.update(new ScheduleItem(
                        editingId, trip.id(), date, time, placeName, category, memo, null, location));
                Toast.success("일정을 수정했습니다. " + placeName);
            }
        } catch (DataAccessException e) {
            showPlaceError(e.getMessage() + " 입력한 내용은 그대로 두었으니 다시 시도해 주세요.");
            return;
        }

        // 여행 상세로 돌아가면 방금 저장한 날짜가 열리도록 한다.
        if (AppContext.currentTripId().map(id -> id == trip.id()).orElse(false)) {
            AppContext.setSelectedDate(date);
        }
        Router.back();
    }

    // ---- 위치 ------------------------------------------------------------------------

    private void pickLocation() {
        String query = placeNameField.getText() == null ? "" : placeNameField.getText().trim();
        PlacePicker.show(placeNameField.getScene().getWindow(), query, location, locationName,
                        trip == null ? null : PlacePicker.nearTrip(trip.id()))
                .ifPresent(place -> {
                    location = place.location();
                    locationName = place.name();
                    if (placeNameField.getText() == null || placeNameField.getText().isBlank()) {
                        placeNameField.setText(place.name());
                    }
                    refreshLocation();
                });
    }

    private void refreshLocation() {
        boolean has = location != null;
        locationLabel.setText(has
                ? (locationName == null || locationName.isBlank() ? "" : locationName + "  ·  ") + location.shortText()
                : "위치 없음 — 지도에는 표시되지 않습니다");
        locationLabel.getStyleClass().remove("location-empty");
        if (!has) {
            locationLabel.getStyleClass().add("location-empty");
        }
        clearLocationButton.setDisable(!has);
        pickLocationButton.setText(has ? "위치 바꾸기" : "지도에서 찾기");
    }

    private void showDateError(String message) {
        dateErrorLabel.setText(message);
        dateErrorLabel.setVisible(true);
        dateErrorLabel.setManaged(true);
    }

    private void hideDateError() {
        dateErrorLabel.setVisible(false);
        dateErrorLabel.setManaged(false);
    }

    private void showPlaceError(String message) {
        placeErrorLabel.setText(message);
        placeErrorLabel.setVisible(true);
        placeErrorLabel.setManaged(true);
        if (!placeNameField.getStyleClass().contains("field-error")) {
            placeNameField.getStyleClass().add("field-error");
        }
        placeNameField.requestFocus();
    }

    private void hidePlaceError() {
        placeErrorLabel.setVisible(false);
        placeErrorLabel.setManaged(false);
        placeNameField.getStyleClass().remove("field-error");
    }
}
