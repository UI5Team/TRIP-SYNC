package com.tripsync.ui;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import com.tripsync.model.Category;
import com.tripsync.model.GeoPoint;
import com.tripsync.model.ScheduleItem;
import com.tripsync.model.WishlistItem;
import com.tripsync.ui.map.MapMarker;
import com.tripsync.ui.map.TileMapView;
import com.tripsync.util.Dates;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

/**
 * 여행 상세 오른쪽의 지도. 선택한 날의 일정을 번호 핀과 동선으로, 위시리스트 후보를 작은 원으로 보여 준다.
 *
 * 위치가 지정된 일정만 지도에 나온다. 위치가 없는 일정 수는 오른쪽 위에 알려 준다
 * (일정 편집의 '지도에서 찾기' 로 위치를 정할 수 있다).
 */
public class MapPanel extends StackPane {

    private final TileMapView map = new TileMapView();
    private final Label missingLabel = new Label();

    private List<ScheduleItem> schedules = List.of();
    private List<WishlistItem> wishes = List.of();
    private Set<String> lastMarkerKeys = Set.of();
    private boolean showRoute = true;
    private Consumer<Long> onScheduleSelected = id -> { };

    public MapPanel() {
        getStyleClass().add("map-panel");

        missingLabel.getStyleClass().add("map-missing");
        missingLabel.setVisible(false);
        missingLabel.setTooltip(new Tooltip("일정 편집에서 '지도에서 찾기' 로 위치를 정하면 지도에 나타납니다."));
        StackPane.setAlignment(missingLabel, Pos.TOP_RIGHT);
        StackPane.setMargin(missingLabel, new Insets(14));

        map.setOnMarkerClicked(marker -> {
            if (marker.kind() == MapMarker.Kind.SCHEDULE) {
                onScheduleSelected.accept(marker.id());
            }
        });

        getChildren().addAll(map, buildZoomControls(), buildRouteToggle(), missingLabel);
    }

    /** 선택한 날의 일정 (타임라인과 같은 순서). */
    public void setItems(List<ScheduleItem> scheduleItems) {
        schedules = scheduleItems == null ? List.of() : scheduleItems;
        rebuild();
    }

    /** 위시리스트 후보 (위치가 있는 것만 표시된다). */
    public void setWishes(List<WishlistItem> wishlistItems) {
        wishes = wishlistItems == null ? List.of() : wishlistItems;
        rebuild();
    }

    public void setOnScheduleSelected(Consumer<Long> listener) {
        onScheduleSelected = listener == null ? id -> { } : listener;
    }

    /** 타임라인에서 고른 일정을 지도에서도 강조하고, 화면 밖이면 그쪽으로 옮긴다. */
    public void select(Long scheduleId) {
        map.setSelected(scheduleId);
        if (scheduleId == null) {
            return;
        }
        for (ScheduleItem item : schedules) {
            if (item.id() == scheduleId && item.hasLocation()) {
                map.centerOn(item.location(), Math.max(map.zoom(), 14));
            }
        }
    }

    private void rebuild() {
        List<MapMarker> markers = new ArrayList<>();
        List<GeoPoint> route = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        int missing = 0;

        for (WishlistItem wish : wishes) {
            if (wish.hasLocation()) {
                markers.add(new MapMarker(wish.id(), MapMarker.Kind.WISH, wish.location(),
                        wish.placeName(), "후보", colorOf(wish.category()), 0));
                keys.add("w" + wish.id());
            }
        }
        for (int i = 0; i < schedules.size(); i++) {
            ScheduleItem item = schedules.get(i);
            if (!item.hasLocation()) {
                missing++;
                continue;
            }
            String time = item.hasTime() ? Dates.time(item.time()) : "시간 미정";
            markers.add(new MapMarker(item.id(), MapMarker.Kind.SCHEDULE, item.location(),
                    item.placeName(), time, colorOf(item.category()), i + 1));
            route.add(item.location());
            keys.add("s" + item.id());
        }

        map.setMarkers(markers);
        map.setRoute(route);
        map.setRouteVisible(showRoute);

        boolean noSchedulePins = route.isEmpty();
        map.setEmptyMessage(noSchedulePins
                ? (schedules.isEmpty()
                    ? "이 날짜에 표시할 일정이 없습니다"
                    : "위치가 지정된 일정이 없습니다. 일정 편집의 '지도에서 찾기' 로 장소를 정해 보세요.")
                : null);

        missingLabel.setText("위치 미지정 일정 " + missing + "개");
        missingLabel.setVisible(missing > 0 && !noSchedulePins);

        // 보여 줄 장소가 바뀌었을 때만 지도를 다시 맞춘다 (필터 전환 등에서 사용자가 옮긴 위치를 지킨다).
        if (!keys.equals(lastMarkerKeys)) {
            lastMarkerKeys = keys;
            map.fitToMarkers();
        }
    }

    private VBox buildZoomControls() {
        VBox box = new VBox(1,
                zoomButton("＋", "확대", () -> map.zoomBy(1)),
                zoomButton("－", "축소", () -> map.zoomBy(-1)),
                zoomButton("⊙", "모든 장소가 보이게", map::fitToMarkers));
        box.getStyleClass().add("map-zoom");
        StackPane.setAlignment(box, Pos.TOP_LEFT);
        StackPane.setMargin(box, new Insets(14));
        box.setMaxSize(34, 104);
        return box;
    }

    private Label zoomButton(String text, String tooltip, Runnable action) {
        Label button = new Label(text);
        button.getStyleClass().add("map-zoom-button");
        button.setAlignment(Pos.CENTER);
        button.setMinSize(34, 34);
        button.setPrefSize(34, 34);
        button.setTooltip(new Tooltip(tooltip));
        button.setOnMouseClicked(e -> action.run());
        return button;
    }

    private HBox buildRouteToggle() {
        Label dash = new Label("┄┄");
        dash.getStyleClass().add("map-toggle-dash");

        Label text = new Label("이동 경로 보기");
        text.getStyleClass().add("map-toggle-text");

        Label knob = new Label();
        knob.getStyleClass().addAll("map-toggle-knob", "map-toggle-knob-on");

        StackPane track = new StackPane(knob);
        track.getStyleClass().addAll("map-toggle-track", "map-toggle-track-on");
        track.setMinSize(38, 22);
        track.setPrefSize(38, 22);
        StackPane.setAlignment(knob, Pos.CENTER_RIGHT);

        HBox toggle = new HBox(9, dash, text, track);
        toggle.setAlignment(Pos.CENTER_LEFT);
        toggle.getStyleClass().add("map-toggle");
        toggle.setMaxSize(HBox.USE_PREF_SIZE, HBox.USE_PREF_SIZE);
        StackPane.setAlignment(toggle, Pos.BOTTOM_RIGHT);
        StackPane.setMargin(toggle, new Insets(14));

        toggle.setOnMouseClicked(e -> {
            showRoute = !showRoute;
            track.getStyleClass().remove("map-toggle-track-on");
            knob.getStyleClass().remove("map-toggle-knob-on");
            if (showRoute) {
                track.getStyleClass().add("map-toggle-track-on");
                knob.getStyleClass().add("map-toggle-knob-on");
            }
            StackPane.setAlignment(knob, showRoute ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
            map.setRouteVisible(showRoute);
        });
        return toggle;
    }

    /** 분류 색 (타임라인 점 · 배지와 같은 계열). */
    static Color colorOf(Category category) {
        return switch (category) {
            case SIGHT -> Color.web("#E0558F");
            case FOOD -> Color.web("#E08A1E");
            case CAFE -> Color.web("#8B5CE0");
            case STAY -> Color.web("#2EA362");
            case MOVE -> Color.web("#2F6FED");
            case SHOP -> Color.web("#C78B14");
            case ETC -> Color.web("#8491A6");
        };
    }
}
