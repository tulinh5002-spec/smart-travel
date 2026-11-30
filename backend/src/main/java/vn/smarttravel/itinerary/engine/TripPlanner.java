package vn.smarttravel.itinerary.engine;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import vn.smarttravel.itinerary.engine.DayTimer.DayResult;
import vn.smarttravel.itinerary.engine.DayTimer.Draft;
import vn.smarttravel.itinerary.engine.DayTimer.Timed;
import vn.smarttravel.itinerary.engine.EngineParams.MealWindow;
import vn.smarttravel.itinerary.engine.EngineParams.RouteParams;
import vn.smarttravel.itinerary.engine.EngineParams.SpendTier;
import vn.smarttravel.itinerary.engine.EngineTypes.Category;
import vn.smarttravel.itinerary.engine.EngineTypes.ItemType;
import vn.smarttravel.itinerary.engine.EngineTypes.WarningCode;
import vn.smarttravel.itinerary.engine.EngineTypes.Zone;
import vn.smarttravel.itinerary.engine.Plan.Unscheduled;
import vn.smarttravel.itinerary.engine.Preparation.ScoredCandidate;
import vn.smarttravel.itinerary.engine.Preparation.Warning;
import vn.smarttravel.itinerary.engine.Routing.Point;

/**
 * Bước 6–10 của engine (TECH 7.1) cho một chuyến, chạy sau {@link ItineraryEngine#prepare}. Dùng một lần.
 * Mọi vòng duyệt đi theo thứ tự đã sắp (điểm giảm dần, hoà theo id) nên kết quả tất định.
 */
final class TripPlanner {

    private static final double EPS = 1e-9;

    private enum Meal { LUNCH, DINNER }

    private record DayBuild(List<ScoredCandidate> visits, DayResult result) {
    }

    private final EngineParams params;
    private final RouteParams rp;
    private final TripInput in;
    private final Preparation prep;
    private final List<PlaceSnapshot> foods;
    private final SpendTier tier;
    private final Routing routing;
    private final DayTimer timer;
    private final Point hotel;
    private final int buffer;
    private final int paceMinutes;

    private final Set<Long> usedVisits = new HashSet<>();
    private final Set<Long> usedFoods = new HashSet<>();
    private final List<Warning> warnings = new ArrayList<>();
    private final List<Unscheduled> unscheduled = new ArrayList<>();

    TripPlanner(EngineParams params, TripInput in, Preparation prep, List<PlaceSnapshot> sortedPlaces) {
        this.params = params;
        this.rp = params.route();
        this.in = in;
        this.prep = prep;
        this.foods = sortedPlaces.stream().filter(p -> p.category() == Category.FOOD).toList();
        this.tier = params.spendTiers().get(in.spendLevel());
        this.routing = new Routing(rp, in.transport(), in.adults(), in.people(), params.adultsPerMotorbike());
        this.buffer = params.pace().get(in.pace()).bufferMinutes();
        this.paceMinutes = params.pace().get(in.pace()).visitHours() * 60;
        this.timer = new DayTimer(rp, routing, buffer, prep.fixed().mealPerPersonVnd(), in.adults(), in.children());
        this.hotel = prep.hotel() == null ? null : Point.of(prep.hotel().place());
    }

    Plan generate() {
        warnings.addAll(prep.warnings());
        Map<Integer, List<ScoredCandidate>> mustByDay = assignMustInclude();

        List<Plan.Day> days = new ArrayList<>(in.days());
        long meals = 0;
        long tickets = 0;
        long transport = prep.fixed().vehicleRentalVnd();
        long other = 0;
        // Ngân sách biến đổi = tham quan + dự phòng di chuyển; mỗi ngày tiêu vé + tiền chặng + phần bữa ăn đắt hơn ước tính.
        long variableBudget = prep.budgetVisitVnd() + prep.fixed().transportVnd();
        long spent = 0;
        for (int i = 0; i < in.days(); i++) {
            LocalDate date = in.startDate().plusDays(i);
            Zone zone = i < prep.dayZones().size() ? prep.dayZones().get(i) : null;
            // Phần còn lại chia đều cho các ngày còn lại (ngày trước tiêu ít thì ngày sau được nhiều hơn và ngược lại).
            long dayBudget = (variableBudget - spent) / (in.days() - i);
            long mealEstimate = prep.fixed().mealsVnd() * (i + 1) / in.days() - prep.fixed().mealsVnd() * i / in.days();
            DayOfWeek dow = date.getDayOfWeek();
            List<ScoredCandidate> pool = zone == null ? List.of() : prep.candidates().stream()
                    .filter(c -> c.place().zone() == zone && !c.mustInclude())
                    .filter(c -> !usedVisits.contains(c.place().id()) && c.place().isOpenOn(dow))
                    .toList();

            List<ScoredCandidate> chosen = select(mustByDay.getOrDefault(i, List.of()), pool, dayBudget); // bước 6
            List<ScoredCandidate> ordered = order(chosen);                                               // bước 7
            DayBuild built = repairAndFill(date, ordered, pool, dayBudget, mealEstimate);                // bước 8–9
            spent += daySpend(built.result(), mealEstimate);

            DayResult r = built.result();
            for (ScoredCandidate v : built.visits()) {
                usedVisits.add(v.place().id());
            }
            for (Timed t : r.items()) {
                PlaceSnapshot p = t.draft().place();
                switch (t.draft().type()) {
                    case MEAL -> {
                        meals += t.costVnd();
                        if (p != null && p.category() == Category.FOOD) {
                            usedFoods.add(p.id());
                        }
                    }
                    case VISIT -> tickets += t.costVnd();
                    case FREE, HOTEL -> other += t.costVnd();
                }
            }
            transport += r.legCostVnd();
            reportRemaining(i + 1, r);
            if (built.visits().isEmpty()) {
                warnings.add(new Warning(WarningCode.DAY_UNDERFILLED, Map.of("dayIndex", i + 1)));
            }
            days.add(new Plan.Day(i + 1, date, zone, r.items().stream().map(Timed::toItem).toList(),
                    r.returnLeg().minutes()));
        }

        // Bước 10
        long lodging = prep.hotel() == null ? 0 : prep.hotel().costVnd();
        Plan.Totals totals = new Plan.Totals(lodging, meals, tickets, transport, other);
        ItineraryEngine.addOverBudget(totals, in.budgetVnd(), warnings);
        return new Plan(prep.hotel(), days, totals, in.budgetVnd(), warnings, unscheduled);
    }

    // ---------------------------------------------------------------- điểm bắt buộc

    /** Điểm bắt buộc vào ngày đầu tiên có đúng zone và điểm đó mở cửa; không có thì cảnh báo + {@code unscheduled}. */
    private Map<Integer, List<ScoredCandidate>> assignMustInclude() {
        Map<Integer, List<ScoredCandidate>> out = new HashMap<>();
        for (ScoredCandidate c : prep.candidates()) {
            if (!c.mustInclude()) {
                continue;
            }
            long id = c.place().id();
            boolean zoneScheduled = false;
            int day = -1;
            for (int i = 0; i < prep.dayZones().size() && day < 0; i++) {
                if (prep.dayZones().get(i) == c.place().zone()) {
                    zoneScheduled = true;
                    if (c.place().isOpenOn(in.startDate().plusDays(i).getDayOfWeek())) {
                        day = i;
                    }
                }
            }
            if (day >= 0) {
                out.computeIfAbsent(day, d -> new ArrayList<>()).add(c);
            } else if (zoneScheduled) {
                warnings.add(new Warning(WarningCode.PLACE_CLOSED, Map.of("placeId", id)));
                unscheduled.add(new Unscheduled(id, "CLOSED"));
            } else {
                dropMust(id, "NO_DAY_FOR_ZONE");
            }
        }
        return out;
    }

    private void dropMust(long placeId, String reason) {
        warnings.add(new Warning(WarningCode.MUST_INCLUDE_DROPPED, Map.of("placeId", placeId, "reason", reason)));
        unscheduled.add(new Unscheduled(placeId, reason));
    }

    // ---------------------------------------------------------------- bước 6

    /**
     * Điểm bắt buộc vào trước; sau đó tham lam theo {@code S/(1+CostNorm)} × 0,8^(số điểm cùng loại đã chọn).
     * Bỏ qua ứng viên làm vượt số giờ của nhịp độ (tham quan + đệm + di chuyển ước tính theo thứ tự chọn)
     * hoặc làm vượt ngân sách của ngày (vé + tiền chặng ước tính; điểm 0đ vẫn tốn tiền chặng), rồi xét tiếp
     * ứng viên sau.
     */
    private List<ScoredCandidate> select(List<ScoredCandidate> must, List<ScoredCandidate> pool, long dayBudget) {
        List<ScoredCandidate> chosen = new ArrayList<>(must);
        int minutes = 0;
        long cost = 0;
        Point last = hotel;
        for (ScoredCandidate c : must) {
            Routing.Leg leg = routing.leg(last, Point.of(c.place()));
            minutes += leg.minutes() + c.place().avgVisitMinutes() + buffer;
            cost += c.costVnd() + leg.costVnd();
            last = Point.of(c.place());
        }
        Set<Long> taken = new HashSet<>();
        while (true) {
            ScoredCandidate best = null;
            double bestKey = 0;
            int bestAdd = 0;
            long bestCost = 0;
            for (ScoredCandidate c : pool) {
                if (taken.contains(c.place().id())) {
                    continue;
                }
                Routing.Leg leg = routing.leg(last, Point.of(c.place()));
                int add = leg.minutes() + c.place().avgVisitMinutes() + buffer;
                long addCost = c.costVnd() + leg.costVnd();
                if (minutes + add > paceMinutes || cost + addCost > dayBudget) {
                    continue;
                }
                double key = adjustedScore(c, chosen);
                if (best == null || key > bestKey + EPS) { // pool đã sắp theo id khi hoà điểm gốc
                    best = c;
                    bestKey = key;
                    bestAdd = add;
                    bestCost = addCost;
                }
            }
            if (best == null) {
                return chosen;
            }
            chosen.add(best);
            taken.add(best.place().id());
            minutes += bestAdd;
            cost += bestCost;
            last = Point.of(best.place());
        }
    }

    private double adjustedScore(ScoredCandidate c, List<ScoredCandidate> chosen) {
        double base = c.score() / (1 + c.costNorm());
        long same = chosen.stream().filter(x -> x.place().category() == c.place().category()).count();
        double penalty = Math.pow(rp.sameCategoryPenalty(), same);
        return base >= 0 ? base * penalty : base / penalty;
    }

    // ---------------------------------------------------------------- bước 7

    /** Nearest-neighbor từ khách sạn (không có thì từ tâm các điểm đã chọn), rồi 2-opt trên chu trình. */
    private List<ScoredCandidate> order(List<ScoredCandidate> chosen) {
        if (chosen.size() < 2) {
            return chosen;
        }
        List<Point> pts = chosen.stream().map(c -> Point.of(c.place())).toList();
        Point start = hotel != null ? hotel : centroid(pts);
        List<Integer> idx = routing.twoOpt(start, pts, routing.nearestNeighbor(start, pts));
        return idx.stream().map(chosen::get).toList();
    }

    private static Point centroid(List<Point> pts) {
        return new Point(pts.stream().mapToDouble(Point::lat).average().orElseThrow(),
                pts.stream().mapToDouble(Point::lng).average().orElseThrow());
    }

    // ---------------------------------------------------------------- bước 8 (chèn bữa ăn)

    /**
     * Xếp bữa ăn quanh các điểm theo thứ tự cho trước. Trước mỗi điểm, nếu đã tới khung bữa, hoặc ăn ngay SAU điểm đó
     * (mô phỏng thật: chờ mở cửa, phút đệm, đường tới quán) sẽ trễ khung bữa / làm ngày kết thúc sau giờ cuối ngày, thì
     * ăn trước; riêng điểm dài (≥ {@code mealInsideMinVisitMinutes}, vd khu du lịch cả ngày) phủ được bữa thì ăn ngay
     * trong điểm đó.
     * Hết điểm mà chưa ăn thì thêm bữa còn thiếu ở cuối ngày.
     */
    private DayResult buildDay(LocalDate date, List<ScoredCandidate> visits) {
        List<Draft> drafts = new ArrayList<>();
        Set<Long> dayFoods = new HashSet<>();
        Set<Meal> done = new HashSet<>();
        for (ScoredCandidate v : visits) {
            Draft visit = visitDraft(v.place());
            boolean added = false;
            for (Meal meal : Meal.values()) {
                if (added || done.contains(meal)) {
                    continue;
                }
                MealWindow w = window(meal);
                DayResult r = timer.run(date, hotel, drafts);
                int t = r.cursorMinute();
                List<Draft> tmp = new ArrayList<>(drafts);
                tmp.add(visit);
                DayResult rv = timer.run(date, hotel, tmp);
                Timed tv = rv.items().getLast();
                if (t < w.fromMinute() && preferMealAfter(meal, date, drafts, r, rv, visit, dayFoods)) {
                    continue;
                }
                if (t < w.fromMinute() && visit.durationMinutes() >= rp.mealInsideMinVisitMinutes()) {
                    int s = Math.max(tv.start(), w.fromMinute());
                    if (!tv.violation() && s <= w.toMinute() && s + w.durationMinutes() <= tv.end()) {
                        drafts.add(visit);
                        drafts.add(mealDraft(meal, v.place()));
                        added = true;
                        done.add(meal);
                        continue;
                    }
                }
                drafts.add(foodMeal(meal, date, r, dayFoods, Point.of(v.place())));
                done.add(meal);
            }
            if (!added) {
                drafts.add(visit);
            }
        }
        for (Meal meal : Meal.values()) {
            if (!done.contains(meal)) {
                drafts.add(foodMeal(meal, date, timer.run(date, hotel, drafts), dayFoods, null));
            }
        }
        return timer.run(date, hotel, drafts);
    }

    /**
     * Có nên để bữa SAU lượt tham quan {@code visit} (chưa tới khung bữa) không. Mô phỏng thật (chờ mở cửa, phút đệm,
     * đường tới quán), không chỉ so giờ kết thúc của điểm:
     * <ul>
     *   <li>ăn sau mà trễ khung bữa hoặc ngày kết thúc sau giờ cuối ngày → không (ăn trước);</li>
     *   <li>ăn sau ở quán thật → có;</li>
     *   <li>ăn sau chỉ được "ăn tại chỗ" (không quán nào tới kịp) → trừ khi ăn TRƯỚC ở quán thật xếp được (bữa và
     *       điểm không vi phạm, ngày không kết thúc sau giờ cuối ngày) VÀ không làm cụm bữa + điểm xong muộn hơn.</li>
     * </ul>
     * Mọi lần chọn quán ở đây dùng bản sao {@code dayFoods}.
     */
    private boolean preferMealAfter(Meal meal, LocalDate date, List<Draft> drafts, DayResult beforeVisit,
                                    DayResult afterVisit, Draft visit, Set<Long> dayFoods) {
        List<Draft> after = new ArrayList<>(afterVisit.items().stream().map(Timed::draft).toList());
        Draft mealAfter = foodMeal(meal, date, afterVisit, new HashSet<>(dayFoods), null);
        after.add(mealAfter);
        DayResult ra = timer.run(date, hotel, after);
        if (ra.items().getLast().violation() || ra.endMinute() > rp.dayEndMinute()) {
            return false;
        }
        if (mealAfter.place() != null) {
            return true;
        }
        Draft mealBefore = foodMeal(meal, date, beforeVisit, new HashSet<>(dayFoods), Point.of(visit.place()));
        if (mealBefore.place() == null) {
            return true;
        }
        List<Draft> before = new ArrayList<>(drafts);
        before.add(mealBefore);
        before.add(visit);
        DayResult rb = timer.run(date, hotel, before);
        List<Timed> items = rb.items();
        boolean beforeClean = !items.get(items.size() - 2).violation() && !items.getLast().violation()
                && rb.endMinute() <= rp.dayEndMinute();
        // Ăn trước chỉ đáng khi không làm cả cụm bữa + điểm xong muộn hơn (vd không ngồi chờ cả buổi sáng để ăn trưa
        // rồi mới đi điểm xa).
        return !(beforeClean && rb.endMinute() <= ra.endMinute());
    }

    private MealWindow window(Meal meal) {
        return meal == Meal.LUNCH ? rp.lunch() : rp.dinner();
    }

    /** Buổi suy từ giờ bắt đầu; khung bữa gắn theo loại bữa (không suy từ giờ đến). */
    private Draft mealDraft(Meal meal, PlaceSnapshot place) {
        MealWindow w = window(meal);
        return new Draft(ItemType.MEAL, null, place, null, null, w.durationMinutes(), null, false, w);
    }

    private static Draft visitDraft(PlaceSnapshot p) {
        return new Draft(ItemType.VISIT, null, p, null, null, p.avgVisitMinutes(), null, false, null);
    }

    /**
     * Quán FOOD gần vị trí hiện tại nhất, mở cửa trọn bữa và bắt đầu được trong khung bữa. Các tầng "vừa túi"
     * (giá bữa ≤ trung vị đã tính vào chi phí cố định, và: đúng hạng chưa dùng trong chuyến → hạng rẻ hơn chưa dùng
     * → đúng hạng/rẻ hơn đã dùng ở ngày khác) xét trước,
     * trong {@code mealMaxTravelMinutes} phút (không có vị trí → mọi quán); không có thì quán đúng hạng/rẻ hơn nhưng giá
     * trên trung vị trong tầm đó (RẺ NHẤT trước); vẫn không có thì lặp lại hai bước trên không giới hạn quãng đường;
     * cuối cùng mới tới quán vượt hạng (chưa dùng hôm nay → bất kỳ, rẻ nhất trước).
     * Không quán nào tới kịp → bữa không gắn địa điểm (ăn tại chỗ, giá = trung vị giá bữa).
     * Chưa có vị trí (không khách sạn, bữa là mục đầu ngày) thì đo khoảng cách từ {@code next} (điểm tham quan kế tiếp)
     * để không chọn quán ở xa chỉ vì id nhỏ; giờ đến quán vẫn tính như timer (chặng 0).
     */
    private Draft foodMeal(Meal meal, LocalDate date, DayResult r, Set<Long> dayFoods, Point next) {
        MealWindow w = window(meal);
        Point from = r.cursor() != null ? r.cursor() : hotel;
        Point rankFrom = from != null ? from : next;
        DayOfWeek dow = date.getDayOfWeek();
        List<PlaceSnapshot> withinBudget = foods.stream().filter(this::mealWithinEstimate).toList();
        List<List<PlaceSnapshot>> affordable = List.of(
                withinBudget.stream().filter(f -> inTier(f) && !usedFoods.contains(f.id()) && !dayFoods.contains(f.id()))
                        .toList(),
                withinBudget.stream().filter(f -> f.priceLevel() < tier.foodMinLevel()
                        && !usedFoods.contains(f.id()) && !dayFoods.contains(f.id())).toList(),
                withinBudget.stream().filter(f -> f.priceLevel() <= tier.foodMaxLevel() && !dayFoods.contains(f.id()))
                        .toList());
        List<List<PlaceSnapshot>> tierAny = List.of(
                foods.stream().filter(f -> f.priceLevel() <= tier.foodMaxLevel() && !dayFoods.contains(f.id())).toList());
        List<List<PlaceSnapshot>> pricier = List.of(
                foods.stream().filter(f -> !dayFoods.contains(f.id())).toList(),
                foods);
        record Attempt(List<List<PlaceSnapshot>> tiers, int maxTravel, boolean cheapestFirst) {
        }
        int cap = rp.mealMaxTravelMinutes();
        for (Attempt attempt : List.of(new Attempt(affordable, cap, false), new Attempt(tierAny, cap, true),
                new Attempt(affordable, Integer.MAX_VALUE, false), new Attempt(tierAny, Integer.MAX_VALUE, true),
                new Attempt(pricier, Integer.MAX_VALUE, true))) {
            int maxTravel = attempt.maxTravel();
            for (List<PlaceSnapshot> list : attempt.tiers()) {
                PlaceSnapshot best = null;
                double bestKm = 0;
                long bestPrice = 0;
                for (PlaceSnapshot f : list) {
                    Point fp = Point.of(f);
                    if (routing.leg(rankFrom, fp).minutes() > maxTravel) {
                        continue;
                    }
                    int arrive = Math.max(r.cursorMinute() + routing.leg(from, fp).minutes(), w.fromMinute());
                    int start = DayTimer.earliestOpen(f, dow, arrive, w.durationMinutes());
                    if (start < 0 || start > w.toMinute()) {
                        continue;
                    }
                    double km = rankFrom == null ? 0 : routing.roadKm(rankFrom, fp);
                    long price = mealPrice(f);
                    boolean better = best == null
                            || (attempt.cheapestFirst() && price != bestPrice ? price < bestPrice : km < bestKm - EPS);
                    if (better) {
                        best = f;
                        bestKm = km;
                        bestPrice = price;
                    }
                }
                if (best != null) {
                    dayFoods.add(best.id());
                    return mealDraft(meal, best);
                }
            }
        }
        return mealDraft(meal, null);
    }

    /** Giá một bữa / người (thiếu giá → coi bằng trung vị) không vượt trung vị đã tính vào chi phí cố định. */
    private boolean mealWithinEstimate(PlaceSnapshot f) {
        return mealPrice(f) <= prep.fixed().mealPerPersonVnd();
    }

    private long mealPrice(PlaceSnapshot f) {
        return f.maxPrice(EngineTypes.PriceType.MEAL_PER_PERSON).orElse(prep.fixed().mealPerPersonVnd());
    }

    private boolean inTier(PlaceSnapshot f) {
        return f.priceLevel() >= tier.foodMinLevel() && f.priceLevel() <= tier.foodMaxLevel();
    }

    // ---------------------------------------------------------------- bước 9

    /**
     * Sửa lỗi: vi phạm = ngoài giờ / đóng cửa / bữa trễ khung / kết thúc sau 21:00, cộng 1 nếu tiêu quá ngân sách ngày
     * mà còn điểm không bắt buộc để bỏ. Tối đa {@code maxRepairRounds} vòng đổi chỗ 2 điểm kề nhau (chọn cách đổi
     * giảm vi phạm nhiều nhất); không đổi được (hoặc hết vòng) thì bỏ điểm: vi phạm giờ → điểm có S thấp nhất (bắt buộc
     * bỏ sau cùng), chỉ vượt ngân sách → điểm không bắt buộc có S thấp nhất; lặp tới khi hết vi phạm.
     * Sau đó còn hơn {@code fillFreeMinutes} phút trống thì chèn ứng viên tốt nhất vào vị trí rẻ nhất nếu không tạo
     * vi phạm, không vượt giờ nhịp độ và không làm tiêu quá ngân sách ngày.
     */
    private DayBuild repairAndFill(LocalDate date, List<ScoredCandidate> ordered, List<ScoredCandidate> pool,
                                   long dayBudget, long mealEstimate) {
        List<ScoredCandidate> visits = new ArrayList<>(ordered);
        DayResult r = buildDay(date, visits);
        int rounds = 0;
        Set<Long> rejected = new HashSet<>();
        while (badness(r, visits, dayBudget, mealEstimate) > 0 && !visits.isEmpty()) {
            if (rounds < rp.maxRepairRounds()) {
                rounds++;
                List<ScoredCandidate> bestOrder = null;
                DayResult bestResult = null;
                int best = badness(r, visits, dayBudget, mealEstimate);
                for (int i = 0; i + 1 < visits.size(); i++) {
                    List<ScoredCandidate> swapped = new ArrayList<>(visits);
                    swapped.set(i, visits.get(i + 1));
                    swapped.set(i + 1, visits.get(i));
                    DayResult r2 = buildDay(date, swapped);
                    int b2 = badness(r2, swapped, dayBudget, mealEstimate);
                    if (b2 < best) {
                        bestOrder = swapped;
                        bestResult = r2;
                        best = b2;
                    }
                }
                if (bestOrder != null) {
                    visits = bestOrder;
                    r = bestResult;
                    continue;
                }
            }
            boolean timing = r.violations(rp.dayEndMinute()) > 0;
            ScoredCandidate drop = visits.stream()
                    .filter(c -> timing || !c.mustInclude())
                    .min(Comparator.comparing(ScoredCandidate::mustInclude)
                            .thenComparingDouble(ScoredCandidate::score)
                            .thenComparing(Comparator.comparingLong((ScoredCandidate c) -> c.place().id()).reversed()))
                    .orElseThrow();
            visits.remove(drop);
            rejected.add(drop.place().id());
            if (drop.mustInclude()) {
                dropMust(drop.place().id(), "NO_TIME");
            }
            r = buildDay(date, visits);
        }

        boolean inserted = true;
        while (inserted && paceMinutes - r.visitBusyMinutes(buffer) > rp.fillFreeMinutes()) {
            inserted = false;
            long spent = daySpend(r, mealEstimate);
            for (ScoredCandidate c : pool) {
                long id = c.place().id();
                if (rejected.contains(id) || visits.contains(c) || spent + c.costVnd() > dayBudget) {
                    continue;
                }
                List<ScoredCandidate> cand = new ArrayList<>(visits);
                cand.add(cheapestPosition(visits, c), c);
                DayResult r2 = buildDay(date, cand);
                rejected.add(id);
                if (r2.violations(rp.dayEndMinute()) == 0 && r2.visitBusyMinutes(buffer) <= paceMinutes
                        && daySpend(r2, mealEstimate) <= dayBudget) {
                    visits = cand;
                    r = r2;
                    inserted = true;
                    break;
                }
            }
        }
        return new DayBuild(List.copyOf(visits), r);
    }

    /** Số vi phạm giờ, cộng 1 nếu tiêu quá ngân sách ngày mà còn điểm không bắt buộc để bỏ. */
    private int badness(DayResult r, List<ScoredCandidate> visits, long dayBudget, long mealEstimate) {
        int v = r.violations(rp.dayEndMinute());
        boolean droppable = visits.stream().anyMatch(c -> !c.mustInclude());
        return droppable && daySpend(r, mealEstimate) > dayBudget ? v + 1 : v;
    }

    /** Tiền ngày tiêu từ ngân sách biến đổi: vé + mọi chặng + (tiền bữa thật − ước tính bữa của ngày). */
    private static long daySpend(DayResult r, long mealEstimate) {
        long tickets = 0;
        long meals = 0;
        for (Timed t : r.items()) {
            if (t.draft().type() == ItemType.VISIT) {
                tickets += t.costVnd();
            } else if (t.draft().type() == ItemType.MEAL) {
                meals += t.costVnd();
            }
        }
        return tickets + r.legCostVnd() + meals - mealEstimate;
    }

    /** Vị trí chèn làm tăng quãng đường ít nhất (đầu/cuối nối với khách sạn nếu có); hoà thì vị trí sớm nhất. */
    private int cheapestPosition(List<ScoredCandidate> visits, ScoredCandidate c) {
        Point p = Point.of(c.place());
        int bestPos = 0;
        double bestAdd = Double.MAX_VALUE;
        for (int k = 0; k <= visits.size(); k++) {
            Point prev = k == 0 ? hotel : Point.of(visits.get(k - 1).place());
            Point next = k == visits.size() ? hotel : Point.of(visits.get(k).place());
            double add = km(prev, p) + km(p, next) - km(prev, next);
            if (add < bestAdd - EPS) {
                bestAdd = add;
                bestPos = k;
            }
        }
        return bestPos;
    }

    private double km(Point a, Point b) {
        return a == null || b == null ? 0 : routing.roadKm(a, b);
    }

    /** Vi phạm còn lại sau bước 9 (thường không còn) thành cảnh báo. */
    private void reportRemaining(int dayIndex, DayResult r) {
        ItineraryEngine.reportTimingWarnings(dayIndex, r, rp.dayEndMinute(), warnings);
    }
}
