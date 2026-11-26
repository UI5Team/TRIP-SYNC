package com.tripsync.ui.map;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import com.tripsync.model.GeoPoint;
import com.tripsync.ui.Theme;

import javafx.animation.PauseTransition;
import javafx.beans.InvalidationListener;
import javafx.beans.WeakInvalidationListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.control.Tooltip;
import javafx.scene.paint.Color;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;
import javafx.util.Duration;

/**
 * 실제 지도. 타일 이미지를 JavaFX Canvas 에 직접 그린다 (WebView · 지도 API 키 없음).
 *
 * 좌표계는 웹 지도 표준인 Web Mercator(EPSG:3857) 이고, 확대 단계 z 에서 세계 전체가
 * 256·2^z 픽셀 정사각형이 된다. 드래그로 이동, 휠 · 더블클릭으로 확대, 핀 클릭으로 선택한다.
 */
public class TileMapView extends StackPane {

    public static final int MIN_ZOOM = 3;
    /** 지도 데이터가 틀렸을 때 고치는 방법 안내 (OpenStreetMap). */
    public static final String FIX_THE_MAP = "https://www.openstreetmap.org/fixthemap";
    public static final int MAX_ZOOM = 18;
    private static final int FIT_MAX_ZOOM = 16;
    private static final int TILE = 256;
    private static final double MAX_LAT = 85.05112878;
    private static final double FIT_PADDING = 70;

    private record Palette(Color land, Color placeholder, Color route, Color labelBg, Color labelInk,
                           Color labelSub, Color shadow, Color ring, Color darkOverlay, Color routeCasing,
                           Color trail) {
    }

    private static final Palette LIGHT = new Palette(
            Color.web("#EDF2F7"), Color.web("#E3E9F1"), Color.web("#2F6FED"), Color.web("#FFFFFF"),
            Color.web("#1B2538"), Color.web("#7C8894"), Color.rgb(20, 40, 80, 0.20), Color.WHITE, null,
            Color.rgb(255, 255, 255, 0.92), Color.web("#F07A1C"));

    private static final Palette DARK = new Palette(
            Color.web("#121923"), Color.web("#18212D"), Color.web("#7EA6F6"), Color.web("#232D3B"),
            Color.web("#E7ECF3"), Color.web("#8F9BAD"), Color.rgb(0, 0, 0, 0.45), Color.web("#E7ECF3"),
            Color.rgb(10, 14, 22, 0.40), Color.rgb(14, 19, 27, 0.92), Color.web("#F5A54A"));

    private final Canvas canvas = new Canvas();
    private final Pane canvasHolder = new Pane(canvas);
    private final Label attribution = new Label();
    private final Label notice = new Label();
    private final Label emptyLabel = new Label();

    private int zoom = 11;
    private double centerLat = 37.5665;    // 처음에는 서울
    private double centerLng = 126.9780;

    private List<MapMarker> markers = List.of();
    private List<GeoPoint> route = List.of();
    private List<RouteLine> roadRoute = List.of();
    private boolean routeVisible = true;
    /** 동선 재생 중의 위치 (없으면 null). */
    private Playback playback;
    /** 핀 · 선 굵기 배율 (공유용 카드 이미지에서 크게 그린다). */
    private double decorScale = 1;
    private boolean labelsVisible = true;
    /** 앱이 다크 모드여도 밝은 지도로 그린다 (공유용 카드). */
    private boolean alwaysLight;
    private boolean lastDrawMissingTiles;

    /**
     * 동선 재생 중의 위치.
     *
     * @param leg      지금 지나는 구간 번호 (0 부터)
     * @param fraction 그 구간에서 지나온 비율 (0~1)
     * @param dot      움직이는 점의 위치
     * @param ahead    조금 앞의 위치 (화살표 방향). 없으면 null
     */
    public record Playback(int leg, double fraction, GeoPoint dot, GeoPoint ahead) {
    }
    private Long selectedId;
    private boolean fitPending;

    private Consumer<MapMarker> onMarkerClicked = marker -> { };
    private Consumer<GeoPoint> onMapClicked;

    private double pressX;
    private double pressY;
    private double pressOriginX;
    private double pressOriginY;
    private boolean dragged;
    /**
     * 지도를 눌러 위치를 고르는 곳(장소 찾기 창)에서는 한 번 누름을 잠깐 미뤘다가 처리한다.
     * 그래야 확대하려고 더블클릭했을 때 그 자리가 위치로 골라지지 않는다.
     */
    private final PauseTransition pendingClick = new PauseTransition(Duration.millis(260));
    private double pendingX;
    private double pendingY;

    /** 타일이 도착하면 다시 그린다. */
    private final Runnable repaint = this::draw;
    /** 테마가 바뀌면 다시 그린다. 화면마다 새 지도가 생기므로 약한 참조로 등록한다. */
    private final InvalidationListener themeListener = obs -> draw();

    public TileMapView() {
        getStyleClass().add("tile-map");
        canvasHolder.setMinSize(0, 0);
        canvas.widthProperty().bind(canvasHolder.widthProperty());
        canvas.heightProperty().bind(canvasHolder.heightProperty());
        canvas.widthProperty().addListener((obs, old, now) -> onResize());
        canvas.heightProperty().addListener((obs, old, now) -> onResize());

        attribution.setText(TileCache.get().attribution());
        attribution.getStyleClass().add("map-attribution");
        // 지도 데이터 출처. 누르면 OpenStreetMap 의 '지도 고치기' 안내가 열린다 (OSM · 경로 서버 이용 정책).
        attribution.setCursor(Cursor.HAND);
        attribution.setTooltip(new Tooltip("지도나 길 정보가 틀렸다면 OpenStreetMap 에서 고칠 수 있습니다.\n"
                + "누르면 브라우저로 " + FIX_THE_MAP + " 를 엽니다."));
        attribution.setOnMouseClicked(e -> openInBrowser(FIX_THE_MAP));
        StackPane.setAlignment(attribution, Pos.BOTTOM_LEFT);
        StackPane.setMargin(attribution, new Insets(0, 0, 6, 8));

        notice.getStyleClass().add("map-notice");
        notice.setWrapText(true);
        notice.setMaxWidth(420);
        notice.setMouseTransparent(true);
        notice.setVisible(false);
        StackPane.setAlignment(notice, Pos.TOP_CENTER);
        StackPane.setMargin(notice, new Insets(12));

        emptyLabel.getStyleClass().add("map-empty");
        emptyLabel.setWrapText(true);
        emptyLabel.setMaxWidth(360);
        emptyLabel.setMouseTransparent(true);
        emptyLabel.setVisible(false);

        getChildren().addAll(canvasHolder, emptyLabel, attribution, notice);
        installMouse();
        Theme.darkProperty().addListener(new WeakInvalidationListener(themeListener));
    }

    // ---- 바깥에서 쓰는 기능 ----------------------------------------------------------

    public void setMarkers(List<MapMarker> newMarkers) {
        markers = newMarkers == null ? List.of() : List.copyOf(newMarkers);
        draw();
    }

    public List<MapMarker> markers() {
        return markers;
    }

    /** 순서대로 이어 그릴 경로 (일정 동선). 실제 길(setRoadRoute)이 없을 때 장소 사이를 점선 직선으로 잇는다. */
    public void setRoute(List<GeoPoint> points) {
        route = points == null ? List.of() : List.copyOf(points);
        draw();
    }

    /** 실제 길을 따라가는 이동 구간들. 비어 있으면 setRoute 의 직선으로 그린다. */
    public void setRoadRoute(List<RouteLine> lines) {
        roadRoute = lines == null ? List.of() : List.copyOf(lines);
        draw();
    }

    public List<RouteLine> roadRoute() {
        return roadRoute;
    }

    /** 구간마다의 점 목록: 실제 길이 있으면 그것, 없으면 장소 사이 직선. */
    public List<List<GeoPoint>> legPaths() {
        List<List<GeoPoint>> legs = new ArrayList<>();
        if (!roadRoute.isEmpty()) {
            roadRoute.forEach(line -> legs.add(line.path()));
        } else {
            for (int i = 0; i + 1 < route.size(); i++) {
                legs.add(List.of(route.get(i), route.get(i + 1)));
            }
        }
        return legs;
    }

    /** 동선 재생 위치를 그린다. null 이면 지운다. */
    public void setPlayback(Playback state) {
        playback = state;
        draw();
    }

    /** 동선 재생의 한 장면: 위치 · 화면 가운데 · 확대 단계를 한 번에 바꾸고 한 번만 그린다. */
    public void showPlayback(Playback state, GeoPoint center, int newZoom) {
        playback = state;
        zoom = clampZoom(newZoom);
        centerLat = clamp(center.lat(), -MAX_LAT, MAX_LAT);
        centerLng = center.lng();
        fitPending = false;
        draw();
    }

    /** 핀 · 선을 배율만큼 크게 그린다 (공유용 카드). */
    public void setDecorationScale(double scale) {
        decorScale = Math.max(0.5, scale);
        draw();
    }

    /** 앱 테마와 상관없이 밝은 지도로 그릴지. */
    public void setAlwaysLight(boolean light) {
        alwaysLight = light;
        draw();
    }

    /** 핀 옆 이름표와 구간 이름표를 보일지. */
    public void setLabelsVisible(boolean visible) {
        labelsVisible = visible;
        draw();
    }

    /** 마지막으로 그릴 때 아직 받지 못한 지도 타일이 있었는지. */
    public boolean hasMissingTiles() {
        return lastDrawMissingTiles;
    }

    /** 점들이 모두 들어오는 가장 큰 확대 단계 (지금 지도 크기 기준, 가장자리 여백 padding px). */
    public int zoomToFit(List<GeoPoint> points, double padding) {
        double w = canvas.getWidth();
        double h = canvas.getHeight();
        if (points.isEmpty() || w <= 0 || h <= 0) {
            return zoom;
        }
        double minLat = 90;
        double maxLat = -90;
        double minLng = 180;
        double maxLng = -180;
        for (GeoPoint p : points) {
            minLat = Math.min(minLat, p.lat());
            maxLat = Math.max(maxLat, p.lat());
            minLng = Math.min(minLng, p.lng());
            maxLng = Math.max(maxLng, p.lng());
        }
        for (int z = FIT_MAX_ZOOM; z >= MIN_ZOOM; z--) {
            double spanX = lngToX(maxLng, z) - lngToX(minLng, z);
            double spanY = latToY(minLat, z) - latToY(maxLat, z);
            if (spanX <= w - 2 * padding && spanY <= h - 2 * padding) {
                return z;
            }
        }
        return MIN_ZOOM;
    }

    /** 지도 출처 뒤에 덧붙일 글자 (예: 경로 서버 출처). null 이면 지도 출처만. */
    public void setAttributionExtra(String extra) {
        attribution.setText(TileCache.get().attribution() + (extra == null ? "" : "  ·  " + extra));
    }

    public void setRouteVisible(boolean visible) {
        routeVisible = visible;
        draw();
    }

    public void setSelected(Long markerId) {
        selectedId = markerId;
        draw();
    }

    /** 표시할 것이 없을 때 지도 가운데에 띄울 안내. null 이면 숨긴다. */
    public void setEmptyMessage(String message) {
        emptyLabel.setText(message == null ? "" : message);
        emptyLabel.setVisible(message != null);
    }

    public void setOnMarkerClicked(Consumer<MapMarker> listener) {
        onMarkerClicked = listener == null ? marker -> { } : listener;
    }

    /** 핀이 아닌 곳을 눌렀을 때 그 위치를 받는다 (장소 직접 고르기). null 이면 사용하지 않는다. */
    public void setOnMapClicked(Consumer<GeoPoint> listener) {
        onMapClicked = listener;
    }

    public int zoom() {
        return zoom;
    }

    public GeoPoint center() {
        return new GeoPoint(centerLat, centerLng);
    }

    public void centerOn(GeoPoint point, int newZoom) {
        zoom = clampZoom(newZoom);
        centerLat = clamp(point.lat(), -MAX_LAT, MAX_LAT);
        centerLng = point.lng();
        fitPending = false;
        draw();
    }

    public void zoomBy(int delta) {
        zoomAround(canvas.getWidth() / 2, canvas.getHeight() / 2, delta);
    }

    /** 모든 표시가 들어오도록 확대 단계와 가운데를 맞춘다. 아직 크기가 정해지지 않았으면 정해진 뒤에 한다. */
    public void fitToMarkers() {
        List<GeoPoint> points = new ArrayList<>();
        markers.forEach(marker -> points.add(marker.point()));
        if (points.isEmpty()) {
            return;
        }
        double w = canvas.getWidth();
        double h = canvas.getHeight();
        if (w <= 0 || h <= 0) {
            fitPending = true;
            return;
        }
        fitPending = false;
        if (points.size() == 1) {
            centerOn(points.get(0), 15);
            return;
        }
        double minLat = 90;
        double maxLat = -90;
        double minLng = 180;
        double maxLng = -180;
        for (GeoPoint p : points) {
            minLat = Math.min(minLat, p.lat());
            maxLat = Math.max(maxLat, p.lat());
            minLng = Math.min(minLng, p.lng());
            maxLng = Math.max(maxLng, p.lng());
        }
        int best = MIN_ZOOM;
        for (int z = FIT_MAX_ZOOM; z >= MIN_ZOOM; z--) {
            double spanX = lngToX(maxLng, z) - lngToX(minLng, z);
            double spanY = latToY(minLat, z) - latToY(maxLat, z);
            if (spanX <= w - 2 * FIT_PADDING && spanY <= h - 2 * FIT_PADDING) {
                best = z;
                break;
            }
        }
        zoom = best;
        double cx = (lngToX(minLng, best) + lngToX(maxLng, best)) / 2;
        double cy = (latToY(minLat, best) + latToY(maxLat, best)) / 2;
        centerLng = xToLng(cx, best);
        centerLat = yToLat(cy, best);
        draw();
    }

    // ---- 좌표 변환 (Web Mercator) ----------------------------------------------------

    static double worldSize(int z) {
        return (double) TILE * (1L << z);
    }

    static double lngToX(double lng, int z) {
        return (lng + 180.0) / 360.0 * worldSize(z);
    }

    static double latToY(double lat, int z) {
        double sin = Math.sin(Math.toRadians(clamp(lat, -MAX_LAT, MAX_LAT)));
        return (0.5 - Math.log((1 + sin) / (1 - sin)) / (4 * Math.PI)) * worldSize(z);
    }

    static double xToLng(double x, int z) {
        return x / worldSize(z) * 360.0 - 180.0;
    }

    static double yToLat(double y, int z) {
        double n = Math.PI - 2 * Math.PI * y / worldSize(z);
        return Math.toDegrees(Math.atan(Math.sinh(n)));
    }

    private double originX() {
        return lngToX(centerLng, zoom) - canvas.getWidth() / 2;
    }

    private double originY() {
        return latToY(centerLat, zoom) - canvas.getHeight() / 2;
    }

    private void setOrigin(double ox, double oy) {
        double size = worldSize(zoom);
        double cx = clamp(ox + canvas.getWidth() / 2, 0, size);
        double cy = clamp(oy + canvas.getHeight() / 2, 0, size);
        centerLng = xToLng(cx, zoom);
        centerLat = clamp(yToLat(cy, zoom), -MAX_LAT, MAX_LAT);
    }

    private void zoomAround(double sx, double sy, int delta) {
        int next = clampZoom(zoom + delta);
        if (next == zoom) {
            return;
        }
        double factor = Math.pow(2, next - zoom);
        double anchorX = (originX() + sx) * factor;
        double anchorY = (originY() + sy) * factor;
        zoom = next;
        setOrigin(anchorX - sx, anchorY - sy);
        draw();
    }

    // ---- 마우스 -----------------------------------------------------------------------

    private void installMouse() {
        canvas.setOnMousePressed(e -> {
            pressX = e.getX();
            pressY = e.getY();
            pressOriginX = originX();
            pressOriginY = originY();
            dragged = false;
        });
        canvas.setOnMouseDragged(e -> {
            double dx = e.getX() - pressX;
            double dy = e.getY() - pressY;
            if (!dragged && Math.abs(dx) + Math.abs(dy) < 4) {
                return;
            }
            dragged = true;
            canvas.setCursor(Cursor.CLOSED_HAND);
            setOrigin(pressOriginX - dx, pressOriginY - dy);
            draw();
        });
        canvas.setOnMouseReleased(e -> {
            canvas.setCursor(Cursor.DEFAULT);
            if (dragged) {
                return;
            }
            if (e.getClickCount() == 2) {
                pendingClick.stop();
                zoomAround(e.getX(), e.getY(), 1);
            } else if (onMapClicked != null) {
                pendingX = e.getX();
                pendingY = e.getY();
                pendingClick.playFromStart();
            } else {
                handleClick(e.getX(), e.getY());
            }
        });
        pendingClick.setOnFinished(e -> handleClick(pendingX, pendingY));
        canvas.setOnScroll(e -> {
            if (e.getDeltaY() != 0) {
                zoomAround(e.getX(), e.getY(), e.getDeltaY() > 0 ? 1 : -1);
            }
            e.consume();
        });
    }

    private void handleClick(double sx, double sy) {
        MapMarker hit = null;
        double best = Double.MAX_VALUE;
        double ox = originX();
        double oy = originY();
        for (MapMarker marker : markers) {
            double mx = lngToX(marker.point().lng(), zoom) - ox;
            double my = latToY(marker.point().lat(), zoom) - oy;
            double radius = marker.kind() == MapMarker.Kind.WISH ? 10 : 17;
            double distance = Math.hypot(mx - sx, my - sy);
            // 일정 핀을 후보 원보다 먼저 집는다.
            double score = distance + (marker.kind() == MapMarker.Kind.WISH ? 6 : 0);
            if (distance <= radius && score < best) {
                best = score;
                hit = marker;
            }
        }
        if (hit != null) {
            onMarkerClicked.accept(hit);
        } else if (onMapClicked != null) {
            onMapClicked.accept(new GeoPoint(clamp(yToLat(oy + sy, zoom), -MAX_LAT, MAX_LAT),
                    clamp(xToLng(ox + sx, zoom), -180, 180)));
        }
    }

    // ---- 그리기 ------------------------------------------------------------------------

    private void onResize() {
        if (fitPending) {
            fitToMarkers();
        } else {
            draw();
        }
    }

    private void draw() {
        double w = canvas.getWidth();
        double h = canvas.getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        Palette c = Theme.isDark() && !alwaysLight ? DARK : LIGHT;
        GraphicsContext g = canvas.getGraphicsContext2D();
        g.setFill(c.land());
        g.fillRect(0, 0, w, h);

        double ox = originX();
        double oy = originY();
        boolean tilesMissing = drawTiles(g, c, ox, oy, w, h);
        lastDrawMissingTiles = tilesMissing;
        if (c.darkOverlay() != null) {
            g.setFill(c.darkOverlay());
            g.fillRect(0, 0, w, h);
        }

        if (routeVisible && !roadRoute.isEmpty()) {
            drawRoadRoute(g, c, ox, oy);
        } else if (routeVisible && route.size() > 1) {
            drawRoute(g, c, ox, oy);
        }
        if (playback != null) {
            drawTrail(g, c, ox, oy);
        }
        for (MapMarker marker : markers) {
            if (marker.kind() == MapMarker.Kind.WISH) {
                drawWish(g, c, marker, ox, oy);
            }
        }
        // 핀: 순서대로 그리고 선택된 핀은 맨 위에.
        List<MapMarker> pins = new ArrayList<>();
        for (MapMarker marker : markers) {
            if (marker.kind() != MapMarker.Kind.WISH && !isSelected(marker)) {
                pins.add(marker);
            }
        }
        for (MapMarker marker : markers) {
            if (marker.kind() != MapMarker.Kind.WISH && isSelected(marker)) {
                pins.add(marker);
            }
        }
        for (MapMarker marker : pins) {
            drawPin(g, c, marker, ox, oy);
        }
        // 이름표: 위에 보이는 핀부터 자리를 차지한다. 그래야 겹친 핀들 옆에 가려진 핀의 이름이
        // 붙는 일이 없다. 다른 이름표와 겹치면 그 이름표는 생략한다.
        List<Rectangle2D> labels = new ArrayList<>();
        for (int i = pins.size() - 1; i >= 0; i--) {
            MapMarker marker = pins.get(i);
            double x = lngToX(marker.point().lng(), zoom) - ox;
            double y = latToY(marker.point().lat(), zoom) - oy;
            if (labelsVisible) {
                drawLabel(g, c, marker, x, y, w, labels, isSelected(marker));
            }
        }
        if (playback != null) {
            drawPlaybackDot(g, c, ox, oy);
        }
        // 구간 이름표 (도보 12분 · 0.9km): 장소 이름표와 겹치면 생략한다.
        if (routeVisible && labelsVisible && playback == null) {
            for (RouteLine line : roadRoute) {
                drawLegLabel(g, c, line, ox, oy, w, h, labels);
            }
        }

        // 지금 보이는 곳에 빈 타일이 있을 때만 알린다. 잠깐 끊겼다가 돌아와도 화면이 다 채워져
        // 있으면 안내를 남겨 두지 않는다.
        boolean offline = tilesMissing && TileCache.get().isUnavailable();
        notice.setText("지도 이미지를 불러오지 못했습니다. 인터넷 연결을 확인해 주세요. 핀과 동선은 그대로 표시됩니다.");
        notice.setVisible(offline);
    }

    /** @return 지금 보이는 칸 중 아직 제 이미지가 없는 곳(빈칸 · 흐린 임시 그림)이 있으면 true */
    private boolean drawTiles(GraphicsContext g, Palette c, double ox, double oy, double w, double h) {
        boolean missing = false;
        int count = 1 << zoom;
        int tx0 = (int) Math.floor(ox / TILE);
        int tx1 = (int) Math.floor((ox + w) / TILE);
        int ty0 = Math.max(0, (int) Math.floor(oy / TILE));
        int ty1 = Math.min(count - 1, (int) Math.floor((oy + h) / TILE));
        TileCache cache = TileCache.get();

        for (int ty = ty0; ty <= ty1; ty++) {
            for (int tx = tx0; tx <= tx1; tx++) {
                if (tx < 0 || tx >= count) {
                    continue;
                }
                double sx = tx * (double) TILE - ox;
                double sy = ty * (double) TILE - oy;
                Image image = cache.tile(zoom, tx, ty, repaint);
                if (image != null) {
                    g.drawImage(image, sx, sy, TILE, TILE);
                } else {
                    missing = true;   // 윗단계 타일로 흐리게 채웠더라도 제 이미지는 아직 없다
                    if (!drawFromParent(g, cache, tx, ty, sx, sy)) {
                        g.setFill(c.placeholder());
                        g.fillRect(sx + 1, sy + 1, TILE - 2, TILE - 2);
                    }
                }
            }
        }
        return missing;
    }

    /** 아직 없는 타일 자리를 이미 받아 둔 윗단계 타일의 일부를 확대해 잠깐 채운다. */
    private boolean drawFromParent(GraphicsContext g, TileCache cache, int tx, int ty, double sx, double sy) {
        for (int dz = 1; dz <= 4 && zoom - dz >= 0; dz++) {
            Image parent = cache.peek(zoom - dz, tx >> dz, ty >> dz);
            if (parent == null) {
                continue;
            }
            int parts = 1 << dz;
            double size = (double) TILE / parts;
            double srcX = (tx % parts) * size;
            double srcY = (ty % parts) * size;
            g.drawImage(parent, srcX, srcY, size, size, sx, sy, TILE, TILE);
            return true;
        }
        return false;
    }

    private void drawRoute(GraphicsContext g, Palette c, double ox, double oy) {
        g.setStroke(c.route());
        g.setLineWidth(3.2);
        g.setLineDashes(9, 7);
        g.beginPath();
        for (int i = 0; i < route.size(); i++) {
            GeoPoint p = route.get(i);
            double x = lngToX(p.lng(), zoom) - ox;
            double y = latToY(p.lat(), zoom) - oy;
            if (i == 0) {
                g.moveTo(x, y);
            } else {
                g.lineTo(x, y);
            }
        }
        g.stroke();
        g.setLineDashes((double[]) null);
    }

    /** 실제 길: 지도 위에서 잘 보이게 바탕 테두리를 먼저 그리고, 걷는 구간은 점선 · 차 구간은 실선. */
    private void drawRoadRoute(GraphicsContext g, Palette c, double ox, double oy) {
        g.setLineCap(StrokeLineCap.ROUND);
        g.setLineJoin(StrokeLineJoin.ROUND);
        g.setStroke(c.routeCasing());
        g.setLineWidth(7.5 * decorScale);
        for (RouteLine line : roadRoute) {
            strokePath(g, line.path(), ox, oy);
        }
        g.setStroke(c.route());
        g.setLineWidth(4 * decorScale);
        for (RouteLine line : roadRoute) {
            if (line.walking()) {
                g.setLineDashes(0.1, 8 * decorScale);   // 둥근 끝 + 아주 짧은 선 = 점
            } else {
                g.setLineDashes((double[]) null);
            }
            strokePath(g, line.path(), ox, oy);
        }
        g.setLineDashes((double[]) null);
        g.setLineCap(StrokeLineCap.SQUARE);
        g.setLineJoin(StrokeLineJoin.MITER);
    }

    /** 동선 재생: 지나온 길을 주황색으로 덧칠한다. */
    private void drawTrail(GraphicsContext g, Palette c, double ox, double oy) {
        List<List<GeoPoint>> legs = legPaths();
        if (legs.isEmpty()) {
            return;
        }
        g.setLineCap(StrokeLineCap.ROUND);
        g.setLineJoin(StrokeLineJoin.ROUND);
        g.setStroke(c.trail());
        g.setLineWidth(5.5 * decorScale);
        for (int i = 0; i < legs.size() && i <= playback.leg(); i++) {
            List<GeoPoint> path = i < playback.leg() ? legs.get(i) : new PathWalker(legs.get(i)).prefix(playback.fraction());
            if (path.size() > 1) {
                strokePath(g, path, ox, oy);
            }
        }
        g.setLineCap(StrokeLineCap.SQUARE);
        g.setLineJoin(StrokeLineJoin.MITER);
    }

    /** 동선 재생: 움직이는 점 (흰 원 + 진행 방향 화살표). */
    private void drawPlaybackDot(GraphicsContext g, Palette c, double ox, double oy) {
        GeoPoint dot = playback.dot();
        double x = lngToX(dot.lng(), zoom) - ox;
        double y = latToY(dot.lat(), zoom) - oy;
        double angle = -Math.PI / 2;   // 기본: 위쪽
        if (playback.ahead() != null) {
            double ax = lngToX(playback.ahead().lng(), zoom) - ox;
            double ay = latToY(playback.ahead().lat(), zoom) - oy;
            if (Math.hypot(ax - x, ay - y) > 0.5) {
                angle = Math.atan2(ay - y, ax - x);
            }
        }
        double r = 13 * decorScale;
        g.setFill(c.trail().deriveColor(0, 1, 1, 0.28));
        g.fillOval(x - r - 8, y - r - 8, (r + 8) * 2, (r + 8) * 2);
        g.setFill(c.shadow());
        g.fillOval(x - r + 1, y - r + 3, r * 2, r * 2);
        g.setFill(Color.WHITE);
        g.fillOval(x - r, y - r, r * 2, r * 2);
        g.setStroke(c.trail());
        g.setLineWidth(3.5);
        g.strokeOval(x - r, y - r, r * 2, r * 2);

        double tip = r * 0.62;
        double back = r * 0.42;
        double wing = r * 0.48;
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        g.setFill(c.trail());
        g.fillPolygon(
                new double[] {x + cos * tip, x - cos * back - sin * wing, x - cos * back * 0.35, x - cos * back + sin * wing},
                new double[] {y + sin * tip, y - sin * back + cos * wing, y - sin * back * 0.35, y - sin * back - cos * wing},
                4);
    }

    private void strokePath(GraphicsContext g, List<GeoPoint> path, double ox, double oy) {
        g.beginPath();
        double lastX = Double.NaN;
        double lastY = Double.NaN;
        for (int i = 0; i < path.size(); i++) {
            GeoPoint p = path.get(i);
            double x = lngToX(p.lng(), zoom) - ox;
            double y = latToY(p.lat(), zoom) - oy;
            if (i == 0) {
                g.moveTo(x, y);
            } else if (i == path.size() - 1 || Math.abs(x - lastX) + Math.abs(y - lastY) >= 1.5) {
                g.lineTo(x, y);   // 화면에서 1.5px 도 안 움직이는 점은 건너뛴다
            } else {
                continue;
            }
            lastX = x;
            lastY = y;
        }
        g.stroke();
    }

    /** 구간의 화면상 가운데(길이의 절반 지점)에 "도보 12분 · 0.9km" 이름표. */
    private void drawLegLabel(GraphicsContext g, Palette c, RouteLine line, double ox, double oy, double w, double h,
                              List<Rectangle2D> labels) {
        List<GeoPoint> path = line.path();
        if (path.size() < 2) {
            return;
        }
        double[] xs = new double[path.size()];
        double[] ys = new double[path.size()];
        double length = 0;
        for (int i = 0; i < path.size(); i++) {
            xs[i] = lngToX(path.get(i).lng(), zoom) - ox;
            ys[i] = latToY(path.get(i).lat(), zoom) - oy;
            if (i > 0) {
                length += Math.hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1]);
            }
        }
        if (length < 60) {
            return;   // 화면에서 너무 짧은 구간은 이름표를 달 자리가 없다
        }
        double half = length / 2;
        double midX = xs[0];
        double midY = ys[0];
        for (int i = 1; i < path.size(); i++) {
            double piece = Math.hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1]);
            if (piece >= half && piece > 0) {
                double t = half / piece;
                midX = xs[i - 1] + (xs[i] - xs[i - 1]) * t;
                midY = ys[i - 1] + (ys[i] - ys[i - 1]) * t;
                break;
            }
            half -= piece;
        }
        if (midX < 0 || midY < 0 || midX > w || midY > h) {
            return;
        }

        Font modeFont = Font.font("Malgun Gothic", FontWeight.BOLD, 11);
        Font detailFont = Font.font("Malgun Gothic", 11);
        double modeW = textWidth(line.mode(), modeFont);
        double detailW = textWidth(line.detail(), detailFont);
        double boxW = modeW + 5 + detailW + 16;
        double boxH = 22;
        double boxX = midX - boxW / 2;
        double boxY = midY - boxH / 2;
        Rectangle2D area = new Rectangle2D(boxX - 2, boxY - 2, boxW + 4, boxH + 4);
        if (labels.stream().anyMatch(area::intersects)) {
            return;
        }
        labels.add(area);

        g.setFill(c.shadow());
        g.fillRoundRect(boxX + 1, boxY + 2, boxW, boxH, boxH, boxH);
        g.setFill(c.labelBg());
        g.fillRoundRect(boxX, boxY, boxW, boxH, boxH, boxH);
        g.setStroke(c.route());
        g.setLineWidth(1.2);
        g.strokeRoundRect(boxX, boxY, boxW, boxH, boxH, boxH);

        g.setTextAlign(TextAlignment.LEFT);
        g.setTextBaseline(VPos.CENTER);
        g.setFont(modeFont);
        g.setFill(c.route());
        g.fillText(line.mode(), boxX + 8, boxY + boxH / 2);
        g.setFont(detailFont);
        g.setFill(c.labelInk());
        g.fillText(line.detail(), boxX + 8 + modeW + 5, boxY + boxH / 2);
    }

    private static void openInBrowser(String url) {
        Thread opener = new Thread(() -> {
            try {
                if (java.awt.Desktop.isDesktopSupported()
                        && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE)) {
                    java.awt.Desktop.getDesktop().browse(java.net.URI.create(url));
                }
            } catch (java.io.IOException | RuntimeException e) {
                // 브라우저를 열 수 없으면 그대로 둔다 (툴팁에 주소가 있다)
            }
        }, "tripsync-open-browser");
        opener.setDaemon(true);
        opener.start();
    }

    private void drawWish(GraphicsContext g, Palette c, MapMarker marker, double ox, double oy) {
        double x = lngToX(marker.point().lng(), zoom) - ox;
        double y = latToY(marker.point().lat(), zoom) - oy;
        double r = 6.5 * decorScale;
        g.setFill(c.shadow());
        g.fillOval(x - r, y - r + 2, r * 2, r * 2);
        g.setFill(c.labelBg());
        g.fillOval(x - r, y - r, r * 2, r * 2);
        g.setStroke(marker.color());
        g.setLineWidth(3);
        g.strokeOval(x - r, y - r, r * 2, r * 2);
    }

    private void drawPin(GraphicsContext g, Palette c, MapMarker marker, double ox, double oy) {
        double x = lngToX(marker.point().lng(), zoom) - ox;
        double y = latToY(marker.point().lat(), zoom) - oy;
        boolean selected = isSelected(marker);
        double r = (selected ? 17 : 14) * decorScale;

        if (selected) {
            g.setFill(marker.color().deriveColor(0, 1, 1, 0.25));
            g.fillOval(x - r - 7, y - r - 7, (r + 7) * 2, (r + 7) * 2);
        }
        g.setFill(c.shadow());
        g.fillOval(x - r + 1, y - r + 3, r * 2, r * 2);
        g.setFill(marker.color());
        g.fillOval(x - r, y - r, r * 2, r * 2);
        g.setStroke(c.ring());
        g.setLineWidth(2.5);
        g.strokeOval(x - r, y - r, r * 2, r * 2);

        g.setFill(Color.WHITE);
        g.setTextAlign(TextAlignment.CENTER);
        g.setTextBaseline(VPos.CENTER);
        if (marker.number() > 0) {
            g.setFont(Font.font("Malgun Gothic", FontWeight.BOLD, 13 * decorScale));
            g.fillText(String.valueOf(marker.number()), x, y + 0.5);
        } else {
            g.fillOval(x - 4, y - 4, 8, 8);
        }
    }

    private void drawLabel(GraphicsContext g, Palette c, MapMarker marker, double x, double y, double w,
                           List<Rectangle2D> labels, boolean selected) {
        String title = marker.title() == null ? "" : marker.title();
        String sub = marker.subtitle() == null ? "" : marker.subtitle();
        Font titleFont = Font.font("Malgun Gothic", FontWeight.BOLD, 12);
        Font subFont = Font.font("Malgun Gothic", 11);
        double boxW = Math.max(textWidth(title, titleFont), textWidth(sub, subFont)) + 22;
        double boxH = sub.isEmpty() ? 26 : 42;

        double boxX = x + 21;
        if (boxX + boxW > w - 8) {
            boxX = x - 21 - boxW;
        }
        double boxY = y - boxH / 2;
        Rectangle2D area = new Rectangle2D(boxX - 2, boxY - 2, boxW + 4, boxH + 4);
        // 다른 이름표와 겹치면 핀만 두고 이름표는 생략한다 (선택된 핀은 가장 먼저 자리를 잡는다).
        if (labels.stream().anyMatch(area::intersects)) {
            return;
        }
        labels.add(area);

        g.setFill(c.shadow());
        g.fillRoundRect(boxX + 1, boxY + 2, boxW, boxH, 10, 10);
        g.setFill(c.labelBg());
        g.fillRoundRect(boxX, boxY, boxW, boxH, 10, 10);
        if (selected) {
            g.setStroke(marker.color());
            g.setLineWidth(1.5);
            g.strokeRoundRect(boxX, boxY, boxW, boxH, 10, 10);
        }

        g.setTextAlign(TextAlignment.LEFT);
        g.setTextBaseline(VPos.CENTER);
        g.setFill(c.labelInk());
        g.setFont(titleFont);
        g.fillText(title, boxX + 11, boxY + (sub.isEmpty() ? boxH / 2 : 14));
        if (!sub.isEmpty()) {
            g.setFill(c.labelSub());
            g.setFont(subFont);
            g.fillText(sub, boxX + 11, boxY + 30);
        }
    }

    private boolean isSelected(MapMarker marker) {
        return selectedId != null && marker.id() == selectedId && marker.kind() != MapMarker.Kind.WISH;
    }

    private static double textWidth(String text, Font font) {
        Text helper = new Text(text);
        helper.setFont(font);
        return helper.getLayoutBounds().getWidth();
    }

    private static int clampZoom(int z) {
        return Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, z));
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
