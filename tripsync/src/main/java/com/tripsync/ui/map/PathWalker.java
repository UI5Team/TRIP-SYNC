package com.tripsync.ui.map;

import java.util.ArrayList;
import java.util.List;

import com.tripsync.model.GeoPoint;

/**
 * 경로(점 목록)를 따라 걷는다: 전체 길이의 몇 % 지점이 어디인지, 거기까지 지나온 점들은 무엇인지.
 * 동선 재생(지도 위를 움직이는 점)과 지나온 길 강조에 쓴다. 거리는 지구 둘레 기준(하버사인)으로 잰다.
 */
public final class PathWalker {

    private static final double EARTH_RADIUS_M = 6_371_000;

    private final List<GeoPoint> points;
    /** cumulative[i] = 첫 점에서 i 번째 점까지의 거리(m). */
    private final double[] cumulative;

    public PathWalker(List<GeoPoint> path) {
        if (path == null || path.isEmpty()) {
            throw new IllegalArgumentException("경로에 점이 없습니다.");
        }
        points = List.copyOf(path);
        cumulative = new double[points.size()];
        for (int i = 1; i < points.size(); i++) {
            cumulative[i] = cumulative[i - 1] + meters(points.get(i - 1), points.get(i));
        }
    }

    /** 경로 전체 길이(m). */
    public double length() {
        return cumulative[cumulative.length - 1];
    }

    /** 길이의 fraction(0~1) 지점. 범위를 벗어나면 처음 · 끝 점. */
    public GeoPoint pointAt(double fraction) {
        if (points.size() == 1 || length() == 0) {
            return fraction < 1 ? points.get(0) : points.get(points.size() - 1);
        }
        double target = clamp01(fraction) * length();
        int i = segmentIndex(target);
        double segment = cumulative[i + 1] - cumulative[i];
        double t = segment == 0 ? 0 : (target - cumulative[i]) / segment;
        GeoPoint a = points.get(i);
        GeoPoint b = points.get(i + 1);
        return new GeoPoint(a.lat() + (b.lat() - a.lat()) * t, a.lng() + (b.lng() - a.lng()) * t);
    }

    /** 처음부터 fraction 지점까지 지나온 점들 (마지막 점은 pointAt(fraction)). */
    public List<GeoPoint> prefix(double fraction) {
        List<GeoPoint> out = new ArrayList<>();
        out.add(points.get(0));
        if (points.size() == 1 || length() == 0) {
            return out;
        }
        double target = clamp01(fraction) * length();
        int i = segmentIndex(target);
        for (int k = 1; k <= i; k++) {
            out.add(points.get(k));
        }
        out.add(pointAt(fraction));
        return out;
    }

    /** target(m) 가 들어 있는 구간의 시작 점 번호. */
    private int segmentIndex(double target) {
        int lo = 0;
        int hi = cumulative.length - 1;
        while (hi - lo > 1) {
            int mid = (lo + hi) >>> 1;
            if (cumulative[mid] <= target) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    /** 두 점 사이 거리(m), 하버사인 공식. */
    public static double meters(GeoPoint a, GeoPoint b) {
        double dLat = Math.toRadians(b.lat() - a.lat());
        double dLng = Math.toRadians(b.lng() - a.lng());
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(a.lat())) * Math.cos(Math.toRadians(b.lat()))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * EARTH_RADIUS_M * Math.asin(Math.min(1, Math.sqrt(h)));
    }

    private static double clamp01(double value) {
        return Math.max(0, Math.min(1, value));
    }
}
