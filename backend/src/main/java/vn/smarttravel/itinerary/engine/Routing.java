package vn.smarttravel.itinerary.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import vn.smarttravel.itinerary.engine.EngineParams.RouteParams;
import vn.smarttravel.itinerary.engine.EngineTypes.Transport;

/**
 * Khoảng cách, thời gian và chi phí một chặng theo phương tiện (PARAMS "Tham số lộ trình"), cùng thứ tự
 * thăm (nearest-neighbor + 2-opt, bước 7). Quãng đường = haversine × hệ số đường vòng.
 * Chi phí mỗi chặng làm tròn lên nghìn đồng.
 */
final class Routing {

    record Point(double lat, double lng) {
        static Point of(PlaceSnapshot p) {
            return new Point(p.lat(), p.lng());
        }
    }

    /** Một chặng: phút di chuyển và chi phí cả nhóm. */
    record Leg(int minutes, long costVnd) {
        static final Leg NONE = new Leg(0, 0);
    }

    private static final double EARTH_RADIUS_KM = 6371.0;
    private static final double IMPROVE_EPS = 1e-9;

    private final RouteParams rp;
    private final Transport transport;
    private final int vehicles;
    private final int people;

    Routing(RouteParams rp, Transport transport, int adults, int people, int adultsPerMotorbike) {
        this.rp = rp;
        this.transport = transport;
        this.people = people;
        this.vehicles = switch (transport) {
            case MOTORBIKE -> ceilDiv(adults, adultsPerMotorbike);
            case CAR -> ceilDiv(people, rp.carSeats());
            case WALK_GRAB -> people; // Grab bike chở 1 khách
        };
    }

    static double haversineKm(Point a, Point b) {
        double dLat = Math.toRadians(b.lat() - a.lat());
        double dLng = Math.toRadians(b.lng() - a.lng());
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(a.lat())) * Math.cos(Math.toRadians(b.lat()))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * EARTH_RADIUS_KM * Math.asin(Math.min(1, Math.sqrt(h)));
    }

    double roadKm(Point a, Point b) {
        return haversineKm(a, b) * rp.detourFactor();
    }

    Leg leg(Point from, Point to) {
        if (from == null || to == null) {
            return Leg.NONE;
        }
        double km = roadKm(from, to);
        if (km <= 0) {
            return Leg.NONE;
        }
        return switch (transport) {
            case MOTORBIKE -> new Leg(minutes(km, rp.motorbikeKmh()), costForKm(km));
            case CAR -> new Leg(minutes(km, rp.carKmh()), costForKm(km));
            case WALK_GRAB -> km <= rp.walkMaxKm()
                    ? new Leg(minutes(km, rp.walkKmh()), 0)
                    : new Leg(minutes(km, rp.grabBikeKmh()), costForKm(km));
        };
    }

    /** Chi phí cả nhóm cho một chặng {@code km} km đường (đi bộ được tính như Grab bike). */
    long costForKm(double km) {
        return switch (transport) {
            case MOTORBIKE -> roundUpThousand(km * rp.motorbikeFuelPerKmVnd()) * vehicles;
            case CAR -> Math.max(roundUpThousand(km * rp.carPerKmVnd()), rp.carMinPerLegVnd()) * vehicles;
            case WALK_GRAB -> Math.max(roundUpThousand(km * rp.grabBikePerKmVnd()), rp.grabBikeMinPerLegVnd()) * vehicles;
        };
    }

    int people() {
        return people;
    }

    private static int minutes(double km, double kmh) {
        return (int) Math.ceil(km / kmh * 60 - 1e-9);
    }

    private static long roundUpThousand(double vnd) {
        return (long) Math.ceil(vnd / 1000 - 1e-9) * 1000;
    }

    private static int ceilDiv(int a, int b) {
        return (a + b - 1) / b;
    }

    // ---------------------------------------------------------------- bước 7

    /** Thứ tự nearest-neighbor từ {@code start}; hoà khoảng cách thì lấy chỉ số nhỏ hơn. */
    List<Integer> nearestNeighbor(Point start, List<Point> pts) {
        List<Integer> order = new ArrayList<>(pts.size());
        boolean[] used = new boolean[pts.size()];
        Point cur = start;
        for (int step = 0; step < pts.size(); step++) {
            int best = -1;
            double bestKm = Double.MAX_VALUE;
            for (int i = 0; i < pts.size(); i++) {
                if (!used[i]) {
                    double km = roadKm(cur, pts.get(i));
                    if (km < bestKm - IMPROVE_EPS) {
                        best = i;
                        bestKm = km;
                    }
                }
            }
            used[best] = true;
            order.add(best);
            cur = pts.get(best);
        }
        return order;
    }

    /**
     * 2-opt trên chu trình start → … → start (lần cải thiện đầu tiên, lặp tới khi không còn cải thiện).
     * Không bao giờ dài hơn thứ tự đầu vào.
     */
    List<Integer> twoOpt(Point start, List<Point> pts, List<Integer> initial) {
        List<Integer> order = new ArrayList<>(initial);
        int n = order.size();
        boolean improved = true;
        while (improved) {
            improved = false;
            for (int i = 0; i < n - 1 && !improved; i++) {
                for (int k = i + 1; k < n && !improved; k++) {
                    Point before = i == 0 ? start : pts.get(order.get(i - 1));
                    Point first = pts.get(order.get(i));
                    Point last = pts.get(order.get(k));
                    Point after = k == n - 1 ? start : pts.get(order.get(k + 1));
                    double delta = roadKm(before, first) + roadKm(last, after)
                            - roadKm(before, last) - roadKm(first, after);
                    if (delta > IMPROVE_EPS) {
                        Collections.reverse(order.subList(i, k + 1));
                        improved = true;
                    }
                }
            }
        }
        return order;
    }

    /** Độ dài chu trình start → order → start (km đường). */
    double cycleKm(Point start, List<Point> pts, List<Integer> order) {
        double km = 0;
        Point cur = start;
        for (int i : order) {
            km += roadKm(cur, pts.get(i));
            cur = pts.get(i);
        }
        return km + roadKm(cur, start);
    }
}
