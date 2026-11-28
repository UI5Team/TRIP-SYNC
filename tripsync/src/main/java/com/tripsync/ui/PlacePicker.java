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
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.stage.StageStyle;
import javafx.stage.Window;

/**
 * '지도에서 찾기' 창. 장소 이름으로 검색해 결과를 지도에서 확인하고 고른다.
 * 검색으로 안 나오는 곳은 지도를 눌러 직접 위치를 정할 수 있다.
 *
 * 생김새는 앱의 확인 창과 같은 둥근 패널이다 (Windows 제목줄 없음). 위쪽 머리글을 끌어 창을 옮기고,
 * ✕ · 취소 · Esc 로 닫는다.
 */
public final class PlacePicker {

    private static final Color PIN = Color.web("#D4453A");
    /** 버튼(약 36) + 위 여백 14 + 아래 여백 28 (app.css 의 .place-picker > .button-bar). */
    private static final double BUTTON_BAR_HEIGHT = 80;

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
        dialog.initStyle(StageStyle.TRANSPARENT);
        dialog.setTitle("지도에서 장소 찾기");

        DialogPane pane = dialog.getDialogPane();
        pane.getStyleClass().addAll("ts-dialog", "place-picker");
        Theme.styleDialog(pane);
        ButtonType choose = new ButtonType("이 위치로 정하기", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancel = new ButtonType("취소", ButtonBar.ButtonData.CANCEL_CLOSE);
        pane.getButtonTypes().setAll(cancel, choose);
        // 앱의 다른 화면(일정 편집 등)과 같은 순서: 취소 → 주요 버튼
        if (pane.lookup(".button-bar") instanceof ButtonBar bar) {
            bar.setButtonOrder(ButtonBar.BUTTON_ORDER_MAC_OS);
            // 버튼 줄의 높이 계산에 위아래 여백(CSS)이 빠져 창이 그만큼 작아지고 버튼이 내용과 겹친다 → 직접 정한다.
            bar.setMinHeight(BUTTON_BAR_HEIGHT);
            bar.setPrefHeight(BUTTON_BAR_HEIGHT);
        }
        Node chooseButton = pane.lookupButton(choose);
        chooseButton.getStyleClass().add("button-primary");
        Node cancelButton = pane.lookupButton(cancel);
        cancelButton.getStyleClass().add("dialog-cancel");

        // ---- 머리글: 아이콘 · 제목 · 설명 · 닫기 (끌어서 창 옮기기) ----
        StackPane iconCircle = new StackPane(Icons.of(Icons.Glyph.PIN, 20));
        iconCircle.getStyleClass().add("place-picker-icon");
        iconCircle.setMinSize(42, 42);
        iconCircle.setPrefSize(42, 42);
        iconCircle.setMaxSize(42, 42);

        Label title = new Label("지도에서 장소 찾기");
        title.getStyleClass().add("dialog-title");
        Label subtitle = new Label("장소 이름으로 검색해 오른쪽 지도에서 확인하고 고르세요. "
                + "검색으로 안 나오는 곳은 지도를 눌러 직접 고를 수 있습니다.");
        subtitle.getStyleClass().add("dialog-detail");
        subtitle.setWrapText(true);
        subtitle.setMinHeight(Region.USE_PREF_SIZE);
        VBox titles = new VBox(3, title, subtitle);
        HBox.setHgrow(titles, Priority.ALWAYS);

        Button close = new Button("✕");
        close.getStyleClass().add("place-picker-close");
        close.setOnAction(e -> ((Button) cancelButton).fire());

        HBox header = new HBox(14, iconCircle, titles, close);
        header.setAlignment(Pos.CENTER_LEFT);
        makeDraggable(header, pane);

        // ---- 검색줄 ----
        TextField queryField = new TextField(query == null ? "" : query.trim());
        queryField.setPromptText("장소 이름 (예: 오사카성, 성산일출봉, 부산역)");
        queryField.getStyleClass().add("place-search-field");
        HBox.setHgrow(queryField, Priority.ALWAYS);
        HBox searchBox = new HBox(10, Icons.of(Icons.Glyph.SEARCH, 16), queryField);
        searchBox.setAlignment(Pos.CENTER_LEFT);
        searchBox.getStyleClass().add("place-search-box");
        HBox.setHgrow(searchBox, Priority.ALWAYS);

        Button searchButton = new Button("검색");
        searchButton.getStyleClass().addAll("button-primary", "place-search-button");
        searchButton.setMinWidth(Button.USE_PREF_SIZE);

        HBox searchRow = new HBox(10, searchBox, searchButton);
        searchRow.setAlignment(Pos.CENTER_LEFT);

        Label status = new Label("장소를 검색하거나, 지도를 눌러 위치를 직접 고르세요.");
        status.getStyleClass().addAll("card-meta", "place-status");
        status.setWrapText(true);
        status.setMinHeight(Region.USE_PREF_SIZE);   // 긴 안내도 잘리지 않고 두 줄로

        // ---- 검색 결과 (왼쪽) ----
        ListView<Place> results = new ListView<>();
        results.getStyleClass().add("place-results");
        results.setCellFactory(list -> new PlaceCell());
        Label placeholder = new Label("검색 결과가 여기에 나옵니다");
        results.setPlaceholder(placeholder);
        VBox.setVgrow(results, Priority.ALWAYS);
        Label resultsTitle = new Label("검색 결과");
        resultsTitle.getStyleClass().add("place-section-title");
        VBox resultsColumn = new VBox(8, resultsTitle, results);
        resultsColumn.setPrefWidth(310);
        resultsColumn.setMinWidth(260);

        // ---- 지도 (오른쪽, 둥근 모서리) ----
        TileMapView preview = new TileMapView();
        preview.getStyleClass().add("place-preview");
        Label mapHint = new Label("지도를 눌러 직접 고를 수도 있어요");
        mapHint.getStyleClass().add("place-map-hint");
        mapHint.setMouseTransparent(true);
        StackPane.setAlignment(mapHint, Pos.TOP_RIGHT);
        StackPane.setMargin(mapHint, new Insets(10));
        StackPane mapFrame = new StackPane(preview, mapHint);
        mapFrame.getStyleClass().add("place-preview-frame");
        Rectangle clip = new Rectangle();
        clip.setArcWidth(26);
        clip.setArcHeight(26);
        clip.widthProperty().bind(mapFrame.widthProperty());
        clip.heightProperty().bind(mapFrame.heightProperty());
        mapFrame.setClip(clip);
        Label mapTitle = new Label("지도");
        mapTitle.getStyleClass().add("place-section-title");
        VBox.setVgrow(mapFrame, Priority.ALWAYS);
        VBox mapColumn = new VBox(8, mapTitle, mapFrame);
        HBox.setHgrow(mapColumn, Priority.ALWAYS);

        HBox body = new HBox(16, resultsColumn, mapColumn);
        VBox.setVgrow(body, Priority.ALWAYS);

        // ---- 고른 위치 ----
        Label chosenCaption = new Label("고른 위치");
        chosenCaption.getStyleClass().add("place-chosen-caption");
        Label chosenLabel = new Label();
        chosenLabel.getStyleClass().add("place-chosen");
        chosenLabel.setWrapText(true);
        chosenLabel.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);   // 긴 글이 '…' 로 잘리지 않게
        HBox chosenCard = new HBox(12, Icons.of(Icons.Glyph.PIN, 18), new VBox(2, chosenCaption, chosenLabel));
        chosenCard.setAlignment(Pos.CENTER_LEFT);
        chosenCard.getStyleClass().add("place-chosen-card");

        VBox content = new VBox(14, header, searchRow, status, body, chosenCard);
        content.getStyleClass().add("place-picker-content");
        content.setPrefSize(900, 600);
        pane.setContent(content);

        Place[] chosen = {null};

        Runnable showChosen = () -> {
            Place place = chosen[0];
            chooseButton.setDisable(place == null);
            chosenCard.getStyleClass().remove("place-chosen-set");
            if (place == null) {
                preview.setMarkers(List.of());
                chosenLabel.setText("아직 고른 위치가 없습니다.");
                return;
            }
            chosenCard.getStyleClass().add("place-chosen-set");
            preview.setMarkers(List.of(new MapMarker(0, MapMarker.Kind.PLACE, place.location(),
                    place.name(), place.location().shortText(), PIN, 0)));
            preview.setSelected(0L);
            preview.centerOn(place.location(), Math.max(preview.zoom(), 15));
            chosenLabel.setText(place.name()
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
            placeholder.setText("검색 중…");
            // 외부 서비스를 기다리는 동안 창이 멈추지 않도록 백그라운드에서 부른다.
            CompletableFuture.supplyAsync(() -> PlaceRepository.search(text))
                    .whenComplete((places, error) -> Platform.runLater(() -> {
                        searchButton.setDisable(false);
                        placeholder.setText("검색 결과가 여기에 나옵니다");
                        if (error != null) {
                            Throwable cause = error.getCause() != null ? error.getCause() : error;
                            status.setText(cause instanceof DataAccessException
                                    ? cause.getMessage()
                                    : "장소를 검색하지 못했습니다. 잠시 후 다시 시도해 주세요.");
                            return;
                        }
                        results.getItems().setAll(places);
                        if (places.isEmpty()) {
                            placeholder.setText("결과가 없습니다");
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
        dialog.setOnShowing(e -> {
            if (pane.getScene() != null) {
                pane.getScene().setFill(Color.TRANSPARENT);   // 둥근 모서리 밖은 투명하게
            }
        });
        dialog.setOnShown(e -> {
            // 창 크기는 스타일이 입혀지기 전에 정해져서 내용보다 조금 작을 수 있다 → 다시 맞추고 가운데로.
            Window window = pane.getScene().getWindow();
            window.sizeToScene();
            if (owner != null) {
                window.setX(owner.getX() + (owner.getWidth() - window.getWidth()) / 2);
                window.setY(Math.max(owner.getY(), owner.getY() + (owner.getHeight() - window.getHeight()) / 2));
            }
            queryField.requestFocus();
            if (current == null && queryField.getText().trim().length() >= 2) {
                search.run();
            }
        });
        return dialog.showAndWait();
    }

    /** 제목줄이 없는 창이라, 머리글을 끌면 창이 따라 움직이게 한다. */
    private static void makeDraggable(Region handle, DialogPane pane) {
        double[] offset = new double[2];
        handle.setOnMousePressed(e -> {
            Window window = pane.getScene().getWindow();
            offset[0] = window.getX() - e.getScreenX();
            offset[1] = window.getY() - e.getScreenY();
        });
        handle.setOnMouseDragged(e -> {
            Window window = pane.getScene().getWindow();
            window.setX(e.getScreenX() + offset[0]);
            window.setY(e.getScreenY() + offset[1]);
        });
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
            IconView icon = Icons.of(Icons.Glyph.PIN, 16);
            icon.getStyleClass().add("place-result-icon");
            Label name = new Label(place.name());
            name.getStyleClass().add("place-result-name");
            Label address = new Label(place.address());
            address.getStyleClass().add("place-result-address");
            address.setWrapText(true);
            address.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);   // 긴 글이 '…' 로 잘리지 않게
            address.setMaxWidth(240);
            HBox row = new HBox(10, icon, new VBox(2, name, address));
            row.setAlignment(Pos.TOP_LEFT);
            setText(null);
            setGraphic(row);
        }
    }
}
