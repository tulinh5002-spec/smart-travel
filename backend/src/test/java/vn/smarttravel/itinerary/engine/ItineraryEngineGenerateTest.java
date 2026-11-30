package vn.smarttravel.itinerary.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.smarttravel.itinerary.engine.EngineFixture.MONDAY;
import static vn.smarttravel.itinerary.engine.EngineFixture.request;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import vn.smarttravel.itinerary.engine.EngineExceptions.BudgetTooLowException;
import vn.smarttravel.itinerary.engine.EngineExceptions.TripValidationException;
import vn.smarttravel.itinerary.engine.EngineParams.RouteParams;
import vn.smarttravel.itinerary.engine.EngineTypes.Category;
import vn.smarttravel.itinerary.engine.EngineTypes.ItemType;
import vn.smarttravel.itinerary.engine.EngineTypes.LodgingMode;
import vn.smarttravel.itinerary.engine.EngineTypes.Pace;
import vn.smarttravel.itinerary.engine.EngineTypes.PriceType;
import vn.smarttravel.itinerary.engine.EngineTypes.Slot;
import vn.smarttravel.itinerary.engine.EngineTypes.SpendLevel;
import vn.smarttravel.itinerary.engine.EngineTypes.Transport;
import vn.smarttravel.itinerary.engine.EngineTypes.WarningCode;
import vn.smarttravel.itinerary.engine.EngineTypes.Zone;
import vn.smarttravel.itinerary.engine.PlaceSnapshot.Price;
import vn.smarttravel.itinerary.engine.Plan.DayInput;
import vn.smarttravel.itinerary.engine.Plan.Item;
import vn.smarttravel.itinerary.engine.Plan.ItemInput;
import vn.smarttravel.itinerary.engine.Preparation.ScoredCandidate;
import vn.smarttravel.itinerary.engine.Routing.Point;

/** Bước 6–10 và recompute (TECH 7.1, mục 8: ≥ 12 case). */
class ItineraryEngineGenerateTest {

    private static final EngineParams PARAMS = EngineParams.defaults();
    private static final RouteParams RP = PARAMS.route();

    private final ItineraryEngine engine = new ItineraryEngine(PARAMS);
    private final List<PlaceSnapshot> places = EngineFixture.places();

    private Plan generate(EngineFixture.Builder b) {
        return engine.generate(b.build(), places);
    }

    private static List<Item> items(Plan p, ItemType type) {
        return p.days().stream().flatMap(d -> d.items().stream()).filter(i -> i.type() == type).toList();
    }

    private static List<Long> visitIds(Plan.Day d) {
        return d.items().stream().filter(i -> i.type() == ItemType.VISIT).map(i -> i.place().id()).toList();
    }

    private static boolean hasWarning(Plan p, WarningCode code) {
        return p.warnings().stream().anyMatch(w -> w.code() == code);
    }

    private static int min(LocalTime t) {
        return DayTimer.minuteOf(t);
    }

    @Nested
    class Generate {

        @Test
        void enoughBudgetGivesEveryDayVisitsLunchAndDinner() {
            Plan p = generate(request());

            assertThat(p.hotel().place().id()).isEqualTo(23);
            assertThat(p.days()).hasSize(3);
            assertThat(p.days()).extracting(Plan.Day::dayIndex).containsExactly(1, 2, 3);
            assertThat(p.days()).extracting(Plan.Day::date)
                    .containsExactly(EngineFixture.TUESDAY, EngineFixture.TUESDAY.plusDays(1), EngineFixture.TUESDAY.plusDays(2));
            for (Plan.Day d : p.days()) {
                assertThat(d.zone()).isNotNull();
                assertThat(visitIds(d)).as("ngày %d", d.dayIndex()).isNotEmpty();
                List<Item> meals = d.items().stream().filter(i -> i.type() == ItemType.MEAL).toList();
                assertThat(meals).hasSize(2);
                assertThat(meals.get(1).slot()).isEqualTo(Slot.EVENING);
                assertThat(d.returnTravelMinutes()).isPositive();
            }
            assertThat(p.warnings()).isEmpty();
            assertThat(p.unscheduled()).isEmpty();
        }

        @Test
        void budgetTooLowStillThrowsBeforePlanning() {
            assertThatThrownBy(() -> generate(request().budget(2_000_000)))
                    .isInstanceOfSatisfying(BudgetTooLowException.class,
                            e -> assertThat(e.minBudgetVnd()).isEqualTo(3_456_000));
        }

        @Test
        void totalsAddUpAndStayWithinBudget() {
            Plan p = generate(request());

            long tickets = items(p, ItemType.VISIT).stream().mapToLong(Item::estCostVnd).sum();
            long meals = items(p, ItemType.MEAL).stream().mapToLong(Item::estCostVnd).sum();
            assertThat(p.totals().ticketsVnd()).isEqualTo(tickets);
            assertThat(p.totals().mealsVnd()).isEqualTo(meals);
            assertThat(p.totals().lodgingVnd()).isEqualTo(1_600_000);
            assertThat(p.totals().transportVnd()).as("thuê xe 450k + xăng").isGreaterThan(450_000);
            assertThat(p.totals().otherVnd()).isZero();
            assertThat(p.totals().grandVnd()).isLessThanOrEqualTo(10_000_000);
            // Ngân sách tham quan của chuyến không bị vượt (chia đều theo ngày, phần dư dồn sang ngày sau)
            assertThat(tickets).isLessThanOrEqualTo(engine.prepare(request().build(), places).budgetVisitVnd());
            assertThat(hasWarning(p, WarningCode.OVER_BUDGET)).isFalse();
        }

        @Test
        void oneDayTripHasNoHotelAndStartsAtFirstStop() {
            Plan p = generate(request().days(1).lodging(LodgingMode.AUTO, null));

            assertThat(p.hotel()).isNull();
            assertThat(p.totals().lodgingVnd()).isZero();
            Plan.Day d = p.days().getFirst();
            assertThat(d.returnTravelMinutes()).isZero();
            assertThat(d.items().getFirst().travelMinutes()).isZero();
            assertThat(d.items().getFirst().start()).isEqualTo(LocalTime.of(8, 0));
        }

        @Test
        void packedPaceVisitsMoreThanRelaxed() {
            int relaxed = items(generate(request().pace(Pace.RELAXED)), ItemType.VISIT).size();
            int packed = items(generate(request().pace(Pace.PACKED)), ItemType.VISIT).size();
            assertThat(packed).isGreaterThan(relaxed);
        }

        @Test
        void deterministicAndIndependentOfInputOrder() {
            EngineFixture.Builder b = request().days(5).budget(25_000_000).must(13L, 2L);
            Plan first = engine.generate(b.build(), places);
            List<PlaceSnapshot> shuffled = new ArrayList<>(places);
            Collections.shuffle(shuffled, new Random(7));
            assertThat(engine.generate(b.build(), places)).isEqualTo(first);
            assertThat(engine.generate(b.build(), shuffled)).isEqualTo(first);
        }

        @Test
        void longVisitIsTrimmedToClosingTimeAndLunchIsEatenInside() {
            // Khu núi 480' mở 08–17h; từ khách sạn mất ~1 giờ nên chỉ còn < 480' → rút tới 17:00 (≥ 75%)
            Plan p = generate(request().days(2).must(13L));
            Plan.Day d = p.days().stream().filter(x -> visitIds(x).contains(13L)).findFirst().orElseThrow();
            Item visit = d.items().stream().filter(i -> i.type() == ItemType.VISIT && i.place().id() == 13).findFirst()
                    .orElseThrow();
            assertThat(visit.end()).isEqualTo(LocalTime.of(17, 0));
            assertThat(visit.durationMinutes()).isLessThan(480).isGreaterThanOrEqualTo(360);
            Item lunch = d.items().get(d.items().indexOf(visit) + 1);
            assertThat(lunch.type()).isEqualTo(ItemType.MEAL);
            assertThat(lunch.place().id()).isEqualTo(13);
            assertThat(lunch.travelMinutes()).isZero();
            assertThat(lunch.start()).isEqualTo(LocalTime.of(11, 30));
            assertThat(p.warnings()).isEmpty();
        }

        @Test
        void remoteZoneKeepsItsVisitAndEatsOnSiteWhenNoRestaurantIsReachableInTime() {
            // Thánh địa (MY_SON) cách khách sạn ~1,5 giờ: tham quan 09:3x–12:3x, quán gần nhất tới nơi sau 13:30
            // → bữa trưa không gắn quán (ăn tại chỗ) thay vì bỏ điểm tham quan.
            Plan p = generate(request().days(2).must(15L));
            Plan.Day d = p.days().getFirst();

            assertThat(d.zone()).isEqualTo(Zone.MY_SON);
            assertThat(visitIds(d)).containsExactly(15L);
            Item lunch = d.items().get(1);
            assertThat(lunch.type()).isEqualTo(ItemType.MEAL);
            assertThat(lunch.place()).isNull();
            assertThat(lunch.travelMinutes()).isZero();
            assertThat(lunch.estCostVnd()).isEqualTo(90_000L * 2);
            assertThat(p.unscheduled()).isEmpty();
        }

        @Test
        void sameZoneOnSeveralDaysNeverRepeatsAPlace() {
            // Chỉ còn zone TRUNG_TAM → 4 ngày đều ở TRUNG_TAM, các ngày sau phải dùng điểm khác
            List<PlaceSnapshot> central = places.stream().filter(p -> p.zone() == Zone.TRUNG_TAM).toList();
            Plan p = engine.generate(request().days(4).budget(20_000_000).pace(Pace.PACKED).build(), central);

            assertThat(p.days()).extracting(Plan.Day::zone).containsOnly(Zone.TRUNG_TAM);
            List<Long> visits = items(p, ItemType.VISIT).stream().map(i -> i.place().id()).toList();
            assertThat(visits).doesNotHaveDuplicates();
            assertThat(hasWarning(p, WarningCode.DAY_UNDERFILLED)).as("hết điểm thì ngày sau trống").isTrue();
        }

        @Test
        void afternoonOnlyPlaceStillGetsLunchInTheLunchWindow() {
            // Chỉ có công viên (mở 15–22h): trước đây bước chèn bữa tưởng điểm xong trước 13:30 (không tính chờ mở
            // cửa) và bữa trưa rơi sang khung tối → cả ngày không có bữa trưa, không cảnh báo
            List<PlaceSnapshot> parkOnly = places.stream().filter(p -> p.id() == 4
                    || p.category() == Category.FOOD || p.category() == Category.HOTEL).toList();
            Plan p = engine.generate(request().days(1).interests("gia-dinh").build(), parkOnly);
            List<Item> items = p.days().getFirst().items();

            assertThat(items).extracting(Item::type).containsExactly(ItemType.MEAL, ItemType.VISIT, ItemType.MEAL);
            assertThat(min(items.get(0).start())).isBetween(RP.lunch().fromMinute(), RP.lunch().toMinute());
            assertThat(items.get(1).start()).isEqualTo(LocalTime.of(15, 0));
            assertThat(min(items.get(2).start())).isBetween(RP.dinner().fromMinute(), RP.dinner().toMinute());
            assertThat(p.warnings()).isEmpty();
        }

        @Test
        void lunchGoesBeforeAVisitThatWouldPushItPastTheWindow() {
            // Điểm bắt buộc mở 10–17h, 205': chạy 10:00–13:25, cộng đệm 15' = 13:40 > 13:30. Trước đây chỉ so giờ
            // kết thúc của điểm (13:25 ≤ 13:30) nên bữa trưa bị dời ra sau → trễ khung → bỏ luôn điểm bắt buộc.
            for (int days = 1; days <= 2; days++) {
                List<PlaceSnapshot> withLong = new ArrayList<>(places);
                withLong.add(new PlaceSnapshot(99, "dai-gia", "dai-gia", Category.ATTRACTION, Zone.TRUNG_TAM, 16.062,
                        108.226, 205, 1, 4.5, 10, false, Set.of("lich-su"), List.of(),
                        List.of(1, 2, 3, 4, 5, 6, 7).stream()
                                .map(d -> new PlaceSnapshot.Hours(d, LocalTime.of(10, 0), LocalTime.of(17, 0))).toList()));
                Plan p = engine.generate(request().days(days).must(99L).build(), withLong);
                Plan.Day d = p.days().stream().filter(x -> visitIds(x).contains(99L)).findFirst().orElseThrow();

                assertThat(p.unscheduled()).as("%d ngày", days).isEmpty();
                Item lunch = d.items().stream().filter(i -> i.type() == ItemType.MEAL).findFirst().orElseThrow();
                assertThat(min(lunch.start())).isBetween(RP.lunch().fromMinute(), RP.lunch().toMinute());
                assertThat(p.warnings()).extracting(Preparation.Warning::code)
                        .doesNotContain(WarningCode.MUST_INCLUDE_DROPPED, WarningCode.DAY_UNDERFILLED);
            }
        }

        @Test
        void lunchAtARealRestaurantBeforeTheVisitBeatsEatingOnSiteAfterIt() {
            // Núi 08:00–10:00, rồi điểm 99 mở 12:00, cách mọi quán > 30': ăn SAU điểm 99 (12:45 + đệm) thì không quán
            // nào tới kịp trước 13:30 → trước đây vẫn coi là "vừa" và ra bữa không quán (ăn tại chỗ, xong 14:00) dù ăn
            // TRƯỚC ở quán thật rồi đi điểm 99 xong sớm hơn.
            List<PlaceSnapshot> data = new ArrayList<>(places.stream().filter(p -> p.id() == 8
                    || p.category() == Category.FOOD || p.category() == Category.HOTEL).toList());
            data.add(new PlaceSnapshot(99, "xa-gia", "xa-gia", Category.ATTRACTION, Zone.NAM, 16.145, 108.31, 45, 1,
                    4.5, 10, false, Set.of("thien-nhien"), List.of(),
                    List.of(1, 2, 3, 4, 5, 6, 7).stream()
                            .map(d -> new PlaceSnapshot.Hours(d, LocalTime.of(12, 0), LocalTime.of(17, 0))).toList()));
            Plan p = engine.generate(request().days(1).must(99L).build(), data);
            List<Item> items = p.days().getFirst().items();

            assertThat(visitIds(p.days().getFirst())).containsExactlyInAnyOrder(8L, 99L);
            Item lunch = items.stream().filter(i -> i.type() == ItemType.MEAL).findFirst().orElseThrow();
            assertThat(lunch.place()).as("bữa trưa có quán thật").isNotNull();
            assertThat(min(lunch.start())).isBetween(RP.lunch().fromMinute(), RP.lunch().toMinute());
            assertThat(items.indexOf(lunch)).as("ăn trước điểm 99").isLessThan(
                    items.indexOf(items.stream().filter(i -> i.place() != null && i.place().id() == 99).findFirst()
                            .orElseThrow()));
            assertThat(p.warnings()).isEmpty();
        }

        @Test
        void firstMealWithoutHotelIsChosenNearTheNextVisit() {
            // Không khách sạn, bữa trưa là mục đầu ngày (công viên mở 15h). Trước đây chưa có vị trí → mọi quán "0 km"
            // → lấy id nhỏ nhất (quán rẻ ở Hội An, id 0) rồi đi ~55' về công viên.
            List<PlaceSnapshot> parkOnly = new ArrayList<>(places.stream().filter(p -> p.id() == 4
                    || p.category() == Category.FOOD || p.category() == Category.HOTEL).toList());
            parkOnly.add(new PlaceSnapshot(0, "quan-xa", "quan-xa", Category.FOOD, Zone.NAM, 15.878, 108.329, 45, 1,
                    4.0, 5, false, Set.of("am-thuc"), List.of(new Price(PriceType.MEAL_PER_PERSON, 40_000, 40_000)),
                    List.of(1, 2, 3, 4, 5, 6, 7).stream()
                            .map(d -> new PlaceSnapshot.Hours(d, LocalTime.of(6, 0), LocalTime.of(21, 0))).toList()));
            Plan p = engine.generate(request().days(1).interests("gia-dinh").build(), parkOnly);
            List<Item> items = p.days().getFirst().items();

            assertThat(items.get(0).type()).isEqualTo(ItemType.MEAL);
            assertThat(items.get(0).place().id()).isNotEqualTo(0L);
            assertThat(items.get(1).place().id()).isEqualTo(4L);
            assertThat(items.get(1).travelMinutes()).isLessThanOrEqualTo(RP.mealMaxTravelMinutes());
        }

        @Test
        void expensiveMustIncludeDoesNotEmptyTheFollowingDays() {
            // Bắt buộc khu núi (vé 1,8 triệu cho 2 người) ở ngày 1; trước đây ngân sách ngày 2–3 = phần chia đều − vé
            // đã tiêu → âm → 0 điểm tham quan dù còn tiền. Giờ chia phần CÒN LẠI cho số ngày còn lại.
            Plan p = generate(request().budget(6_000_000).must(13L));

            assertThat(visitIds(p.days().getFirst())).contains(13L);
            assertThat(p.days().subList(1, 3)).allSatisfy(d -> assertThat(visitIds(d)).isNotEmpty());
            assertThat(hasWarning(p, WarningCode.DAY_UNDERFILLED)).isFalse();
            assertThat(p.totals().grandVnd()).isLessThanOrEqualTo(6_000_000);

            // 5 triệu: riêng điểm bắt buộc (vé + đường đi ~1,9 triệu) đã vượt ngân sách tham quan + dự phòng đi lại
            // (1,37 triệu) → các ngày sau không còn tiền chặng, nhưng tổng vẫn không vượt ngân sách
            Plan tight = generate(request().budget(5_000_000).must(13L));
            assertThat(visitIds(tight.days().getFirst())).contains(13L);
            assertThat(tight.totals().grandVnd()).isLessThanOrEqualTo(5_000_000);
        }

        @Test
        void restaurantsNearbyArePreferredOverBetterTierFarAway() {
            // Ngày ở TRUNG_TAM: có quán trong 20' thì không chọn quán ở NAM (~1 giờ) chỉ vì đúng hạng/chưa dùng
            Plan p = generate(request().budget(6_000_000).must(13L));
            List<Plan.Day> central = p.days().stream().filter(d -> d.zone() == Zone.TRUNG_TAM).toList();
            assertThat(central).isNotEmpty();
            for (Plan.Day d : central) {
                assertThat(d.items()).filteredOn(i -> i.type() == ItemType.MEAL && i.place() != null)
                        .allSatisfy(i -> assertThat(i.travelMinutes()).as(i.place().slug())
                                .isLessThanOrEqualTo(RP.mealMaxTravelMinutes()));
            }
        }

        @Test
        void dayWithoutCandidatesStillHasMealsAndIsFlagged() {
            List<PlaceSnapshot> noVisits = places.stream()
                    .filter(p -> p.category() == Category.FOOD || p.category() == Category.HOTEL).toList();
            Plan p = engine.generate(request().days(2).build(), noVisits);

            assertThat(p.days()).allSatisfy(d -> {
                assertThat(d.zone()).isNull();
                assertThat(d.items()).extracting(Item::type).containsExactly(ItemType.MEAL, ItemType.MEAL);
            });
            assertThat(p.warnings()).filteredOn(w -> w.code() == WarningCode.DAY_UNDERFILLED).hasSize(2);
        }

        @Test
        void fiveDayPackedTripGeneratesUnder500Ms() {
            EngineFixture.Builder b = request().days(5).budget(30_000_000).pace(Pace.PACKED).must(13L, 16L, 9L);
            for (int i = 0; i < 5; i++) {
                generate(b); // khởi động JIT
            }
            long worst = 0;
            for (int i = 0; i < 10; i++) {
                long t0 = System.nanoTime();
                generate(b);
                worst = Math.max(worst, System.nanoTime() - t0);
            }
            assertThat(worst / 1_000_000).as("ms, lần chậm nhất").isLessThan(500);
        }
    }

    @Nested
    class Invariants {

        /** Quét nhiều chuyến: thứ bắt đầu × số ngày × nhịp độ × phương tiện × mức chi tiêu. */
        private static Stream<EngineFixture.Builder> trips() {
            List<EngineFixture.Builder> out = new ArrayList<>();
            for (int dow = 0; dow < 7; dow++) {
                for (int days = 1; days <= 5; days++) {
                    for (Pace pace : Pace.values()) {
                        for (Transport t : Transport.values()) {
                            for (SpendLevel s : SpendLevel.values()) {
                                out.add(request().start(MONDAY.plusDays(dow)).days(days).pace(pace).transport(t)
                                        .spend(s).budget(4_000_000L * days).interests("thien-nhien", "van-hoa", "bien"));
                            }
                        }
                    }
                }
            }
            return out.stream();
        }

        @Test
        void everyItemRespectsOpeningHoursMealWindowsAndDayEnd() {
            trips().forEach(b -> {
                Plan p = generate(b);
                for (Plan.Day d : p.days()) {
                    String ca = "%s ngày %d".formatted(b.build(), d.dayIndex());
                    int lunch = 0;
                    int dinner = 0;
                    for (Item it : d.items()) {
                        if (it.place() != null && it.type() != ItemType.FREE) {
                            assertThat(it.place().isOpenOn(d.date().getDayOfWeek())).as(ca).isTrue();
                            assertThat(DayTimer.fits(it.place(), d.date().getDayOfWeek(), min(it.start()), min(it.end())))
                                    .as("ngoài giờ mở cửa: %s %s", it.place().slug(), ca).isTrue();
                        }
                        if (it.type() == ItemType.MEAL) {
                            var w = it.slot() == Slot.EVENING ? RP.dinner() : RP.lunch();
                            assertThat(min(it.start())).as(ca).isBetween(w.fromMinute(), w.toMinute());
                            if (it.slot() == Slot.EVENING) {
                                dinner++;
                            } else {
                                lunch++;
                            }
                        }
                        assertThat(min(it.end())).as("quá 21:00: " + ca).isLessThanOrEqualTo(RP.dayEndMinute());
                    }
                    assertThat(lunch).as(ca).isEqualTo(1);
                    assertThat(dinner).as(ca).isEqualTo(1);
                }
                assertThat(p.warnings()).extracting(Preparation.Warning::code)
                        .doesNotContain(WarningCode.OUTSIDE_OPENING_HOURS, WarningCode.DAY_OVERFILLED);
            });
        }

        @Test
        void noPlaceIsVisitedTwiceAndOverBudgetIsAlwaysFlagged() {
            trips().forEach(b -> {
                Plan p = generate(b);
                List<Long> visits = items(p, ItemType.VISIT).stream().map(i -> i.place().id()).toList();
                assertThat(new HashSet<>(visits)).as("trùng điểm: %s", b.build()).hasSameSizeAs(visits);
                assertThat(p.totals().grandVnd()).as("vượt ngân sách: %s", b.build())
                        .isLessThanOrEqualTo(b.build().budgetVnd());
                assertThat(hasWarning(p, WarningCode.OVER_BUDGET)).isFalse();
                assertThat(p.totals().grandVnd()).isEqualTo(p.totals().lodgingVnd() + p.totals().mealsVnd()
                        + p.totals().ticketsVnd() + p.totals().transportVnd() + p.totals().otherVnd());
            });
        }

        @Test
        void minimumBudgetIsEnoughForTheWholeTripWithAnyTransport() {
            // Gửi lại đúng minBudgetVnd: tổng thật (gồm tiền chặng, bữa ăn thật) không vượt ngân sách
            int checked = 0;
            for (Transport t : Transport.values()) {
                for (SpendLevel s : SpendLevel.values()) {
                    for (int days = 1; days <= 3; days++) {
                        for (int adults = 1; adults <= 10; adults += 3) {
                            for (int children : new int[] {0, 3}) {
                                EngineFixture.Builder b = request().transport(t).spend(s).days(days).adults(adults)
                                        .children(children).budget(500_000);
                                long min;
                                try {
                                    engine.prepare(b.build(), places);
                                    continue;
                                } catch (BudgetTooLowException e) {
                                    min = e.minBudgetVnd();
                                }
                                Plan p = generate(b.budget(min));
                                assertThat(p.totals().grandVnd()).as("%s %s %d ngày %d NL %d TE, min=%d",
                                        t, s, days, adults, children, min).isLessThanOrEqualTo(min);
                                checked++;
                            }
                        }
                    }
                }
            }
            assertThat(checked).isGreaterThan(100);
        }

        @Test
        void everyMustIncludeIsScheduledOrReported() {
            List<Long> visitable = places.stream()
                    .filter(p -> ItineraryEngine.VISIT_CATEGORIES.contains(p.category())).map(PlaceSnapshot::id).toList();
            for (int days = 1; days <= 3; days++) {
                for (int dow = 0; dow < 7; dow++) {
                    for (int i = 0; i < visitable.size(); i++) {
                        Long a = visitable.get(i);
                        Long b = visitable.get((i + 5) % visitable.size());
                        Plan p = generate(request().start(MONDAY.plusDays(dow)).days(days).budget(15_000_000).must(a, b));
                        Set<Long> scheduled = new HashSet<>(items(p, ItemType.VISIT).stream().map(x -> x.place().id()).toList());
                        for (Long must : List.of(a, b)) {
                            boolean reported = p.unscheduled().stream().anyMatch(u -> u.placeId() == must)
                                    && p.warnings().stream().anyMatch(w -> must.equals(w.params().get("placeId")));
                            assertThat(scheduled.contains(must) || reported)
                                    .as("điểm %d, %d ngày từ %s", must, days, MONDAY.plusDays(dow)).isTrue();
                            assertThat(scheduled.contains(must) && reported).isFalse();
                        }
                    }
                }
            }
        }
    }

    @Nested
    class MustInclude {

        @Test
        void closedOnTheOnlyDayOfItsZoneIsReportedAsPlaceClosed() {
            // Thánh địa (MY_SON) nghỉ Thứ Hai; chuyến 1 ngày Thứ Hai → zone MY_SON nhưng điểm đóng cửa
            Plan p = generate(request().start(MONDAY).days(1).must(15L));

            assertThat(p.days().getFirst().zone()).isEqualTo(Zone.MY_SON);
            assertThat(p.unscheduled()).containsExactly(new Plan.Unscheduled(15, "CLOSED"));
            assertThat(p.warnings()).extracting(Preparation.Warning::code).contains(WarningCode.PLACE_CLOSED);
        }

        @Test
        void zoneWithoutAnyDayIsReportedAsDropped() {
            Plan p = generate(request().days(1).must(13L, 16L));

            assertThat(p.unscheduled()).hasSize(1);
            Plan.Unscheduled u = p.unscheduled().getFirst();
            assertThat(u.reason()).isEqualTo("NO_DAY_FOR_ZONE");
            assertThat(p.warnings()).anySatisfy(w -> {
                assertThat(w.code()).isEqualTo(WarningCode.MUST_INCLUDE_DROPPED);
                assertThat(w.params()).containsEntry("placeId", u.placeId());
            });
        }
    }

    @Nested
    class Route {

        private final Routing routing = new Routing(RP, Transport.MOTORBIKE, 2, 2, 2);

        @Test
        void twoOptIsNeverLongerThanNearestNeighbor() {
            Random rnd = new Random(42);
            int strictlyShorter = 0;
            for (int trial = 0; trial < 300; trial++) {
                Point start = new Point(16.0 + rnd.nextDouble() * 0.2, 108.1 + rnd.nextDouble() * 0.2);
                List<Point> pts = new ArrayList<>();
                for (int i = 0; i < 2 + rnd.nextInt(8); i++) {
                    pts.add(new Point(16.0 + rnd.nextDouble() * 0.2, 108.1 + rnd.nextDouble() * 0.2));
                }
                List<Integer> nn = routing.nearestNeighbor(start, pts);
                List<Integer> opt = routing.twoOpt(start, pts, nn);
                assertThat(new HashSet<>(opt)).hasSameSizeAs(pts);
                double nnKm = routing.cycleKm(start, pts, nn);
                double optKm = routing.cycleKm(start, pts, opt);
                assertThat(optKm).isLessThanOrEqualTo(nnKm + 1e-9);
                if (optKm < nnKm - 1e-6) {
                    strictlyShorter++;
                }
            }
            assertThat(strictlyShorter).as("2-opt có cải thiện thật ở một số ca").isPositive();
        }

        @Test
        void legCostFollowsTransportTable() {
            Point a = new Point(16.0, 108.2);
            Point near = new Point(16.005, 108.2);   // ~0,56 km × 1,3
            Point far = new Point(16.05, 108.2);     // ~5,56 km × 1,3 ≈ 7,23 km
            double farKm = routing.roadKm(a, far);
            assertThat(farKm).isBetween(7.2, 7.3);

            // Xe máy: 30 km/h, 2.000đ/km/xe (làm tròn lên nghìn), 3 người lớn → 2 xe
            Routing bike = new Routing(RP, Transport.MOTORBIKE, 3, 3, 2);
            assertThat(bike.leg(a, far)).isEqualTo(new Routing.Leg((int) Math.ceil(farKm / 30 * 60), 15_000 * 2));
            // Ô tô: 14.000đ/km, tối thiểu 30.000đ/chặng, 5 người → 2 xe
            Routing car = new Routing(RP, Transport.CAR, 3, 5, 2);
            assertThat(car.leg(a, far).costVnd()).isEqualTo(102_000 * 2);
            assertThat(car.leg(a, near).costVnd()).isEqualTo(30_000 * 2);
            // Đi bộ ≤ 1,2 km miễn phí 4,5 km/h; xa hơn Grab bike 6.000đ/km (tối thiểu 15.000đ) mỗi người
            Routing walk = new Routing(RP, Transport.WALK_GRAB, 2, 3, 2);
            double nearKm = walk.roadKm(a, near);
            assertThat(walk.leg(a, near)).isEqualTo(new Routing.Leg((int) Math.ceil(nearKm / 4.5 * 60), 0));
            assertThat(walk.leg(a, far).costVnd()).isEqualTo(44_000 * 3);
            assertThat(walk.leg(a, a)).isEqualTo(Routing.Leg.NONE);
        }
    }

    @Nested
    class Recompute {

        private List<DayInput> asInput(Plan p) {
            return p.days().stream().map(d -> new DayInput(d.dayIndex(), d.items().stream()
                    .map(i -> new ItemInput(i.type(), i.slot(), i.place() == null ? null : i.place().id(), null, false,
                            i.durationMinutes(), i.title(), i.userCostVnd(), i.costPerPerson()))
                    .toList())).toList();
        }

        @Test
        void recomputingGeneratedPlanReproducesTimesAndTotals() {
            EngineFixture.Builder b = request().days(4).budget(20_000_000).must(13L);
            Plan generated = generate(b);
            Plan again = engine.recompute(b.build(), generated.hotel().place().id(), asInput(generated), places);

            assertThat(again.days()).hasSameSizeAs(generated.days());
            for (int i = 0; i < generated.days().size(); i++) {
                assertThat(again.days().get(i).items()).isEqualTo(generated.days().get(i).items());
                assertThat(again.days().get(i).returnTravelMinutes())
                        .isEqualTo(generated.days().get(i).returnTravelMinutes());
            }
            assertThat(again.totals()).isEqualTo(generated.totals());
            assertThat(again.warnings()).isEmpty();
        }

        @Test
        void keepsTheUserOrderEvenWhenItIsWorse() {
            EngineFixture.Builder b = request();
            Plan generated = generate(b);
            List<DayInput> in = new ArrayList<>(asInput(generated));
            DayInput day2 = in.get(1);
            List<ItemInput> reversed = new ArrayList<>(day2.items());
            Collections.reverse(reversed);
            in.set(1, new DayInput(2, reversed));

            Plan p = engine.recompute(b.build(), 23L, in, places);
            List<Long> expected = reversed.stream().map(ItemInput::placeId).toList();
            assertThat(p.days().get(1).items()).extracting(i -> i.place() == null ? null : i.place().id())
                    .containsExactlyElementsOf(expected);
            List<Item> items = p.days().get(1).items();
            for (int k = 1; k < items.size(); k++) {
                assertThat(items.get(k).start()).isAfterOrEqualTo(items.get(k - 1).end());
            }
        }

        @Test
        void lockedTimesFreeItemsAndWarnings() {
            EngineFixture.Builder b = request().days(1).start(MONDAY).budget(1_000_000).lodging(LodgingMode.NONE, null);
            List<ItemInput> items = List.of(
                    // Bảo tàng (08–17h) nghỉ Thứ Hai
                    new ItemInput(ItemType.VISIT, Slot.MORNING, 2L, null, false, null, null, null, false),
                    // Khoá 08:00 nhưng cầu cách bảo tàng ~0,5 km, bảo tàng xong lúc 09:30 → chồng giờ
                    new ItemInput(ItemType.VISIT, Slot.MORNING, 1L, LocalTime.of(8, 0), true, 30, null, null, false),
                    // Công viên mở 15–22h, khoá 10:30 → ngoài giờ
                    new ItemInput(ItemType.VISIT, Slot.MORNING, 4L, LocalTime.of(10, 30), true, 60, null, null, false),
                    new ItemInput(ItemType.FREE, Slot.AFTERNOON, null, null, false, 120, "Đi spa", 500_000L, true),
                    new ItemInput(ItemType.MEAL, Slot.EVENING, 17L, null, false, null, null, null, false));
            Plan p = engine.recompute(b.build(), null, List.of(new DayInput(1, items)), places);

            assertThat(p.days().getFirst().items()).extracting(Item::type).containsExactly(
                    ItemType.VISIT, ItemType.VISIT, ItemType.VISIT, ItemType.FREE, ItemType.MEAL);
            List<Item> out = p.days().getFirst().items();
            assertThat(out.get(1).start()).isEqualTo(LocalTime.of(8, 0));
            assertThat(out.get(1).startLocked()).isTrue();
            assertThat(out.get(2).start()).isEqualTo(LocalTime.of(10, 30));
            assertThat(out.get(4).start()).as("bữa tối không trước 18:00").isEqualTo(LocalTime.of(18, 0));
            assertThat(out.get(4).durationMinutes()).isEqualTo(75);
            assertThat(p.warnings()).extracting(Preparation.Warning::code).containsExactlyInAnyOrder(
                    WarningCode.PLACE_CLOSED, WarningCode.TIME_OVERLAP, WarningCode.OUTSIDE_OPENING_HOURS,
                    WarningCode.OVER_BUDGET);
            assertThat(p.totals().otherVnd()).isEqualTo(500_000L * 2);
            assertThat(p.totals().ticketsVnd()).isEqualTo(60_000L * 2 + 200_000L * 2);
            assertThat(p.totals().mealsVnd()).isEqualTo(40_000L * 2);
            assertThat(p.totals().transportVnd()).as("thuê 1 xe máy 1 ngày + xăng")
                    .isGreaterThan(150_000).isLessThan(200_000);
            assertThat(p.hotel()).isNull();
        }

        @Test
        void unlockedItemsDoNotStartBeforeTheirSlotAndUnlockedFreeTimeMoves() {
            // API.md: chỉ mục startLocked mới giữ giờ; FREE không khoá có start 15:00 vẫn được xếp lại.
            // Buổi người dùng chọn là giờ sớm nhất: chiều ≥ 12:00, tối ≥ 18:00.
            EngineFixture.Builder b = request().days(1).lodging(LodgingMode.NONE, null);
            List<ItemInput> items = List.of(
                    new ItemInput(ItemType.FREE, Slot.AFTERNOON, null, LocalTime.of(15, 0), false, 60, "Đi spa", null,
                            false),
                    new ItemInput(ItemType.VISIT, Slot.EVENING, 1L, null, false, null, null, null, false));
            Plan p = engine.recompute(b.build(), null, List.of(new DayInput(1, items)), places);

            List<Item> out = p.days().getFirst().items();
            assertThat(out.get(0).start()).isEqualTo(LocalTime.of(12, 0));
            assertThat(out.get(0).slot()).isEqualTo(Slot.AFTERNOON);
            assertThat(out.get(0).startLocked()).isFalse();
            assertThat(out.get(1).start()).isEqualTo(LocalTime.of(18, 0));
            assertThat(out.get(1).slot()).isEqualTo(Slot.EVENING);
            assertThat(p.warnings()).isEmpty();
        }

        @Test
        void unlockedVisitWaitsForOpeningTime() {
            // Công viên mở 15:00; xếp đầu ngày, không khoá giờ → chờ tới 15:00, không cảnh báo
            EngineFixture.Builder b = request().days(1).lodging(LodgingMode.NONE, null);
            List<ItemInput> items = List.of(
                    new ItemInput(ItemType.VISIT, Slot.AFTERNOON, 4L, null, false, null, null, null, false));
            Plan p = engine.recompute(b.build(), null, List.of(new DayInput(1, items)), places);

            Item park = p.days().getFirst().items().getFirst();
            assertThat(park.start()).isEqualTo(LocalTime.of(15, 0));
            assertThat(park.end()).isEqualTo(LocalTime.of(18, 0));
            assertThat(p.warnings()).isEmpty();
        }

        @Test
        void rejectsUnknownPlacesAndMismatchedDays() {
            TripInput in = request().days(2).build();
            DayInput ok = new DayInput(1, List.of());
            assertThatThrownBy(() -> engine.recompute(in, null, List.of(ok), places))
                    .isInstanceOfSatisfying(TripValidationException.class, e -> assertThat(e.field()).isEqualTo("days"));
            DayInput unknown = new DayInput(2, List.of(
                    new ItemInput(ItemType.VISIT, Slot.MORNING, 999L, null, false, null, null, null, false)));
            assertThatThrownBy(() -> engine.recompute(in, null, List.of(ok, unknown), places))
                    .isInstanceOfSatisfying(TripValidationException.class,
                            e -> assertThat(e.field()).isEqualTo("days.items.placeId"));
            DayInput freeNoTitle = new DayInput(2, List.of(
                    new ItemInput(ItemType.FREE, Slot.MORNING, null, null, false, null, " ", null, false)));
            assertThatThrownBy(() -> engine.recompute(in, null, List.of(ok, freeNoTitle), places))
                    .isInstanceOfSatisfying(TripValidationException.class,
                            e -> assertThat(e.field()).isEqualTo("days.items.title"));
            assertThatThrownBy(() -> engine.recompute(in, 2L, List.of(ok, new DayInput(2, List.of())), places))
                    .isInstanceOfSatisfying(TripValidationException.class,
                            e -> assertThat(e.field()).isEqualTo("lodging.placeId"));
        }
    }

    /** Hai mục tồn từ review D8 (BACKLOG "Để sau"). */
    @Nested
    class D8Leftovers {

        @Test
        void hotelsWithoutReviewsTieOnScoreSoCheaperWins() {
            // Không địa điểm nào có review → mọi khách sạn điểm 0. Nhà nghỉ (id 22) đổi thành hạng 2 giá 900k > 800k.
            List<PlaceSnapshot> noReviews = places.stream().map(p -> {
                List<Price> prices = p.id() == 22 ? List.of(new Price(PriceType.ROOM_PER_NIGHT, 900_000, 900_000)) : p.prices();
                int level = p.id() == 22 ? 2 : p.priceLevel();
                return new PlaceSnapshot(p.id(), p.slug(), p.name(), p.category(), p.zone(), p.lat(), p.lng(),
                        p.avgVisitMinutes(), level, 0, 0, p.indoor(), p.tags(), prices, p.hours());
            }).toList();
            Preparation prep = engine.prepare(request().build(), noReviews);
            assertThat(prep.hotel().place().id()).as("trước đây hoà điểm → id nhỏ nhất (22)").isEqualTo(23);
        }

        @Test
        void extraDayGoesToZoneWithBestRemainingCandidates() {
            // TRUNG_TAM: 4 × 1,0 rồi 4 × 0,6; NAM: 8 × 0,9. Ngày 1 TRUNG_TAM (4,0), ngày 2 NAM (3,6).
            // Ngày 3: phần còn lại TRUNG_TAM 4 × 0,6 = 2,4 < NAM 4 × 0,9 = 3,6 → NAM (trước đây so 4,0 với 3,6 → TRUNG_TAM).
            List<ScoredCandidate> cands = new ArrayList<>();
            long id = 1;
            for (double s : new double[] {1, 1, 1, 1, 0.6, 0.6, 0.6, 0.6}) {
                cands.add(candidate(id++, Zone.TRUNG_TAM, s));
            }
            for (int i = 0; i < 8; i++) {
                cands.add(candidate(id++, Zone.NAM, 0.9));
            }
            cands.sort(java.util.Comparator.comparingDouble(ScoredCandidate::score).reversed()
                    .thenComparingLong(c -> c.place().id()));
            assertThat(engine.assignZones(request().days(3).build(), cands))
                    .containsExactly(Zone.TRUNG_TAM, Zone.NAM, Zone.NAM);
        }

        private ScoredCandidate candidate(long id, Zone zone, double score) {
            PlaceSnapshot p = new PlaceSnapshot(id, "p" + id, "p" + id, Category.ATTRACTION, zone, 16, 108.2, 60, 1,
                    0, 0, false, Set.of(), List.of(), List.of());
            return new ScoredCandidate(p, score, 0, 0, false);
        }
    }
}
