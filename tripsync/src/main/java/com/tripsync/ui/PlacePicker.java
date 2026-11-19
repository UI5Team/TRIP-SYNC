package com.tripsync.ui;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import com.tripsync.data.DataAccessException;
import com.tripsync.data.PlaceRepository;
import com.tripsync.data.ScheduleRepository;
import com.tripsync.data.WishlistRepository;
import com.tripsync.model.GeoPoint;
import com.tripsync.net.Messages.Place;
import com.tripsync.ui.map.MapMarker;
import com.tripsync.ui.map.TileMapView;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Window;

/**
 * '지도에서 찾기' 창. 장소 이름으로 검색해 결과를 지도에서 확인하고 고른다.
 * 검색으로 안 나오는 곳은 지도를 눌러 직접 위치를 정할 수 있다.
 */
public final class PlacePicker {

    private static final Color PIN = Color.web("#D4453A");

    private PlacePicker() {
    }

    /**
     * @param query       처음 검색어 (보통 장소명 칸의 글자). 비어 있지 않으면 바로 검색한다.
     * @param current     이미 정해 둔 위치 (없으면 null)
     * @param currentName 이미 정해 둔 위치의 이름
     * @param near        처음 지도를 보여 줄 곳 (보통 이 여행의 다른 장소). 없으면 null
     * @return 고른 장소. 취소하면 비어 있다.
     */
    public static Optional<Place> show(Window owner, String query, GeoPoint current, String currentName,
                                       GeoPoint near) {
        Dialog<Place> dialog = new Dialog<>();
        if (owner != null) {
            dialog.initOwner(owner);
        }
        dialog.setTitle("지도에서 장소 찾기");

        DialogPane pane = dialog.getDialogPane();
        Theme.styleDialog(pane);
        pane.getStyleClass().add("place-picker");
        ButtonType choose = new ButtonType("이 위치로 정하기", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancel = new ButtonType("취소", ButtonBar.ButtonData.CANCEL_CLOSE);
        pane.getButtonTypes().setAll(cancel, choose);

        TextField queryField = new TextField(query == null ? "" : query.trim());
        queryField.setPromptText("장소 이름 (예: 오사카성, 성산일출봉, 부산역)");
        HBox.setHgrow(queryField, Priority.ALWAYS);
        Button searchButton = new Button("검색");
        searchButton.getStyleClass().add("button-primary");
        searchButton.setMinWidth(Button.USE_PREF_SIZE);

        Label status = new Label("장소를 검색하거나, 지도를 눌러 위치를 직접 고르세요.");
        status.getStyleClass().add("card-meta");
        status.setWrapText(true);

        ListView<Place> results = new ListView<>();
        results.getStyleClass().add("place-results");
        results.setPrefWidth(300);
        results.setCellFactory(list -> new PlaceCell());
        results.setPlaceholder(new Label("검색 결과가 여기에 나옵니다"));

        TileMapView preview = new TileMapView();
        preview.getStyleClass().add("place-preview");
        preview.setPrefSize(440, 340);
        HBox.setHgrow(preview, Priority.ALWAYS);

        Label chosenLabel = new Label();
        chosenLabel.getStyleClass().add("place-chosen");
        chosenLabel.setWrapText(true);

        HBox searchRow = new HBox(10, queryField, searchButton);
        searchRow.setAlignment(Pos.CENTER_LEFT);
        HBox body = new HBox(14, results, preview);
        VBox.setVgrow(body, Priority.ALWAYS);
        VBox content = new VBox(10, searchRow, status, body, chosenLabel);
        content.setPadding(new Insets(18, 20, 6, 20));
        content.setPrefSize(800, 500);
        pane.setContent(content);

        Node chooseButton = pane.lookupButton(choose);
        chooseButton.getStyleClass().add("button-primary");
        Place[] chosen = {null};

        Runnable showChosen = () -> {
            Place place = chosen[0];
            chooseButton.setDisable(place == null);
            if (place == null) {
                preview.setMarkers(List.of());
                chosenLabel.setText("아직 고른 위치가 없습니다.");
                return;
            }
            preview.setMarkers(List.of(new MapMarker(0, MapMarker.Kind.PLACE, place.location(),
                    place.name(), place.location().shortText(), PIN, 0)));
            preview.setSelected(0L);
            preview.centerOn(place.location(), Math.max(preview.zoom(), 15));
            chosenLabel.setText("고른 위치: " + place.name()
                    + (place.address().isBlank() ? "" : "  ·  " + place.address()));
        };

        if (current != null) {
            chosen[0] = new Place(currentName == null || currentName.isBlank() ? "지정한 위치" : currentName,
                    "", current);
        } else if (near != null) {
            // 검색이 안 되면 이 근처를 눌러 바로 고를 수 있도록 여행 지역을 먼저 보여 준다.
            preview.centerOn(near, 13);
        }
        showChosen.run();

        results.getSelectionModel().selectedItemProperty().addListener((obs, old, place) -> {
            if (place != null) {
                chosen[0] = place;
                showChosen.run();
            }
        });

        preview.setOnMapClicked(point -> {
            String name = queryField.getText() == null || queryField.getText().isBlank()
                    ? "직접 고른 위치" : queryField.getText().trim();
            chosen[0] = new Place(name, "지도에서 직접 고른 위치", point);
            results.getSelectionModel().clearSelection();
            showChosen.run();
        });

        Runnable search = () -> {
            String text = queryField.getText() == null ? "" : queryField.getText().trim();
            if (text.length() < 2) {
                status.setText("검색어를 두 글자 이상 입력해 주세요.");
                return;
            }
            searchButton.setDisable(true);
            status.setText("'" + text + "' 검색 중…");
            // 외부 서비스를 기다리는 동안 창이 멈추지 않도록 백그라운드에서 부른다.
            CompletableFuture.supplyAsync(() -> PlaceRepository.search(text))
                    .whenComplete((places, error) -> Platform.runLater(() -> {
                        searchButton.setDisable(false);
                        if (error != null) {
                            Throwable cause = error.getCause() != null ? error.getCause() : error;
                            status.setText(cause instanceof DataAccessException
                                    ? cause.getMessage()
                                    : "장소를 검색하지 못했습니다. 잠시 후 다시 시도해 주세요.");
                            return;
                        }
                        results.getItems().setAll(places);
                        if (places.isEmpty()) {
                            status.setText("'" + text + "' 검색 결과가 없습니다. 지도 데이터에 한국어 이름이 없는 곳이 많으니 "
                                    + "현지어나 영어 이름(예: 海遊館)으로 찾거나, 지도를 눌러 직접 고르세요.");
                        } else {
                            status.setText("결과 " + places.size() + "개. 고르면 오른쪽 지도에서 위치를 확인할 수 있습니다.");
                            results.getSelectionModel().select(0);
                        }
                    }));
        };
        searchButton.setOnAction(e -> search.run());
        queryField.setOnAction(e -> {
            e.consume();   // Enter 가 '이 위치로 정하기' 까지 누르지 않게
            search.run();
        });

        dialog.setResultConverter(button -> button == choose ? chosen[0] : null);
        dialog.setOnShown(e -> {
            if (dialog.getDialogPane().getScene().getWindow() instanceof javafx.stage.Stage window) {
                WindowChrome.follow(window);
            }
            queryField.requestFocus();
            if (current == null && queryField.getText().trim().length() >= 2) {
                search.run();
            }
        });
        return dialog.showAndWait();
    }

    /** 이 여행에서 이미 위치가 정해진 곳 하나 (일정 → 후보 순). 없거나 읽지 못하면 null. */
    public static GeoPoint nearTrip(long tripId) {
        try {
            for (var item : ScheduleRepository.findAllByTrip(tripId)) {
                if (item.hasLocation()) {
                    return item.location();
                }
            }
            for (var wish : WishlistRepository.findAllByTrip(tripId)) {
                if (wish.hasLocation()) {
                    return wish.location();
                }
            }
        } catch (DataAccessException e) {
            // 지도의 처음 위치만 정하는 용도라 실패해도 기본 위치로 연다.
        }
        return null;
    }

    private static final class PlaceCell extends ListCell<Place> {
        @Override
        protected void updateItem(Place place, boolean empty) {
            super.updateItem(place, empty);
            if (empty || place == null) {
                setGraphic(null);
                setText(null);
                return;
            }
            Label name = new Label(place.name());
            name.getStyleClass().add("place-result-name");
            Label address = new Label(place.address());
            address.getStyleClass().add("place-result-address");
            address.setWrapText(true);
            address.setMaxWidth(260);
            setText(null);
            setGraphic(new VBox(2, name, address));
        }
    }
}
