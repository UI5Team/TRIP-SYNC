package com.tripsync.ui;

import java.util.ArrayList;
import java.util.List;

import com.tripsync.model.GeoPoint;
import com.tripsync.ui.map.PathWalker;
import com.tripsync.ui.map.TileMapView;

import javafx.animation.AnimationTimer;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/**
 * 동선 재생: 그날의 동선을 따라 점이 움직이고, 카메라가 따라가며, 지나온 길은 주황색으로 남는다.
 *
 * <p>순서: 첫 장소에서 잠깐 멈춤 → 구간 이동 → 다음 장소에서 멈춤 … → 마지막에 하루 합계를 보여 주고 원래 화면으로.
 * 구간마다 확대 단계를 그 구간이 잘 보이게 바꾸고(공항 길은 넓게, 골목 도보는 가깝게), 이동 시간은 실제 거리에 따라
 * 1.8~3.6초로 정한다 (긴 길도 지루하지 않게).
 */
final class RoutePlayer {

    /** 지도 위의 장소 하나 (번호 순서). */
    record Stop(long id, String name, String time) {
    }

    private static final double PAUSE_SECONDS = 1.0;
    private static final double END_SECONDS = 2.8;

    private final TileMapView map;
    private final VBox caption;
    private final Label title;
    private final Label subtitle;
    private final Runnable onFinished;

    private AnimationTimer timer;
    private final List<Phase> phases = new ArrayList<>();
    private List<Stop> stops = List.of();
    private List<PathWalker> walkers = List.of();
    private List<Integer> zooms = List.of();
    private long startNanos;
    private long lastNanos;
    private double camLat;
    private double camLng;

    /** 재생 순서의 한 칸: 장소에서 멈춤(STAY), 구간 이동(MOVE), 마무리(END). */
    private record Phase(Kind kind, int index, double start, double end, String title, String subtitle) {
        enum Kind { STAY, MOVE, END }
    }

    RoutePlayer(TileMapView map, VBox caption, Label title, Label subtitle, Runnable onFinished) {
        this.map = map;
        this.caption = caption;
        this.title = title;
        this.subtitle = subtitle;
        this.onFinished = onFinished;
    }

    boolean isPlaying() {
        return timer != null;
    }

    /**
     * @param stops     위치가 있는 일정 (지도 번호 순서)
     * @param legs      구간마다의 점 목록 (stops.size() - 1 개)
     * @param legLabels 구간 설명 (예: "도보 9분 · 680m"). 실제 길이 없으면 null 원소
     * @param summary   하루 합계 (예: "총 5.2km · 약 38분"). 없으면 null
     */
    void play(List<Stop> stops, List<List<GeoPoint>> legs, List<String> legLabels, String summary) {
        stop(false);
        if (stops.size() < 2 || legs.size() != stops.size() - 1) {
            return;
        }
        this.stops = List.copyOf(stops);
        List<PathWalker> w = new ArrayList<>();
        List<Integer> z = new ArrayList<>();
        for (List<GeoPoint> leg : legs) {
            PathWalker walker = new PathWalker(leg);
            w.add(walker);
            // 구간 전체가 보이는 확대에서 한 단계 물러나 앞길도 보이게 (카메라가 점을 따라가므로)
            z.add(Math.max(TileMapView.MIN_ZOOM, Math.min(16, map.zoomToFit(leg, 60) - 1)));
        }
        walkers = w;
        zooms = z;

        phases.clear();
        double t = 0;
        for (int i = 0; i < stops.size(); i++) {
            Stop stop = stops.get(i);
            String stayTitle = (i + 1) + "  " + stop.name();
            String staySub = (i == 0 ? "출발" : "도착") + (stop.time() == null ? "" : "  ·  " + stop.time());
            phases.add(new Phase(Phase.Kind.STAY, i, t, t + PAUSE_SECONDS, stayTitle, staySub));
            t += PAUSE_SECONDS;
            if (i < legs.size()) {
                double seconds = travelSeconds(walkers.get(i).length());
                String label = legLabels.get(i) == null
                        ? "직선 " + com.tripsync.data.RouteService.distance(walkers.get(i).length())
                        : legLabels.get(i);
                phases.add(new Phase(Phase.Kind.MOVE, i, t, t + seconds, (i + 1) + " → " + (i + 2) + "   " + label,
                        stop.name() + "  →  " + stops.get(i + 1).name()));
                t += seconds;
            }
        }
        phases.add(new Phase(Phase.Kind.END, stops.size() - 1, t, t + END_SECONDS, "하루 동선 끝!",
                summary == null ? "장소 " + stops.size() + "곳" : summary));

        GeoPoint first = legs.get(0).get(0);
        camLat = first.lat();
        camLng = first.lng();
        caption.setVisible(true);
        startNanos = 0;
        timer = new AnimationTimer() {
            @Override
            public void handle(long now) {
                frame(now);
            }
        };
        timer.start();
    }

    /** 재생을 멈추고 원래 화면(모든 장소가 보이게)으로 돌아간다. */
    void stop() {
        stop(true);
    }

    private void stop(boolean notify) {
        if (timer == null) {
            return;
        }
        timer.stop();
        timer = null;
        caption.setVisible(false);
        map.setSelected(null);
        map.setPlayback(null);
        map.fitToMarkers();
        if (notify) {
            onFinished.run();
        }
    }

    private void frame(long now) {
        if (startNanos == 0) {
            startNanos = now;
            lastNanos = now;
        }
        double elapsed = (now - startNanos) / 1e9;
        double dt = Math.min(0.1, (now - lastNanos) / 1e9);
        lastNanos = now;

        Phase phase = phases.get(phases.size() - 1);
        for (Phase candidate : phases) {
            if (elapsed < candidate.end()) {
                phase = candidate;
                break;
            }
        }
        if (elapsed >= phases.get(phases.size() - 1).end()) {
            stop();
            return;
        }
        title.setText(phase.title());
        subtitle.setText(phase.subtitle());

        int leg;
        double fraction;
        int zoom;
        switch (phase.kind()) {
            case STAY -> {
                // 장소에서 멈춤: 그 핀을 강조하고, 다음 구간 확대로 바꿔 둔다.
                leg = Math.max(0, phase.index() - 1);
                fraction = phase.index() == 0 ? 0 : 1;
                zoom = zooms.get(Math.min(phase.index(), zooms.size() - 1));
                map.setSelected(stops.get(phase.index()).id());
            }
            case MOVE -> {
                leg = phase.index();
                double t = (elapsed - phase.start()) / (phase.end() - phase.start());
                fraction = t * t * (3 - 2 * t);   // 천천히 출발 → 빠르게 → 천천히 도착
                zoom = zooms.get(leg);
                map.setSelected(null);
            }
            default -> {
                leg = walkers.size() - 1;
                fraction = 1;
                zoom = zooms.get(leg);
                map.setSelected(stops.get(stops.size() - 1).id());
            }
        }

        PathWalker walker = walkers.get(leg);
        GeoPoint dot = walker.pointAt(fraction);
        GeoPoint ahead = walker.pointAt(Math.min(1, fraction + 0.02));
        if (fraction >= 1) {
            ahead = null;
        }
        // 카메라는 점을 부드럽게 따라간다 (프레임 속도와 상관없이 같은 빠르기).
        double follow = 1 - Math.exp(-dt * 5.5);
        camLat += (dot.lat() - camLat) * follow;
        camLng += (dot.lng() - camLng) * follow;
        map.showPlayback(new TileMapView.Playback(leg, fraction, dot, ahead), new GeoPoint(camLat, camLng), zoom);
    }

    /** 긴 길도 지루하지 않게: 50m → 1.8초, 50km 쯤 → 3.4초. */
    static double travelSeconds(double meters) {
        double seconds = 1.6 + 0.6 * Math.log10(Math.max(meters, 50) / 50);
        return Math.max(1.8, Math.min(3.6, seconds));
    }
}
