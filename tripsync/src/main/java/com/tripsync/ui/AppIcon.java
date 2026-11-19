package com.tripsync.ui;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.FillRule;
import javafx.scene.shape.StrokeLineCap;
import javafx.stage.Stage;

/**
 * TripSync 로고: 파란 둥근 사각형 위로 점선 경로를 따라 날아가는 흰 비행기.
 * 창 제목줄 · 작업 표시줄 · 상단바 · 로그인 화면 · 실행 파일 아이콘에 모두 이 그림 하나를 쓴다.
 *
 * 그림은 render() 가 코드로 그리고(크기마다 따로 그려 작은 크기에서도 또렷, 작으면 점선 생략),
 * 그 결과를 PNG 로 저장해 resources/com/tripsync/icon 에 넣어 쓴다. 창 아이콘은 PNG 로 읽은 이미지만
 * Windows 에 전달되기 때문이다 (화면을 찍어 만든 이미지는 JavaFX 가 창 아이콘으로 넘기지 않는다).
 * 그림을 바꾸면 AppIconExport 로 PNG 를 다시 만든다.
 */
public final class AppIcon {

    /** Windows 가 작업 표시줄 · Alt+Tab · 제목줄에서 골라 쓰는 크기들. */
    static final int[] SIZES = {16, 20, 24, 32, 40, 48, 64, 96, 128, 256};
    private static final String RESOURCE = "/com/tripsync/icon/tripsync-%d.png";
    private static final Color LIGHT = Color.web("#5B9BFF");
    private static final Color DEEP = Color.web("#1D4FC4");

    private AppIcon() {
    }

    /** 창 아이콘 (제목줄 · 작업 표시줄 · Alt+Tab). JavaFX 스레드에서 부른다. */
    public static void install(Stage stage) {
        stage.getIcons().setAll(images());
    }

    public static List<Image> images() {
        List<Image> images = new ArrayList<>();
        for (int size : SIZES) {
            Image image = load(size);
            if (image != null) {
                images.add(image);
            }
        }
        return images;
    }

    /** 화면에 넣을 로고 (size 는 논리 픽셀). 고해상도 화면에서도 흐리지 않게 큰 PNG 를 줄여 쓴다. */
    public static ImageView view(double size) {
        Image image = load(size * 2.5 > 128 ? 256 : 128);
        ImageView view = new ImageView(image != null ? image : render((int) Math.ceil(size * 3)));
        view.setFitWidth(size);
        view.setFitHeight(size);
        view.setSmooth(true);
        view.getStyleClass().add("app-logo");
        return view;
    }

    private static Image load(int size) {
        try (InputStream in = AppIcon.class.getResourceAsStream(String.format(RESOURCE, size))) {
            return in == null ? null : new Image(in);
        } catch (IOException e) {
            return null;
        }
    }

    /** 로고 그림. AppIconExport 가 PNG 를 만들 때와, PNG 가 없을 때의 대체 그림으로 쓴다. */
    public static WritableImage render(int size) {
        Canvas canvas = new Canvas(size, size);
        GraphicsContext g = canvas.getGraphicsContext2D();
        double s = size;

        // 배경: 왼쪽 위가 밝은 대각선 그라데이션의 둥근 사각형
        double inset = size <= 24 ? 0 : s * 0.03;
        double box = s - inset * 2;
        double arc = box * 0.46;
        g.setFill(new LinearGradient(0, 0, 1, 1, true, CycleMethod.NO_CYCLE,
                new Stop(0, LIGHT), new Stop(1, DEEP)));
        g.fillRoundRect(inset, inset, box, box, arc, arc);

        boolean detailed = size >= 32;
        double planeCx = detailed ? s * 0.58 : s * 0.5;
        double planeCy = detailed ? s * 0.42 : s * 0.5;
        double planeSize = box * (detailed ? 0.56 : 0.70);

        if (detailed) {
            // 출발점 → 비행기까지 이어지는 점선 경로
            g.setStroke(Color.rgb(255, 255, 255, 0.62));
            g.setLineWidth(Math.max(1.5, s * 0.045));
            g.setLineCap(StrokeLineCap.ROUND);
            double dash = s * 0.075;
            g.setLineDashes(dash, dash * 0.9);
            g.beginPath();
            g.moveTo(s * 0.22, s * 0.79);
            g.quadraticCurveTo(s * 0.24, s * 0.52, s * 0.44, s * 0.56);
            g.stroke();
            g.setLineDashes((double[]) null);
            // 출발점 표시
            double dot = s * 0.10;
            g.setFill(Color.WHITE);
            g.fillOval(s * 0.22 - dot / 2, s * 0.79 - dot / 2, dot, dot);
            g.setStroke(Color.rgb(255, 255, 255, 0.35));
            g.setLineWidth(s * 0.025);
            g.strokeArc(s * 0.22 - dot, s * 0.79 - dot, dot * 2, dot * 2, 0, 360, ArcType.OPEN);
        }

        // 흰 비행기 (24×24 기준 경로를 45° 기울여 오른쪽 위로 날아가게)
        double scale = planeSize / 24.0;
        g.save();
        g.translate(planeCx, planeCy);
        g.rotate(45);
        g.scale(scale, scale);
        g.translate(-12, -12);
        g.setFill(Color.WHITE);
        g.setFillRule(FillRule.NON_ZERO);
        g.beginPath();
        g.appendSVGPath(Icons.Glyph.PLANE.path());
        g.fill();
        g.restore();

        SnapshotParameters params = new SnapshotParameters();
        params.setFill(Color.TRANSPARENT);
        return canvas.snapshot(params, null);
    }
}
