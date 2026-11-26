package com.tripsync.ui;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import com.tripsync.data.RouteService;
import com.tripsync.model.Category;
import com.tripsync.model.GeoPoint;
import com.tripsync.model.ScheduleItem;
import com.tripsync.model.WishlistItem;
import com.tripsync.ui.map.MapMarker;
import com.tripsync.ui.map.RouteLine;
import com.tripsync.ui.map.TileMapView;
import com.tripsync.util.Dates;

import javafx.application.Platform;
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
 *
 * 동선은 먼저 장소 사이를 점선 직선으로 잇고, 실제 길(RouteService, OSRM)이 도착하면 길을 따라 다시 그린다.
 * 구간마다 '도보 12분 · 0.9km' 이름표가 붙고, 오른쪽 아래에 그날 총 이동 거리 · 시간이 나온다.
 *
 * '동선 재생' 을 누르면 그날 동선을 따라 점이 움직이며 장소를 차례로 방문한다 (RoutePlayer).
 */
public class MapPanel extends StackPane {

    private final TileMapView map = new TileMapView();
    private final Label missingLabel = new Label();
    private final Label routeSummary = new Label();
    private final Tooltip routeSummaryTip = new Tooltip();
    /** 지금 실제 길을 받아 두었거나 받는 중인 장소 목록. 같으면 다시 묻지 않는다. */
    private List<GeoPoint> routedStops = List.of();
    /** routedStops 의 실제 길 (아직 없거나 실패하면 null). */
    private RouteService.DayRoute dayRoute;
    private List<MapMarker> lastMarkers = List.of();
    private List<RouteLine> lastRoadLines = List.of();
    /** 지도에 번호 핀으로 나온 일정 (위치가 있는 것, 번호 순서). */
    private List<ScheduleItem> routeItems = List.of();

    private final Label playButton = new Label("▶  동선 재생");
    private final Label playTitle = new Label();
    private final Label playSubtitle = new Label();
    private final VBox playCaption = new VBox(2, playTitle, playSubtitle);
    private final RoutePlayer player;
    /** 실제 길을 받는 중인지 (재생을 누르면 길이 도착할 때까지 기다렸다가 시작한다). */
    private boolean routeLoading;
    private boolean playWhenReady;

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

        playButton.getStyleClass().add("map-play");
        playButton.setTooltip(new Tooltip("그날 동선을 따라 장소를 차례로 방문하는 애니메이션"));
        playButton.setOnMouseClicked(e -> togglePlayback());
        playButton.setVisible(false);
        StackPane.setAlignment(playButton, Pos.BOTTOM_RIGHT);
        StackPane.setMargin(playButton, new Insets(0, 14, 66, 0));

        playTitle.getStyleClass().add("map-playback-title");
        playSubtitle.getStyleClass().add("map-playback-subtitle");
        playCaption.getStyleClass().add("map-playback-caption");
        playCaption.setAlignment(Pos.CENTER);
        playCaption.setMouseTransparent(true);
        playCaption.setVisible(false);
        playCaption.setMaxSize(VBox.USE_PREF_SIZE, VBox.USE_PREF_SIZE);
        StackPane.setAlignment(playCaption, Pos.TOP_CENTER);
        StackPane.setMargin(playCaption, new Insets(14));

        player = new RoutePlayer(map, playCaption, playTitle, playSubtitle, () -> {
            playButton.setText("▶  동선 재생");
            map.setRouteVisible(showRoute);
        });
        // 다른 화면으로 옮기면 재생을 멈춘다.
        sceneProperty().addListener((obs, old, now) -> {
            if (now == null && player.isPlaying()) {
                player.stop();
            }
        });

        getChildren().addAll(map, buildZoomControls(), buildRouteToggle(), missingLabel, playButton, playCaption);
    }

    /** 동선 재생을 시작하거나 멈춘다. */
    public void togglePlayback() {
        if (playWhenReady) {
            playWhenReady = false;   // 길을 기다리던 중 다시 누르면 취소
            playButton.setText("▶  동선 재생");
            return;
        }
        if (player.isPlaying()) {
            player.stop();
            return;
        }
        if (routeLoading) {
            playWhenReady = true;    // 실제 길이 오면 바로 시작한다 (직선으로 시작했다가 끊기지 않게)
            playButton.setText("길 찾는 중…");
            return;
        }
        List<List<GeoPoint>> legs = map.legPaths();
        if (routeItems.size() < 2 || legs.size() != routeItems.size() - 1) {
            Toast.warn("위치가 정해진 일정이 2곳 이상 있어야 동선을 재생할 수 있습니다.");
            return;
        }
        List<RoutePlayer.Stop> stops = new ArrayList<>();
        for (ScheduleItem item : routeItems) {
            stops.add(new RoutePlayer.Stop(item.id(), item.placeName(), item.hasTime() ? Dates.time(item.time()) : null));
        }
        List<String> labels = new ArrayList<>();
        for (int i = 0; i < legs.size(); i++) {
            labels.add(dayRoute == null ? null
                    : dayRoute.legs().get(i).mode().label() + " " + dayRoute.legs().get(i).detail());
        }
        if (!showRoute) {
            map.setRouteVisible(true);   // 재생 중에는 길이 보여야 한다
        }
        playButton.setText("■  멈춤");
        player.play(stops, legs, labels, dayRoute == null ? null : dayRoute.summary());
    }

    public boolean isPlaying() {
        return player.isPlaying();
    }

    /** 재생을 눌렀고 실제 길이 오기를 기다리는 중인지. */
    public boolean isPlaybackPending() {
        return playWhenReady;
    }

    /** 지금 날의 실제 길 (아직 없거나 받지 못했으면 비어 있다). */
    public Optional<RouteService.DayRoute> dayRoute() {
        return Optional.ofNullable(dayRoute);
    }

    /**
     * 공유용 카드에 넣을 지도: 지금 지도와 같은 핀 · 동선을 가진 새 지도. 이름표는 빼고 핀 · 선은 크게 그린다
     * (카드에는 장소 목록이 따로 있다). 크기를 정해 화면(Scene)에 넣은 뒤 fitToMarkers 로 맞춘다.
     */
    public TileMapView copyForCard(double decorationScale) {
        TileMapView copy = new TileMapView();
        copy.setAlwaysLight(true);
        copy.setLabelsVisible(false);
        copy.setDecorationScale(decorationScale);
        copy.setMarkers(lastMarkers);
        copy.setRoute(routeItems.stream().map(ScheduleItem::location).toList());
        copy.setRoadRoute(lastRoadLines);
        copy.setAttributionExtra(lastRoadLines.isEmpty() ? null : RouteService.ATTRIBUTION);
        return copy;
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
        List<ScheduleItem> located = new ArrayList<>();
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
            located.add(item);
            keys.add("s" + item.id());
        }

        if (player.isPlaying() && !route.equals(routedStops)) {
            player.stop();   // 재생하던 날의 장소가 바뀌었다
        }
        lastMarkers = List.copyOf(markers);
        routeItems = List.copyOf(located);
        playButton.setVisible(route.size() >= 2);
        map.setMarkers(markers);
        map.setRoute(route);
        map.setRouteVisible(showRoute);
        requestRoadRoute(route);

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

    /** 장소 목록이 바뀌었을 때만 실제 길을 새로 구한다. 늦게 온 예전 결과는 버린다. */
    private void requestRoadRoute(List<GeoPoint> stops) {
        if (stops.equals(routedStops)) {
            return;
        }
        List<GeoPoint> asked = List.copyOf(stops);
        routedStops = asked;
        routeLoading = false;
        if (playWhenReady) {
            playWhenReady = false;   // 다른 날로 옮겼다
            playButton.setText("▶  동선 재생");
        }
        dayRoute = null;
        lastRoadLines = List.of();
        map.setRoadRoute(List.of());
        map.setAttributionExtra(null);
        if (asked.size() < 2) {
            showSummary(null, null);
            return;
        }
        showSummary("길 찾는 중…", "장소 사이의 실제 길과 이동 시간을 불러오는 중입니다.");
        routeLoading = true;
        RouteService.dayRoute(asked).whenComplete((result, error) -> Platform.runLater(() -> {
            if (!asked.equals(routedStops)) {
                return;   // 그사이 다른 날 · 다른 장소로 바뀌었다
            }
            routeLoading = false;
            if (playWhenReady) {
                Platform.runLater(() -> {   // 아래에서 길을 그린 다음에 시작한다
                    if (playWhenReady) {
                        playWhenReady = false;
                        togglePlayback();
                    }
                });
            }
            if (error != null || result == null || result.isEmpty()) {
                showSummary("직선으로 표시", "실제 길을 불러오지 못해 장소 사이를 직선으로 이었습니다.\n"
                        + "인터넷 연결을 확인해 주세요. 30초 뒤 다시 열면 다시 시도합니다.");
                return;
            }
            RouteService.DayRoute day = result.get();
            List<RouteLine> lines = new ArrayList<>();
            StringBuilder detail = new StringBuilder();
            for (int i = 0; i < day.legs().size(); i++) {
                RouteService.Leg leg = day.legs().get(i);
                lines.add(new RouteLine(leg.path(), leg.mode() == RouteService.Mode.WALK, leg.mode().label(),
                        leg.detail()));
                detail.append(i + 1).append(" → ").append(i + 2).append("   ")
                        .append(leg.mode().label()).append(' ').append(leg.detail()).append('\n');
            }
            if (player.isPlaying()) {
                player.stop();   // 직선으로 재생하던 중 실제 길이 도착 — 다시 누르면 길을 따라 재생한다
            }
            dayRoute = day;
            lastRoadLines = List.copyOf(lines);
            map.setRoadRoute(lines);
            map.setAttributionExtra(RouteService.ATTRIBUTION);
            showSummary(day.summary(), detail
                    + "\n걸어서 20분 이하면 도보, 그보다 멀면 차량 기준입니다."
                    + "\n(대중교통 · 교통 체증은 반영하지 않습니다)"
                    + "\n" + RouteService.ATTRIBUTION + " (OpenStreetMap 데이터)");
        }));
    }

    private void showSummary(String text, String tooltip) {
        boolean show = text != null;
        routeSummary.setText(show ? text : "");
        routeSummary.setVisible(show);
        routeSummary.setManaged(show);
        routeSummaryTip.setText(tooltip == null ? "" : tooltip);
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

        routeSummary.getStyleClass().add("map-toggle-summary");
        routeSummary.setTooltip(routeSummaryTip);
        routeSummary.setVisible(false);
        routeSummary.setManaged(false);

        Label knob = new Label();
        knob.getStyleClass().addAll("map-toggle-knob", "map-toggle-knob-on");

        StackPane track = new StackPane(knob);
        track.getStyleClass().addAll("map-toggle-track", "map-toggle-track-on");
        track.setMinSize(38, 22);
        track.setPrefSize(38, 22);
        StackPane.setAlignment(knob, Pos.CENTER_RIGHT);

        HBox toggle = new HBox(9, dash, text, routeSummary, track);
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
