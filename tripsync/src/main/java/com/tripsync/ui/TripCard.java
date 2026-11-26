package com.tripsync.ui;

import java.util.List;
import java.util.function.Consumer;

import com.tripsync.model.Category;
import com.tripsync.ui.map.TileMapView;

import javafx.animation.PauseTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;

/**
 * SNS · 카톡 공유용 여행 카드 (1080×1920, 인스타 스토리 크기).
 *
 * <p>여행 제목 · 기간 · 모임, 그날의 지도(번호 핀과 실제 길), 일정 목록과 구간 이동 시간, 날씨, 하루 이동 합계를
 * 한 장에 담는다. 화면에 띄우지 않은 Scene 에 카드를 그린 뒤, 지도 타일이 다 들어오면(최대 9초) 사진으로 찍는다.
 */
public final class TripCard {

    public static final int WIDTH = 1080;
    public static final int HEIGHT = 1920;
    private static final int MAX_ROWS = 6;
    private static final double TILE_WAIT_SECONDS = 9;

    private static final String BOLD = "-fx-font-family: 'Pretendard SemiBold', 'Malgun Gothic';";
    private static final String MEDIUM = "-fx-font-family: 'Pretendard Medium', 'Malgun Gothic';";

    /** 카드의 일정 한 줄. number 가 0 이면 지도에 없는(위치 미정) 일정. */
    public record Stop(int number, String time, String name, Category category, String moveToNext) {
    }

    /**
     * @param weather   예: "흐림 12° / 7°" (없으면 null)
     * @param totalMove 예: "총 59km · 약 1시간 24분" (없으면 null)
     */
    public record Data(String tripTitle, String period, String groupName, String dayTitle, String weather,
                       List<Stop> stops, String totalMove) {
        public Data {
            stops = List.copyOf(stops);
        }
    }

    private TripCard() {
    }

    /**
     * 카드를 만든다. 지도 타일을 기다리므로 결과는 잠시 뒤 화면 스레드에서 done 으로 온다.
     *
     * @param map 카드에 넣을 지도 (MapPanel.copyForCard). 이 메서드가 크기를 정하고 위치를 맞춘다.
     */
    public static void render(Data data, TileMapView map, Consumer<WritableImage> done) {
        Fonts.load();
        StackPane root = build(data, map);
        Scene scene = new Scene(root, WIDTH, HEIGHT, Color.web("#2F6FED"));
        // 카드는 앱 테마와 상관없이 늘 밝은 모양 (다크 모드 색 변수는 넣지 않는다)
        scene.getStylesheets().add(TripCard.class.getResource("/com/tripsync/css/app.css").toExternalForm());
        root.applyCss();
        root.layout();
        map.fitToMarkers();

        long started = System.nanoTime();
        PauseTransition poll = new PauseTransition(Duration.millis(300));
        poll.setOnFinished(e -> {
            double waited = (System.nanoTime() - started) / 1e9;
            if (map.hasMissingTiles() && waited < TILE_WAIT_SECONDS) {
                poll.playFromStart();   // 지도 타일이 아직 오는 중
                return;
            }
            root.applyCss();
            root.layout();
            done.accept(scene.snapshot(null));
        });
        poll.play();
    }

    private static StackPane build(Data data, TileMapView map) {
        // ---- 배경: 파랑 → 보라 그라데이션 + 흐린 원 장식 ----
        StackPane root = new StackPane();
        root.setPrefSize(WIDTH, HEIGHT);
        root.setMinSize(WIDTH, HEIGHT);
        root.setMaxSize(WIDTH, HEIGHT);
        root.setStyle("-fx-background-color: linear-gradient(from 0% 0% to 100% 100%, #2F6FED 0%, #4E5BE6 50%, #7B4FDB 100%);");
        Circle glowTop = new Circle(260, Color.rgb(255, 255, 255, 0.10));
        glowTop.setManaged(false);
        glowTop.setLayoutX(WIDTH - 80);
        glowTop.setLayoutY(120);
        Circle glowBottom = new Circle(340, Color.rgb(255, 255, 255, 0.07));
        glowBottom.setManaged(false);
        glowBottom.setLayoutX(-60);
        glowBottom.setLayoutY(HEIGHT - 260);

        // ---- 머리: 로고 · 제목 · 기간 · 모임 ----
        Label brand = label("TripSync", BOLD + "-fx-font-size: 34px; -fx-text-fill: white;");
        HBox brandRow = new HBox(16, AppIcon.view(56), brand);
        brandRow.setAlignment(Pos.CENTER_LEFT);
        Region brandSpacer = new Region();
        HBox.setHgrow(brandSpacer, Priority.ALWAYS);
        brandRow.getChildren().add(brandSpacer);
        if (data.weather() != null && !data.weather().isBlank()) {
            brandRow.getChildren().add(chip(data.weather(), "rgba(255,255,255,0.18)", "white"));
        }

        Label title = label(data.tripTitle(), BOLD + "-fx-font-size: 70px; -fx-text-fill: white;");
        title.setWrapText(true);
        title.setMaxWidth(WIDTH - 112);
        Label period = label(data.period(), MEDIUM + "-fx-font-size: 30px; -fx-text-fill: rgba(255,255,255,0.88);");
        VBox head = new VBox(10, title, period);
        if (data.groupName() != null && !data.groupName().isBlank()) {
            head.getChildren().add(label("함께하는 모임  ·  " + data.groupName(),
                    MEDIUM + "-fx-font-size: 27px; -fx-text-fill: rgba(255,255,255,0.80);"));
        }

        // ---- 지도 (둥근 모서리) + 날짜 칩 ----
        double mapW = WIDTH - 112;
        double mapH = 640;
        map.setMinSize(mapW, mapH);
        map.setPrefSize(mapW, mapH);
        map.setMaxSize(mapW, mapH);
        Rectangle clip = new Rectangle(mapW, mapH);
        clip.setArcWidth(64);
        clip.setArcHeight(64);
        map.setClip(clip);
        Label dayChip = chip(data.dayTitle(), "white", "#1B2538");
        StackPane.setAlignment(dayChip, Pos.TOP_LEFT);
        StackPane.setMargin(dayChip, new Insets(24));
        StackPane mapCard = new StackPane(map, dayChip);
        mapCard.setMaxSize(mapW, mapH);
        mapCard.setStyle("-fx-effect: dropshadow(gaussian, rgba(10, 20, 60, 0.35), 40, 0, 0, 12);");

        // ---- 일정 목록 ----
        VBox rows = new VBox(0);
        List<Stop> stops = data.stops();
        int shown = Math.min(stops.size(), MAX_ROWS);
        for (int i = 0; i < shown; i++) {
            Stop stop = stops.get(i);
            rows.getChildren().add(row(stop));
            boolean lastShown = i == shown - 1;
            if (stop.moveToNext() != null && !lastShown) {
                rows.getChildren().add(move(stop.moveToNext()));
            } else if (!lastShown) {
                rows.getChildren().add(gap());
            }
        }
        if (stops.size() > shown) {
            Label more = label("외 " + (stops.size() - shown) + "곳 더",
                    MEDIUM + "-fx-font-size: 24px; -fx-text-fill: #7C8894;");
            VBox.setMargin(more, new Insets(14, 0, 0, 74));
            rows.getChildren().add(more);
        }
        if (stops.isEmpty()) {
            rows.getChildren().add(label("이 날짜에는 아직 일정이 없습니다.",
                    MEDIUM + "-fx-font-size: 28px; -fx-text-fill: #7C8894;"));
        }
        VBox listCard = new VBox(rows);
        listCard.setPadding(new Insets(34, 40, 34, 40));
        listCard.setStyle("-fx-background-color: white; -fx-background-radius: 36;"
                + "-fx-effect: dropshadow(gaussian, rgba(10, 20, 60, 0.25), 30, 0, 0, 8);");
        listCard.setMinHeight(0);
        VBox.setVgrow(listCard, Priority.ALWAYS);

        // ---- 아래: 하루 이동 합계 · 만든 곳 ----
        Label total = label(data.totalMove() == null ? "" : data.totalMove(),
                BOLD + "-fx-font-size: 30px; -fx-text-fill: white;");
        Region footSpacer = new Region();
        HBox.setHgrow(footSpacer, Priority.ALWAYS);
        Label made = label("TripSync 로 함께 만든 여행", MEDIUM + "-fx-font-size: 24px; -fx-text-fill: rgba(255,255,255,0.80);");
        HBox footer = new HBox(total, footSpacer, made);
        footer.setAlignment(Pos.CENTER_LEFT);

        VBox page = new VBox(34, brandRow, head, mapCard, listCard, footer);
        page.setPadding(new Insets(64, 56, 56, 56));
        page.setFillWidth(true);

        root.getChildren().addAll(glowTop, glowBottom, page);
        return root;
    }

    private static HBox row(Stop stop) {
        StackPane badge;
        if (stop.number() > 0) {
            Circle circle = new Circle(27, MapPanel.colorOf(stop.category()));
            Label number = label(String.valueOf(stop.number()), BOLD + "-fx-font-size: 25px; -fx-text-fill: white;");
            badge = new StackPane(circle, number);
        } else {
            Circle circle = new Circle(27, Color.web("#E9EEF5"));
            Circle dot = new Circle(7, MapPanel.colorOf(stop.category()));
            badge = new StackPane(circle, dot);
        }
        badge.setMinSize(54, 54);
        badge.setMaxSize(54, 54);

        Label name = label(stop.name(), BOLD + "-fx-font-size: 32px; -fx-text-fill: #1B2538;");
        name.setMaxWidth(WIDTH - 112 - 80 - 160);
        String meta = (stop.time() == null ? "시간 미정" : stop.time()) + "  ·  " + stop.category().label();
        Label sub = label(meta, MEDIUM + "-fx-font-size: 23px; -fx-text-fill: #7C8894;");
        VBox text = new VBox(2, name, sub);
        text.setAlignment(Pos.CENTER_LEFT);

        HBox line = new HBox(20, badge, text);
        line.setAlignment(Pos.CENTER_LEFT);
        return line;
    }

    /** 두 장소 사이: 세로 점선 + "도보 9분 · 680m". */
    private static HBox move(String text) {
        Region dash = new Region();
        dash.setMinSize(4, 38);
        dash.setPrefSize(4, 38);
        dash.setMaxSize(4, 38);
        dash.setStyle("-fx-background-color: #F07A1C; -fx-background-radius: 2; -fx-opacity: 0.55;");
        Label label = label(text, BOLD + "-fx-font-size: 22px; -fx-text-fill: #F07A1C;");
        HBox move = new HBox(38, dash, label);
        move.setAlignment(Pos.CENTER_LEFT);
        move.setPadding(new Insets(4, 0, 4, 25));
        return move;
    }

    private static Region gap() {
        Region gap = new Region();
        gap.setMinHeight(18);
        return gap;
    }

    private static Label chip(String text, String background, String color) {
        Label chip = label(text, BOLD + "-fx-font-size: 26px; -fx-text-fill: " + color + ";"
                + "-fx-background-color: " + background + "; -fx-background-radius: 30; -fx-padding: 10 22 10 22;");
        chip.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        return chip;
    }

    private static Label label(String text, String style) {
        Label label = new Label(text);
        label.setStyle(style);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }
}
