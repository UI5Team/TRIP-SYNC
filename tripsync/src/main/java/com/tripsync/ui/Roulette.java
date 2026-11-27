package com.tripsync.ui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

import com.tripsync.model.Category;
import com.tripsync.model.WishlistItem;

import javafx.animation.AnimationTimer;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Polygon;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;
import javafx.stage.StageStyle;
import javafx.stage.Window;

/**
 * '오늘 어디 갈까?' 룰렛. 공동 위시리스트의 후보로 판을 만들어 돌리고, 멈춘 곳을 바로 일정에 넣을 수 있다.
 *
 * <p>결과는 돌리기 전에 무작위로 정하고(RouletteMath), 판이 그 칸에서 멈추도록 각도를 계산해 4.6초 동안 천천히
 * 멈추게 돌린다. 도는 동안 바늘이 칸을 넘을 때마다 흔들리고 아래 이름이 바뀌며, 멈추면 색종이가 터진다.
 */
public final class Roulette {

    private static final double WHEEL_SIZE = 340;
    private static final int MAX_SLICES = 16;
    private static final double SPIN_SECONDS = 4.6;
    private static final double BUTTON_BAR_HEIGHT = 80;
    private static final Color[] COLORS = {
            Color.web("#2F6FED"), Color.web("#E0558F"), Color.web("#E08A1E"), Color.web("#8B5CE0"),
            Color.web("#2EA362"), Color.web("#0EA5B7"), Color.web("#EF6A62"), Color.web("#C78B14")};

    private final List<WishlistItem> all;
    private List<WishlistItem> candidates = List.of();
    private Category filter;

    private final Canvas wheel = new Canvas(WHEEL_SIZE, WHEEL_SIZE);
    private final Canvas confetti = new Canvas();
    private final Polygon pointer = new Polygon(0, 0, 30, 0, 15, 34);
    private final Button spinButton = new Button("돌리기");
    private final HBox chips = new HBox(6);
    private final Label hint = new Label();
    private final Label resultName = new Label(" ");
    private final Label resultMeta = new Label(" ");
    private Button addButton;

    private double rotation;
    private double pointerKick;
    private AnimationTimer spinTimer;
    private AnimationTimer confettiTimer;
    private WishlistItem winner;

    private Roulette(List<WishlistItem> wishes) {
        all = List.copyOf(wishes);
    }

    /**
     * 룰렛 창을 띄운다.
     *
     * @return '일정에 추가' 를 누르면 멈춘 후보. 그냥 닫으면 비어 있다.
     */
    public static Optional<WishlistItem> show(Window owner, List<WishlistItem> wishes) {
        if (wishes == null || wishes.size() < 2) {
            Toast.warn("후보 장소가 2곳 이상 있어야 룰렛을 돌릴 수 있습니다. 위시리스트에 가고 싶은 곳을 더 넣어 보세요.");
            return Optional.empty();
        }
        return new Roulette(wishes).open(owner);
    }

    private Optional<WishlistItem> open(Window owner) {
        Dialog<WishlistItem> dialog = new Dialog<>();
        if (owner != null) {
            dialog.initOwner(owner);
        }
        dialog.initStyle(StageStyle.TRANSPARENT);
        dialog.setTitle("룰렛");

        DialogPane pane = dialog.getDialogPane();
        pane.getStyleClass().addAll("ts-dialog", "place-picker", "roulette-dialog");
        Theme.styleDialog(pane);
        ButtonType add = new ButtonType("일정에 추가", ButtonBar.ButtonData.OK_DONE);
        ButtonType close = new ButtonType("닫기", ButtonBar.ButtonData.CANCEL_CLOSE);
        pane.getButtonTypes().setAll(close, add);
        if (pane.lookup(".button-bar") instanceof ButtonBar bar) {
            bar.setButtonOrder(ButtonBar.BUTTON_ORDER_MAC_OS);
            bar.setMinHeight(BUTTON_BAR_HEIGHT);
            bar.setPrefHeight(BUTTON_BAR_HEIGHT);
        }
        addButton = (Button) pane.lookupButton(add);
        addButton.getStyleClass().add("button-primary");
        addButton.setDisable(true);
        Node closeButton = pane.lookupButton(close);
        closeButton.getStyleClass().add("dialog-cancel");

        // ---- 머리글 ----
        StackPane iconCircle = new StackPane(Icons.of(Icons.Glyph.FOOD, 20));
        iconCircle.getStyleClass().add("place-picker-icon");
        iconCircle.setMinSize(42, 42);
        iconCircle.setMaxSize(42, 42);
        Label title = new Label("오늘 어디 갈까? 룰렛");
        title.getStyleClass().add("dialog-title");
        Label subtitle = new Label("공동 위시리스트의 후보 중에서 하나를 골라 드립니다. 분류를 고르고 가운데 버튼을 누르세요.");
        subtitle.getStyleClass().add("dialog-detail");
        subtitle.setWrapText(true);
        subtitle.setMaxWidth(420);
        subtitle.setMinHeight(Region.USE_PREF_SIZE);
        VBox titles = new VBox(3, title, subtitle);
        HBox.setHgrow(titles, Priority.ALWAYS);
        Button x = new Button("✕");
        x.getStyleClass().add("place-picker-close");
        x.setMinWidth(Region.USE_PREF_SIZE);
        x.setOnAction(e -> ((Button) closeButton).fire());
        HBox header = new HBox(14, iconCircle, titles, x);
        header.setAlignment(Pos.CENTER_LEFT);
        makeDraggable(header, pane);

        // ---- 판 ----
        pointer.getStyleClass().add("roulette-pointer");
        StackPane.setAlignment(pointer, Pos.TOP_CENTER);
        spinButton.getStyleClass().add("roulette-spin");
        spinButton.setMinSize(84, 84);
        spinButton.setMaxSize(84, 84);
        spinButton.setShape(new javafx.scene.shape.Circle(42));   // 앱의 버튼 모서리 규칙과 상관없이 동그랗게
        spinButton.setOnAction(e -> spin());
        StackPane wheelBox = new StackPane(wheel, spinButton, pointer);
        wheelBox.setMinSize(WHEEL_SIZE, WHEEL_SIZE + 14);
        wheelBox.setMaxSize(WHEEL_SIZE, WHEEL_SIZE + 14);
        StackPane.setAlignment(wheel, Pos.BOTTOM_CENTER);
        StackPane.setAlignment(spinButton, Pos.CENTER);
        spinButton.setTranslateY(7);

        hint.getStyleClass().add("dialog-detail");
        resultName.getStyleClass().add("roulette-result");
        resultMeta.getStyleClass().add("dialog-detail");
        VBox result = new VBox(4, hint, resultName, resultMeta);
        result.setAlignment(Pos.CENTER);

        chips.setAlignment(Pos.CENTER);
        VBox body = new VBox(16, header, chips, wheelBox, result);
        body.setAlignment(Pos.TOP_CENTER);
        body.setPrefWidth(520);
        body.setMaxWidth(520);

        // 색종이 층은 배치 계산에서 빼야 한다 (크기를 부모에 묶으면 부모가 다시 커지는 순환이 생긴다).
        confetti.setMouseTransparent(true);
        confetti.setManaged(false);
        StackPane content = new StackPane(body, confetti);
        content.layoutBoundsProperty().addListener((obs, old, now) -> {
            confetti.setWidth(now.getWidth());
            confetti.setHeight(now.getHeight());
        });
        pane.setContent(content);
        pane.getContent().getStyleClass().add("place-picker-content");

        Map<Category, Integer> counts = counts();
        filter = counts.getOrDefault(Category.FOOD, 0) >= 2 ? Category.FOOD : null;
        renderChips();
        useFilter(filter);

        dialog.setResultConverter(button -> button == add ? winner : null);
        dialog.setOnShowing(e -> {
            if (pane.getScene() != null) {
                pane.getScene().setFill(Color.TRANSPARENT);
            }
        });
        dialog.setOnShown(e -> {
            Window window = pane.getScene().getWindow();
            window.sizeToScene();
            if (owner != null) {
                window.setX(owner.getX() + (owner.getWidth() - window.getWidth()) / 2);
                window.setY(Math.max(owner.getY(), owner.getY() + (owner.getHeight() - window.getHeight()) / 2));
            }
            spinButton.requestFocus();
        });
        dialog.setOnHidden(e -> stopTimers());
        return dialog.showAndWait();
    }

    // ---- 분류 고르기 -----------------------------------------------------------------

    private Map<Category, Integer> counts() {
        Map<Category, Integer> counts = new EnumMap<>(Category.class);
        for (WishlistItem item : all) {
            counts.merge(item.category(), 1, Integer::sum);
        }
        return counts;
    }

    private void renderChips() {
        chips.getChildren().clear();
        chips.getChildren().add(chip("전체 " + all.size(), null));
        counts().forEach((category, count) -> chips.getChildren().add(chip(category.label() + " " + count, category)));
    }

    private Node chip(String text, Category category) {
        Label label = new Label(text);
        label.getStyleClass().add("wish-tab-label");
        StackPane chip = new StackPane(label);
        chip.getStyleClass().add("wish-tab");
        if (category == filter) {
            chip.getStyleClass().add("wish-tab-active");
        }
        chip.setOnMouseClicked(e -> {
            if (spinTimer != null) {
                return;   // 도는 중에는 바꾸지 않는다
            }
            filter = category;
            renderChips();
            useFilter(category);
        });
        return chip;
    }

    private void useFilter(Category category) {
        List<WishlistItem> picked = new ArrayList<>();
        for (WishlistItem item : all) {
            if (category == null || item.category() == category) {
                picked.add(item);
            }
        }
        boolean trimmed = picked.size() > MAX_SLICES;
        if (trimmed) {
            Collections.shuffle(picked);
            picked = new ArrayList<>(picked.subList(0, MAX_SLICES));
        }
        candidates = List.copyOf(picked);
        winner = null;
        if (addButton != null) {
            addButton.setDisable(true);
        }
        rotation = 0;
        spinButton.setText("돌리기");
        spinButton.setDisable(candidates.size() < 2);
        if (candidates.size() < 2) {
            hint.setText("이 분류의 후보가 2곳 이상이어야 돌릴 수 있습니다.");
        } else {
            hint.setText(candidates.size() + "곳 중 하나" + (trimmed ? " (후보가 많아 무작위 " + MAX_SLICES + "곳만 담았습니다)" : ""));
        }
        resultName.setText(" ");
        resultMeta.setText(" ");
        drawWheel();
    }

    // ---- 돌리기 ------------------------------------------------------------------------

    private void spin() {
        if (spinTimer != null || candidates.size() < 2) {
            return;
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        int n = candidates.size();
        int target = random.nextInt(n);
        double start = rotation;
        double end = RouletteMath.targetRotation(start, n, target, 0.15 + random.nextDouble() * 0.7,
                5 + random.nextInt(2));

        winner = null;
        addButton.setDisable(true);
        spinButton.setDisable(true);
        hint.setText("두구두구…");
        resultMeta.setText(" ");
        clearConfetti();

        spinTimer = new AnimationTimer() {
            private long first;
            private long last;
            private int lastIndex = -1;

            @Override
            public void handle(long now) {
                if (first == 0) {
                    first = now;
                    last = now;
                }
                double t = (now - first) / 1e9 / SPIN_SECONDS;
                double dt = (now - last) / 1e9;
                last = now;
                rotation = start + (end - start) * RouletteMath.easeOut(t);
                int index = RouletteMath.indexAt(rotation, n);
                if (index != lastIndex) {
                    lastIndex = index;
                    pointerKick = 1;                     // 칸을 넘을 때 바늘이 튕긴다
                    resultName.setText(candidates.get(index).placeName());
                }
                pointerKick *= Math.exp(-dt * 14);
                pointer.setRotate(-24 * pointerKick);
                drawWheel();
                if (t >= 1) {
                    stop();
                    spinTimer = null;
                    rotation = end;
                    pointer.setRotate(0);
                    drawWheel();
                    finish(RouletteMath.indexAt(end, n));
                }
            }
        };
        spinTimer.start();
    }

    private void finish(int index) {
        winner = candidates.get(index);
        hint.setText("오늘은 여기!");
        resultName.setText(winner.placeName());
        String note = winner.hasNote() ? "  ·  " + winner.note() : "";
        String author = winner.hasAuthor() ? "  ·  " + winner.authorName() + " 님 추천" : "";
        resultMeta.setText(winner.category().label() + note + author);
        addButton.setDisable(false);
        spinButton.setDisable(false);
        spinButton.setText("다시");
        burstConfetti();
    }

    // ---- 그리기 ------------------------------------------------------------------------

    private void drawWheel() {
        GraphicsContext g = wheel.getGraphicsContext2D();
        double size = wheel.getWidth();
        double cx = size / 2;
        double cy = size / 2;
        double radius = size / 2 - 10;
        g.clearRect(0, 0, size, size);

        g.setFill(Color.rgb(20, 40, 80, 0.18));
        g.fillOval(cx - radius - 4, cy - radius, (radius + 4) * 2, (radius + 6) * 2);
        g.setFill(Theme.isDark() ? Color.web("#2A2A30") : Color.WHITE);
        g.fillOval(cx - radius - 7, cy - radius - 7, (radius + 7) * 2, (radius + 7) * 2);

        int n = Math.max(1, candidates.size());
        double slice = 360.0 / n;
        for (int i = 0; i < n; i++) {
            double from = -90 + rotation + i * slice;
            g.setFill(colorOf(i, n));
            int steps = Math.max(2, (int) Math.ceil(slice / 3));
            double[] xs = new double[steps + 2];
            double[] ys = new double[steps + 2];
            xs[0] = cx;
            ys[0] = cy;
            for (int k = 0; k <= steps; k++) {
                double a = Math.toRadians(from + slice * k / steps);
                xs[k + 1] = cx + radius * Math.cos(a);
                ys[k + 1] = cy + radius * Math.sin(a);
            }
            g.fillPolygon(xs, ys, xs.length);
        }
        // 칸 경계선
        g.setStroke(Color.rgb(255, 255, 255, 0.85));
        g.setLineWidth(2);
        for (int i = 0; i < n && n > 1; i++) {
            double a = Math.toRadians(-90 + rotation + i * slice);
            g.strokeLine(cx, cy, cx + radius * Math.cos(a), cy + radius * Math.sin(a));
        }
        // 테두리의 작은 전구
        for (int i = 0; i < n * 2; i++) {
            double a = Math.toRadians(-90 + rotation + i * slice / 2);
            double bx = cx + (radius + 3.5) * Math.cos(a);
            double by = cy + (radius + 3.5) * Math.sin(a);
            g.setFill(i % 2 == 0 ? Color.web("#FFD36A") : Color.web("#FFF4D6"));
            g.fillOval(bx - 2.6, by - 2.6, 5.2, 5.2);
        }
        // 이름 (칸 가운데를 따라 바깥쪽에서 안쪽으로)
        Font font = Font.font("Malgun Gothic", FontWeight.BOLD, n > 8 ? 12 : 14);
        g.setFont(font);
        g.setFill(Color.WHITE);
        g.setTextBaseline(VPos.CENTER);
        for (int i = 0; i < candidates.size(); i++) {
            double mid = -90 + rotation + (i + 0.5) * slice;
            String name = fit(candidates.get(i).placeName(), font, radius * 0.5);
            g.save();
            g.translate(cx, cy);
            g.rotate(mid);
            if (Math.cos(Math.toRadians(mid)) < 0) {
                g.rotate(180);   // 왼쪽 절반은 글자가 뒤집히지 않게
                g.setTextAlign(TextAlignment.LEFT);
                g.fillText(name, -radius * 0.9, 0);
            } else {
                g.setTextAlign(TextAlignment.RIGHT);
                g.fillText(name, radius * 0.9, 0);
            }
            g.restore();
        }
    }

    /** 이웃한 칸끼리(처음과 끝 포함) 같은 색이 되지 않게. */
    private static Color colorOf(int index, int count) {
        if (count > 1 && index == count - 1 && index % COLORS.length == 0) {
            return COLORS[3];
        }
        return COLORS[index % COLORS.length];
    }

    private static String fit(String text, Font font, double maxWidth) {
        if (width(text, font) <= maxWidth) {
            return text;
        }
        String cut = text;
        while (cut.length() > 1 && width(cut + "…", font) > maxWidth) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut + "…";
    }

    private static double width(String text, Font font) {
        Text helper = new Text(text);
        helper.setFont(font);
        return helper.getLayoutBounds().getWidth();
    }

    // ---- 색종이 ------------------------------------------------------------------------

    private void burstConfetti() {
        double w = confetti.getWidth();
        double h = confetti.getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        int count = 120;
        double[] px = new double[count];
        double[] py = new double[count];
        double[] vx = new double[count];
        double[] vy = new double[count];
        double[] spin = new double[count];
        double[] angle = new double[count];
        double[] size = new double[count];
        Color[] color = new Color[count];
        Color[] palette = {Color.web("#FFD36A"), Color.web("#2F6FED"), Color.web("#E0558F"), Color.web("#2EA362"),
                Color.web("#F07A1C"), Color.web("#8B5CE0")};
        for (int i = 0; i < count; i++) {
            px[i] = w / 2 + random.nextDouble(-50, 50);
            py[i] = h * 0.52;
            double a = Math.toRadians(random.nextDouble(-160, -20));
            double speed = random.nextDouble(280, 620);
            vx[i] = Math.cos(a) * speed;
            vy[i] = Math.sin(a) * speed;
            spin[i] = random.nextDouble(-540, 540);
            angle[i] = random.nextDouble(360);
            size[i] = random.nextDouble(6, 11);
            color[i] = palette[i % palette.length];
        }
        if (confettiTimer != null) {
            confettiTimer.stop();
        }
        confettiTimer = new AnimationTimer() {
            private long first;
            private long last;

            @Override
            public void handle(long now) {
                if (first == 0) {
                    first = now;
                    last = now;
                }
                double t = (now - first) / 1e9;
                double dt = Math.min(0.05, (now - last) / 1e9);
                last = now;
                GraphicsContext g = confetti.getGraphicsContext2D();
                g.clearRect(0, 0, confetti.getWidth(), confetti.getHeight());
                double alpha = t < 1.6 ? 1 : Math.max(0, 1 - (t - 1.6) / 0.7);
                for (int i = 0; i < count; i++) {
                    vy[i] += 720 * dt;
                    vx[i] *= Math.exp(-dt * 1.2);
                    px[i] += vx[i] * dt;
                    py[i] += vy[i] * dt;
                    angle[i] += spin[i] * dt;
                    g.save();
                    g.translate(px[i], py[i]);
                    g.rotate(angle[i]);
                    g.setGlobalAlpha(alpha);
                    g.setFill(color[i]);
                    g.fillRect(-size[i] / 2, -size[i] * 0.3, size[i], size[i] * 0.6);
                    g.restore();
                }
                if (alpha <= 0) {
                    clearConfetti();
                }
            }
        };
        confettiTimer.start();
    }

    private void clearConfetti() {
        if (confettiTimer != null) {
            confettiTimer.stop();
            confettiTimer = null;
        }
        confetti.getGraphicsContext2D().clearRect(0, 0, confetti.getWidth(), confetti.getHeight());
    }

    private void stopTimers() {
        if (spinTimer != null) {
            spinTimer.stop();
            spinTimer = null;
        }
        clearConfetti();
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
}
