package vn.smarttravel.itinerary.engine;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

import vn.smarttravel.itinerary.engine.EngineParams.MealWindow;
import vn.smarttravel.itinerary.engine.EngineParams.RouteParams;
import vn.smarttravel.itinerary.engine.EngineTypes.ItemType;
import vn.smarttravel.itinerary.engine.EngineTypes.PriceType;
import vn.smarttravel.itinerary.engine.EngineTypes.Slot;
import vn.smarttravel.itinerary.engine.Routing.Leg;
import vn.smarttravel.itinerary.engine.Routing.Point;

/**
 * Bước 8 (mô phỏng giờ) và chi phí từng mục, dùng chung cho generate và recompute để cùng thứ tự → cùng giờ, cùng tiền.
 * Giờ tính bằng phút từ 00:00 của ngày.
 *
 * <ul>
 *   <li>Bắt đầu lúc {@code dayStartMinute} tại khách sạn (không có khách sạn: tại mục đầu tiên, không tính chặng).</li>
 *   <li>VISIT: đến trước giờ mở cửa thì chờ; không có khung mở cửa nào chứa trọn lượt tham quan thì rút ngắn tới giờ
 *       đóng cửa nếu còn ≥ {@code minVisitShare} thời lượng, không được → vi phạm.</li>
 *   <li>MEAL: không bắt đầu trước khung bữa (buổi tối → bữa tối, còn lại → bữa trưa); bắt đầu sau khung → trễ bữa.
 *       MEAL ngay sau VISIT cùng địa điểm (ăn trong khu tham quan dài) nằm bên trong lượt tham quan nếu vừa,
 *       không tính chặng và không đẩy giờ.</li>
 *   <li>Mục khoá giờ giữ nguyên giờ; đến muộn hơn giờ đó → chồng giờ.</li>
 *   <li>Sau mỗi VISIT cộng phút đệm theo nhịp độ. Có khách sạn thì tính chặng về khách sạn cuối ngày.</li>
 * </ul>
 */
final class DayTimer {

    private static final int MINUTES_PER_DAY = 24 * 60;

    /**
     * Mục chưa có giờ. {@code slot} null → suy từ giờ bắt đầu (generate); có slot (recompute) thì mục chưa khoá giờ
     * không bắt đầu trước đầu buổi đó. {@code lockedStart} null → không khoá. {@code mealWindow}: khung bữa của MEAL
     * (bắt buộc với MEAL, null với loại khác) — cố định theo loại bữa, không suy từ giờ đến.
     */
    record Draft(ItemType type, Slot slot, PlaceSnapshot place, String title, Integer lockedStart,
                 int durationMinutes, Long userCostVnd, boolean costPerPerson, MealWindow mealWindow) {
    }

    /** {@code durationMinutes} có thể ngắn hơn của {@code draft} khi lượt tham quan bị rút cho vừa giờ đóng cửa. */
    record Timed(Draft draft, Slot slot, int start, int end, Leg leg, long costVnd,
                 boolean closedDay, boolean outsideHours, boolean mealLate, boolean overlap) {

        int durationMinutes() {
            return end - start;
        }

        boolean violation() {
            return closedDay || outsideHours || mealLate;
        }

        Plan.Item toItem() {
            return new Plan.Item(draft.type(), slot, draft.place(), draft.title(), time(start), time(end),
                    draft.lockedStart() != null, durationMinutes(), leg.minutes(), costVnd,
                    draft.userCostVnd(), draft.costPerPerson());
        }
    }

    /** {@code cursorMinute}/{@code cursor}: thời điểm rảnh tiếp theo (đã cộng đệm) và vị trí hiện tại (null = chưa đi đâu). */
    record DayResult(List<Timed> items, Leg returnLeg, int endMinute, int cursorMinute, Point cursor) {

        int violations(int dayEndMinute) {
            int v = (int) items.stream().filter(Timed::violation).count();
            return endMinute > dayEndMinute ? v + 1 : v;
        }

        /** Phút bận cho tham quan: thời lượng + đệm + di chuyển tới các VISIT (không tính bữa ăn). */
        int visitBusyMinutes(int bufferMinutes) {
            return items.stream().filter(t -> t.draft().type() == ItemType.VISIT)
                    .mapToInt(t -> t.durationMinutes() + bufferMinutes + t.leg().minutes()).sum();
        }

        long legCostVnd() {
            return items.stream().mapToLong(t -> t.leg().costVnd()).sum() + returnLeg.costVnd();
        }
    }

    private final RouteParams rp;
    private final Routing routing;
    private final int bufferMinutes;
    private final long mealPerPersonVnd;
    private final int adults;
    private final int children;

    DayTimer(RouteParams rp, Routing routing, int bufferMinutes, long mealPerPersonVnd, int adults, int children) {
        this.rp = rp;
        this.routing = routing;
        this.bufferMinutes = bufferMinutes;
        this.mealPerPersonVnd = mealPerPersonVnd;
        this.adults = adults;
        this.children = children;
    }

    /** Khung bữa theo buổi người dùng chọn (recompute): buổi tối → bữa tối, còn lại → bữa trưa. */
    MealWindow mealWindow(Slot slot) {
        return slot == Slot.EVENING ? rp.dinner() : rp.lunch();
    }

    /** Giờ sớm nhất của buổi: sáng = đầu ngày, chiều = 12:00, tối = 18:00; không có buổi → đầu ngày. */
    int slotStart(Slot slot) {
        if (slot == null || slot == Slot.MORNING) {
            return rp.dayStartMinute();
        }
        return slot == Slot.AFTERNOON ? 12 * 60 : 18 * 60;
    }

    DayResult run(LocalDate date, Point hotel, List<Draft> drafts) {
        DayOfWeek dow = date.getDayOfWeek();
        List<Timed> out = new ArrayList<>(drafts.size());
        int t = rp.dayStartMinute();
        Point loc = hotel;
        int end = t;
        Timed prevVisit = null;

        for (Draft d : drafts) {
            PlaceSnapshot p = d.place();
            int dur = d.durationMinutes();

            if (d.type() == ItemType.MEAL && d.lockedStart() == null && prevVisit != null && p != null
                    && p.id() == prevVisit.draft().place().id()) {
                MealWindow w = d.mealWindow();
                int s = Math.max(Math.max(prevVisit.start(), w.fromMinute()), slotStart(d.slot()));
                if (s + dur <= prevVisit.end()) {
                    Slot slot = d.slot() != null ? d.slot() : slotOf(s);
                    out.add(new Timed(d, slot, s, s + dur, Leg.NONE, cost(d), false, false,
                            s > w.toMinute(), false));
                    prevVisit = null;
                    continue;
                }
            }

            Leg leg = p == null ? Leg.NONE : routing.leg(loc, Point.of(p));
            int arrive = t + leg.minutes();
            int start;
            boolean closedDay = false;
            boolean outside = false;
            boolean mealLate = false;
            boolean overlap = false;

            if (d.lockedStart() != null) {
                start = d.lockedStart();
                overlap = start < arrive;
                if (p != null && d.type() != ItemType.FREE && d.type() != ItemType.HOTEL) {
                    closedDay = !p.isOpenOn(dow);
                    outside = !closedDay && !fits(p, dow, start, start + dur);
                }
            } else {
                int earliest = Math.max(arrive, slotStart(d.slot()));
                MealWindow w = d.type() == ItemType.MEAL ? d.mealWindow() : null;
                if (w != null) {
                    earliest = Math.max(earliest, w.fromMinute());
                }
                start = earliest;
                if (p != null && (d.type() == ItemType.VISIT || d.type() == ItemType.MEAL)) {
                    if (!p.isOpenOn(dow)) {
                        closedDay = true;
                    } else {
                        int open = earliestOpen(p, dow, earliest, dur);
                        if (open < 0 && d.type() == ItemType.VISIT) {
                            int[] trimmed = trimToClosing(p, dow, earliest, dur);
                            if (trimmed != null) {
                                open = trimmed[0];
                                dur = trimmed[1];
                            }
                        }
                        if (open < 0) {
                            outside = true;
                        } else {
                            start = open;
                        }
                    }
                }
                if (w != null) {
                    mealLate = start > w.toMinute();
                }
            }

            int finish = start + dur;
            Slot slot = d.slot() != null ? d.slot() : slotOf(start);
            Timed timed = new Timed(d, slot, start, finish, leg, cost(d), closedDay, outside, mealLate, overlap);
            out.add(timed);
            t = Math.max(t, finish) + (d.type() == ItemType.VISIT ? bufferMinutes : 0);
            end = Math.max(end, finish);
            if (p != null) {
                loc = Point.of(p);
            }
            prevVisit = d.type() == ItemType.VISIT ? timed : null;
        }

        Leg back = hotel == null ? Leg.NONE : routing.leg(loc, hotel);
        return new DayResult(out, back, end, t, loc);
    }

    /** Chi phí cả nhóm: người dùng nhập thì dùng (× số người nếu tính theo người); không thì theo loại mục. */
    long cost(Draft d) {
        int people = adults + children;
        if (d.userCostVnd() != null) {
            return d.costPerPerson() ? d.userCostVnd() * people : d.userCostVnd();
        }
        PlaceSnapshot p = d.place();
        return switch (d.type()) {
            case VISIT -> p == null ? 0 : ItineraryEngine.visitCost(p, adults, children);
            case MEAL -> (p == null ? mealPerPersonVnd
                    : p.maxPrice(PriceType.MEAL_PER_PERSON).orElse(mealPerPersonVnd)) * people;
            case FREE, HOTEL -> 0;
        };
    }

    static Slot slotOf(int minute) {
        if (minute < 12 * 60) {
            return Slot.MORNING;
        }
        return minute < 18 * 60 ? Slot.AFTERNOON : Slot.EVENING;
    }

    static LocalTime time(int minute) {
        int m = Math.max(0, Math.min(minute, MINUTES_PER_DAY - 1));
        return LocalTime.of(m / 60, m % 60);
    }

    static int minuteOf(LocalTime t) {
        return t.getHour() * 60 + t.getMinute();
    }

    // ---------------------------------------------------------------- giờ mở cửa

    /**
     * Các khung mở cửa trong ngày (phút, cuối khung có thể > 24h với giờ qua đêm). {@code close = 23:59} = hết ngày.
     * Giờ qua đêm của hôm trước (close < open) cho thêm khung [0, close].
     */
    static List<int[]> intervals(PlaceSnapshot p, DayOfWeek dow) {
        List<int[]> out = new ArrayList<>();
        if (p.hours().isEmpty()) {
            out.add(new int[] {0, 2 * MINUTES_PER_DAY});
            return out;
        }
        int today = dow.getValue();
        int yesterday = dow.minus(1).getValue();
        for (PlaceSnapshot.Hours h : p.hours()) {
            int open = minuteOf(h.open());
            int close = h.close().equals(LocalTime.of(23, 59)) ? MINUTES_PER_DAY : minuteOf(h.close());
            if (h.dow() == today) {
                out.add(new int[] {open, close > open ? close : MINUTES_PER_DAY + close});
            } else if (h.dow() == yesterday && close < open) {
                out.add(new int[] {0, close});
            }
        }
        return out;
    }

    /**
     * Lượt tham quan không vừa khung mở cửa: rút ngắn tới giờ đóng cửa nếu vẫn còn ≥ {@code minVisitShare} thời lượng
     * (vd khu du lịch cả ngày đến muộn vì đường xa). Trả {@code [giờ bắt đầu, thời lượng mới]} hoặc null.
     */
    private int[] trimToClosing(PlaceSnapshot p, DayOfWeek dow, int from, int duration) {
        int min = (int) Math.ceil(duration * rp.minVisitShare() - 1e-9);
        int[] best = null;
        for (int[] iv : intervals(p, dow)) {
            int s = Math.max(from, iv[0]);
            int available = Math.min(duration, iv[1] - s);
            if (available >= min && (best == null || s < best[0])) {
                best = new int[] {s, available};
            }
        }
        return best;
    }

    static boolean fits(PlaceSnapshot p, DayOfWeek dow, int start, int end) {
        return intervals(p, dow).stream().anyMatch(iv -> start >= iv[0] && end <= iv[1]);
    }

    /** Giờ bắt đầu sớm nhất ≥ {@code from} sao cho trọn {@code duration} nằm trong một khung mở cửa; −1 nếu không có. */
    static int earliestOpen(PlaceSnapshot p, DayOfWeek dow, int from, int duration) {
        int best = -1;
        for (int[] iv : intervals(p, dow)) {
            int s = Math.max(from, iv[0]);
            if (s + duration <= iv[1] && (best < 0 || s < best)) {
                best = s;
            }
        }
        return best;
    }
}
