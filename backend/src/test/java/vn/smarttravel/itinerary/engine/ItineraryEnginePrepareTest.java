package vn.smarttravel.itinerary.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static vn.smarttravel.itinerary.engine.EngineFixture.MONDAY;
import static vn.smarttravel.itinerary.engine.EngineFixture.TUESDAY;
import static vn.smarttravel.itinerary.engine.EngineFixture.request;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.Set;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import vn.smarttravel.itinerary.engine.EngineExceptions.BudgetTooLowException;
import vn.smarttravel.itinerary.engine.EngineExceptions.TripValidationException;
import vn.smarttravel.itinerary.engine.EngineTypes.Category;
import vn.smarttravel.itinerary.engine.EngineTypes.LodgingMode;
import vn.smarttravel.itinerary.engine.EngineTypes.PriceType;
import vn.smarttravel.itinerary.engine.EngineTypes.SpendLevel;
import vn.smarttravel.itinerary.engine.EngineTypes.Transport;
import vn.smarttravel.itinerary.engine.EngineTypes.WarningCode;
import vn.smarttravel.itinerary.engine.EngineTypes.Zone;
import vn.smarttravel.itinerary.engine.PlaceSnapshot.Price;
import vn.smarttravel.itinerary.engine.Preparation.ScoredCandidate;

class ItineraryEnginePrepareTest {

    private final ItineraryEngine engine = new ItineraryEngine(EngineParams.defaults());
    private final List<PlaceSnapshot> places = EngineFixture.places();

    private Preparation prepare(EngineFixture.Builder b) {
        return engine.prepare(b.build(), places);
    }

    @Nested
    class Costs {

        @Test
        void fixedCostsAndVisitBudgetForStandardTrip() {
            Preparation p = prepare(request());

            assertThat(p.nights()).isEqualTo(2);
            assertThat(p.rooms()).isEqualTo(1);
            assertThat(p.hotel().place().id()).isEqualTo(23);
            assertThat(p.fixed().lodgingVnd()).isEqualTo(1_600_000);       // 800k × 1 phòng × 2 đêm
            assertThat(p.fixed().mealPerPersonVnd()).isEqualTo(90_000);    // trung vị 40k,60k,120k,150k
            assertThat(p.fixed().mealsVnd()).isEqualTo(1_080_000);         // 2 bữa × 3 ngày × 2 người × 90k
            assertThat(p.fixed().vehicleRentalVnd()).isEqualTo(450_000);   // 1 xe × 3 ngày × 150k
            assertThat(p.fixed().transportVnd()).isEqualTo(180_000);       // 30 km × 2.000đ × 1 xe × 3 ngày
            assertThat(p.fixed().totalVnd()).isEqualTo(3_310_000);
            assertThat(p.budgetVisitVnd()).isEqualTo(9_000_000 - 3_310_000);
            assertThat(p.lambda()).isEqualTo(0.2);
            assertThat(p.warnings()).isEmpty();
        }

        @Test
        void mealPriceFollowsSpendLevel() {
            assertThat(prepare(request().spend(SpendLevel.SAVING)).fixed().mealPerPersonVnd()).isEqualTo(50_000);
            assertThat(prepare(request().spend(SpendLevel.PREMIUM).budget(30_000_000)).fixed().mealPerPersonVnd())
                    .isEqualTo(150_000);
        }

        @Test
        void mealPriceFallsBackWhenNoFoodHasPrice() {
            List<PlaceSnapshot> noFood = places.stream().filter(p -> p.category() != Category.FOOD).toList();
            Preparation p = engine.prepare(request().build(), noFood);
            assertThat(p.fixed().mealPerPersonVnd()).isEqualTo(EngineParams.defaults().fallbackMealVnd());
        }

        @Test
        void vehicleRentalOnlyForMotorbikeAndOneBikePerTwoAdults() {
            assertThat(prepare(request().transport(Transport.CAR)).fixed().vehicleRentalVnd()).isZero();
            assertThat(prepare(request().transport(Transport.WALK_GRAB)).fixed().vehicleRentalVnd()).isZero();
            assertThat(prepare(request().adults(3).children(2).budget(20_000_000)).fixed().vehicleRentalVnd())
                    .isEqualTo(2 * 3 * 150_000);
        }

        @Test
        void budgetTooLowReportsMinimumThatActuallyWorks() {
            assertThatThrownBy(() -> prepare(request().budget(2_000_000)))
                    .isInstanceOfSatisfying(BudgetTooLowException.class,
                            // (cố định 2.510.000 (gồm dự phòng di chuyển 180.000) + 200.000 × 3) / 0,9
                            // = 3.455.556 > khách sạn 800.000 / 0,4 → làm tròn lên nghìn
                            e -> assertThat(e.minBudgetVnd()).isEqualTo(3_456_000));

            Preparation atMin = prepare(request().budget(3_456_000));
            assertThat(atMin.hotel().place().id()).isEqualTo(22);
            assertThat(atMin.warnings()).isEmpty();
            assertThat(atMin.budgetVisitVnd()).isEqualTo(600_400);
            assertThat(atMin.lambda()).as("ngân sách tham quan < 300k/người/ngày").isEqualTo(0.5);
        }

        @Test
        void reportedMinimumBudgetIsAlwaysEnough() {
            // Gửi lại đúng minBudgetVnd phải "sạch": không lỗi, tham quan ≥ 200.000/ngày, không NO_HOTEL_IN_BUDGET.
            // min − 1000 thì không sạch (mức tối thiểu sát). Quét cả khách sạn tự chọn lẫn chỉ định.
            int tooLow = 0;
            for (Long chosenHotel : new Long[] {null, 22L}) {
                for (SpendLevel spend : SpendLevel.values()) {
                    for (int days = 1; days <= 5; days++) {
                        for (int adults = 1; adults <= 10; adults++) {
                            for (int children = 0; children <= 10; children++) {
                                for (Transport t : Transport.values()) {
                                    EngineFixture.Builder b = request().spend(spend).days(days).adults(adults)
                                            .children(children).transport(t).budget(500_000)
                                            .lodging(chosenHotel == null ? LodgingMode.AUTO : LodgingMode.PLACE,
                                                    chosenHotel);
                                    long min;
                                    try {
                                        prepare(b);
                                        continue;
                                    } catch (BudgetTooLowException e) {
                                        min = e.minBudgetVnd();
                                    }
                                    tooLow++;
                                    String ca = "%s %s %d ngày %d NL %d TE %s, min=%d".formatted(
                                            chosenHotel, spend, days, adults, children, t, min);
                                    assertThat(isClean(b.budget(min), days)).as(ca).isTrue();
                                    assertThat(isClean(b.budget(min - 1000), days)).as("min − 1000: " + ca).isFalse();
                                }
                            }
                        }
                    }
                }
            }
            assertThat(tooLow).as("quét phải có ca ngân sách thấp").isGreaterThan(2000);
        }

        private boolean isClean(EngineFixture.Builder b, int days) {
            try {
                Preparation p = prepare(b);
                return p.budgetVisitVnd() >= 200_000L * days
                        && p.warnings().stream().noneMatch(w -> w.code() == WarningCode.NO_HOTEL_IN_BUDGET);
            } catch (BudgetTooLowException e) {
                return false;
            }
        }

        @Test
        void visitCostUsesChildTicketOrAdultTicketOrDrinkPrice() {
            Preparation p = prepare(request().adults(2).children(1).budget(20_000_000));
            assertThat(cost(p, 2)).isEqualTo(2 * 60_000 + 30_000);   // có vé trẻ em
            assertThat(cost(p, 9)).isEqualTo(3 * 120_000);           // thiếu vé trẻ em → vé người lớn
            assertThat(cost(p, 6)).isEqualTo(3 * 60_000);            // cà phê: giá / người
            assertThat(cost(p, 1)).isZero();                         // miễn phí
        }

        private long cost(Preparation p, long id) {
            return p.candidates().stream().filter(c -> c.place().id() == id).findFirst().orElseThrow().costVnd();
        }
    }

    @Nested
    class Hotel {

        @Test
        void oneDayTripNeedsNoHotelEvenWhenOneIsChosen() {
            Preparation p = prepare(request().days(1).lodging(LodgingMode.PLACE, 25L));
            assertThat(p.nights()).isZero();
            assertThat(p.hotel()).isNull();
            assertThat(p.fixed().lodgingVnd()).isZero();
        }

        @Test
        void lodgingNoneHasNoHotel() {
            Preparation p = prepare(request().lodging(LodgingMode.NONE, null));
            assertThat(p.hotel()).isNull();
            assertThat(p.fixed().lodgingVnd()).isZero();
        }

        @Test
        void chosenHotelUsesMaxPriceAndRoomsForAdults() {
            Preparation p = prepare(request().adults(3).children(2).budget(20_000_000).lodging(LodgingMode.PLACE, 23L));
            assertThat(p.rooms()).isEqualTo(2);
            assertThat(p.hotel().place().id()).isEqualTo(23);
            assertThat(p.fixed().lodgingVnd()).isEqualTo(800_000L * 2 * 2);
        }

        @Test
        void autoPicksBestRatingPerPriceInTierAndOnlyInCentralOrSouthZones() {
            // PREMIUM: hạng 3–4. Khách sạn 26 (BA_NA) điểm cao nhất nhưng không thuộc TRUNG_TAM/NAM.
            Preparation p = prepare(request().spend(SpendLevel.PREMIUM).budget(30_000_000));
            assertThat(p.hotel().place().id()).isEqualTo(25);

            Preparation saving = prepare(request().spend(SpendLevel.SAVING).budget(20_000_000));
            assertThat(saving.hotel().place().priceLevel()).isBetween(1, 2);
            assertThat(saving.hotel().place().id()).isEqualTo(23);
        }

        @Test
        void autoFallsBackToOtherTierWithinBudgetWithoutWarning() {
            // trần = min(40% = 1,6 triệu, 3,6 triệu − bữa 1,2 triệu − dự phòng ô tô 840.000 − tham quan 400.000
            // = 1.160.000); hạng 3–4 (2 triệu, 4 triệu) không vừa → xét mọi hạng
            Preparation p = prepare(request().spend(SpendLevel.PREMIUM).days(2).transport(Transport.CAR)
                    .budget(4_000_000));
            assertThat(p.hotel().place().id()).isEqualTo(23);
            assertThat(p.hotel().costVnd()).isLessThanOrEqualTo(1_160_000);
            assertThat(p.warnings()).isEmpty();
        }

        @Test
        void autoWarnsAndTakesCheapestWhenNothingFitsCap() {
            // trần = min(40% = 800.000, 1,8 triệu − bữa 360.000 − dự phòng ô tô 840.000 − tham quan 2 × 200.000
            // = 200.000) < 400.000
            Preparation p = prepare(request().days(2).adults(1).transport(Transport.CAR).budget(2_000_000));
            assertThat(p.hotel().place().id()).isEqualTo(22);
            assertThat(p.warnings()).singleElement().satisfies(w -> {
                assertThat(w.code()).isEqualTo(WarningCode.NO_HOTEL_IN_BUDGET);
                assertThat(w.params()).containsEntry("capVnd", 200_000L).containsEntry("hotelCostVnd", 400_000L);
            });
        }

        @Test
        void autoCapLeavesRoomForMealsVehicleAndMinimumVisits() {
            // 40% = 3.120.000 vừa khách sạn 24 (2 triệu), nhưng 8 người × 2 bữa × 2 ngày × 150k = 4,8 triệu và
            // dự phòng 2 ô tô × 420.000 × 2 ngày = 1.680.000 → trần = 7.020.000 − 4.800.000 − 1.680.000 − 400.000
            // = 140.000 → không khách sạn nào vừa, lấy rẻ nhất
            Preparation p = prepare(request().spend(SpendLevel.PREMIUM).adults(2).children(6).days(2)
                    .transport(Transport.CAR).budget(7_800_000));
            assertThat(p.hotel().place().id()).isEqualTo(22);
            assertThat(p.budgetVisitVnd()).isGreaterThanOrEqualTo(0);
            assertThat(p.warnings()).singleElement().satisfies(
                    w -> assertThat(w.params()).containsEntry("capVnd", 140_000L));
        }

        @Test
        void autoWithoutAnyPricedHotelWarnsAndHasNoLodging() {
            List<PlaceSnapshot> noHotel = places.stream().filter(p -> p.category() != Category.HOTEL).toList();
            Preparation p = engine.prepare(request().build(), noHotel);
            assertThat(p.hotel()).isNull();
            assertThat(p.fixed().lodgingVnd()).isZero();
            assertThat(p.warnings()).extracting(Preparation.Warning::code).containsExactly(WarningCode.NO_HOTEL_IN_BUDGET);
        }

        @Test
        void chosenPlaceMustBeHotelWithRoomPrice() {
            assertThatThrownBy(() -> prepare(request().lodging(LodgingMode.PLACE, 1L)))
                    .isInstanceOfSatisfying(TripValidationException.class,
                            e -> assertThat(e.field()).isEqualTo("lodging.placeId"));
            assertThatThrownBy(() -> prepare(request().lodging(LodgingMode.PLACE, null)))
                    .isInstanceOf(TripValidationException.class);
        }
    }

    @Nested
    class Candidates {

        @Test
        void onlyVisitCategoriesAndNotExcluded() {
            Preparation p = prepare(request().exclude(7L, 9L));
            assertThat(p.candidates()).extracting(c -> c.place().category())
                    .doesNotContain(Category.FOOD, Category.HOTEL);
            assertThat(p.candidates()).extracting(c -> c.place().id()).doesNotContain(7L, 9L).hasSize(14);
        }

        @Test
        void sortedByScoreThenIdAndMustIncludeFlagged() {
            Preparation p = prepare(request().must(15L));
            List<ScoredCandidate> c = p.candidates();
            for (int i = 1; i < c.size(); i++) {
                ScoredCandidate a = c.get(i - 1);
                ScoredCandidate b = c.get(i);
                assertThat(a.score() > b.score() || (a.score() == b.score() && a.place().id() < b.place().id()))
                        .as("thứ tự tại %d", i).isTrue();
            }
            assertThat(c).filteredOn(ScoredCandidate::mustInclude).extracting(x -> x.place().id()).containsExactly(15L);
        }

        /** m = rating trung bình 26 địa điểm fixture (đều có review); review nhiều nhất trong ứng viên = 500 (id 13). */
        private static final double M = 115.0 / 26;

        @Test
        void scoreMatchesFormulaWithNormalLambdaAndFullFit() {
            // Mặc định: sở thích lich-su + thien-nhien, Vừa (7h → Fit khi ≤ 168'), budgetVisit 5.690.000 / 3 ngày
            ScoredCandidate c = candidate(prepare(request()), 2); // bảo tàng: lich-su, 90', 40 review 4.3, vé 60k
            double bayes = (5 * M + 40 * 4.3) / (5 + 40);
            double pop = Math.log(41) / Math.log(501);
            double costNorm = 120_000 / (5_690_000 / 3.0);
            double expected = 0.45 * 0.5 + 0.25 * bayes / 5 + 0.15 * pop + 0.15 * 1.0 - 0.2 * costNorm;
            assertThat(c.costNorm()).isCloseTo(costNorm, within(1e-12));
            assertThat(c.score()).isCloseTo(expected, within(1e-12));
            assertThat(c.score()).isCloseTo(0.667634, within(1e-6));
        }

        @Test
        void scoreMatchesFormulaWithLowBudgetLambdaAndHalfFit() {
            // Ngân sách 3.189.000: budgetVisit 360.100 → 60.017đ/người/ngày < 300k → λ = 0,5
            Preparation p = prepare(request().budget(3_189_000));
            assertThat(p.budgetVisitVnd()).isEqualTo(360_100);
            ScoredCandidate c = candidate(p, 13); // khu núi: thien-nhien, 480' > 168', 500 review 4.5, vé 900k
            double bayes = (5 * M + 500 * 4.5) / (5 + 500);
            double costNorm = 1_800_000 / (360_100 / 3.0);
            double expected = 0.45 * 0.5 + 0.25 * bayes / 5 + 0.15 * 1.0 + 0.15 * 0.5 - 0.5 * costNorm;
            assertThat(c.costNorm()).isCloseTo(costNorm, within(1e-12));
            assertThat(c.score()).isCloseTo(expected, within(1e-12));
        }

        @Test
        void fitThresholdIsFortyPercentOfPaceVisitHours() {
            // Phố cổ 180': Vừa (7h) → 0,4 × 420 = 168 < 180 → Fit 0,5; Dày (9h) → 216 ≥ 180 → Fit 1
            double normal = candidate(prepare(request()), 9).score();
            double packed = candidate(prepare(request().pace(EngineTypes.Pace.PACKED)), 9).score();
            assertThat(packed - normal).isCloseTo(0.15 * 0.5, within(1e-3)); // budgetVisit hai ca bằng nhau
        }

        @Test
        void popularityIsRelativeToCandidatesOnly() {
            // Thêm quán ăn 1000 review (không phải ứng viên, không có giá, rating = m nên không đổi m):
            // Pop vẫn so với 500 review của ứng viên đông nhất
            List<PlaceSnapshot> withBusyFood = new ArrayList<>(places);
            withBusyFood.add(new PlaceSnapshot(99, "quan-dong", "quan-dong", Category.FOOD, Zone.TRUNG_TAM,
                    16.0, 108.2, 45, 1, M, 1000, true, Set.of(), List.of(), List.of()));
            ScoredCandidate base = candidate(prepare(request()), 2);
            ScoredCandidate c = candidate(engine.prepare(request().build(), withBusyFood), 2);
            assertThat(c.score()).isCloseTo(base.score(), within(1e-9));
        }

        private ScoredCandidate candidate(Preparation p, long id) {
            return p.candidates().stream().filter(c -> c.place().id() == id).findFirst().orElseThrow();
        }

        @Test
        void interestsRaiseScore() {
            double withHistory = score(prepare(request().interests("lich-su")), 2);
            double withBeach = score(prepare(request().interests("bien")), 2);
            assertThat(withHistory).isGreaterThan(withBeach);
        }

        @Test
        void inputOrderDoesNotChangeResult() {
            Preparation a = prepare(request().must(15L));
            List<PlaceSnapshot> shuffled = new ArrayList<>(places);
            Collections.shuffle(shuffled, new Random(42));
            Preparation b = engine.prepare(request().must(15L).build(), shuffled);
            assertThat(b).isEqualTo(a);
            assertThat(prepare(request().must(15L))).isEqualTo(a);
        }

        private double score(Preparation p, long id) {
            return p.candidates().stream().filter(c -> c.place().id() == id).findFirst().orElseThrow().score();
        }
    }

    @Nested
    class Zones {

        @Test
        void zoneWithStrongerTopFourBeatsZoneWithOneStar() {
            List<PlaceSnapshot> list = List.of(
                    place(1, Zone.NAM, 5.0, 1000, Set.of("bien")),
                    place(2, Zone.TRUNG_TAM, 4.0, 10, Set.of("bien")),
                    place(3, Zone.TRUNG_TAM, 4.0, 10, Set.of("bien")),
                    place(4, Zone.TRUNG_TAM, 4.0, 10, Set.of("bien")),
                    place(5, Zone.TRUNG_TAM, 4.0, 10, Set.of("bien")));
            Preparation p = engine.prepare(request().interests("bien").days(2).lodging(LodgingMode.NONE, null).build(), list);
            assertThat(p.dayZones()).containsExactly(Zone.TRUNG_TAM, Zone.NAM);
        }

        @Test
        void zonesOrderedByTopFourScoreSum() {
            Preparation p = prepare(request().days(5).budget(30_000_000));
            assertThat(p.dayZones()).hasSize(5).doesNotHaveDuplicates();
            List<Double> sums = p.dayZones().stream().map(z -> p.candidates().stream()
                    .filter(c -> c.place().zone() == z).limit(4).mapToDouble(ScoredCandidate::score).sum()).toList();
            for (int i = 1; i < sums.size(); i++) {
                assertThat(sums.get(i - 1)).isGreaterThanOrEqualTo(sums.get(i));
            }
        }

        @Test
        void mustIncludeZoneComesFirst() {
            Preparation p = prepare(request().start(TUESDAY).must(15L));
            assertThat(p.dayZones().getFirst()).isEqualTo(Zone.MY_SON);
        }

        @Test
        void dayFallingOnZoneClosingDayIsSwapped() {
            // MY_SON (bắt buộc) đóng cửa Thứ Hai → đổi với ngày Thứ Ba
            Preparation p = prepare(request().start(MONDAY).days(2).must(15L));
            assertThat(p.dayZones().get(0)).isNotEqualTo(Zone.MY_SON);
            assertThat(p.dayZones().get(1)).isEqualTo(Zone.MY_SON);
        }

        @Test
        void moreDaysThanZonesRepeatsZoneWithMostCandidatesLeft() {
            // TRUNG_TAM 7 ứng viên, NAM 5; mỗi ngày coi như dùng 4 → ngày 3: TRUNG_TAM còn 3, NAM còn 1;
            // ngày 4: TRUNG_TAM còn -1, NAM còn 1
            Preparation p = prepare(request().days(4).exclude(13L, 14L, 15L, 16L));
            assertThat(p.dayZones()).hasSize(4);
            assertThat(p.dayZones().subList(0, 2)).containsExactlyInAnyOrder(Zone.TRUNG_TAM, Zone.NAM);
            assertThat(p.dayZones().subList(2, 4)).containsExactly(Zone.TRUNG_TAM, Zone.NAM);
        }

        @Test
        void repeatPrefersHighestRealScoreAmongZonesWithEnoughCandidates() {
            // A (TRUNG_TAM) 8 điểm rating thấp, B (NAM) 8 điểm rating cao, C (MY_SON) 1 điểm bắt buộc
            List<PlaceSnapshot> list = new ArrayList<>();
            for (int i = 1; i <= 8; i++) {
                list.add(place(i, Zone.TRUNG_TAM, 3.0, 5, Set.of("bien")));
                list.add(place(10 + i, Zone.NAM, 5.0, 500, Set.of("bien")));
            }
            list.add(place(30, Zone.MY_SON, 4.0, 10, Set.of()));
            Preparation p = engine.prepare(request().interests("bien").days(4).must(30L)
                    .lodging(LodgingMode.NONE, null).build(), list);
            assertThat(p.dayZones()).containsExactly(Zone.MY_SON, Zone.NAM, Zone.TRUNG_TAM, Zone.NAM);
        }

        @Test
        void mustIncludeZoneWithOneCandidateIsNotRepeated() {
            Preparation p = prepare(request().days(4).must(15L).exclude(13L, 14L, 16L));
            assertThat(p.dayZones().getFirst()).isEqualTo(Zone.MY_SON);
            assertThat(p.dayZones().subList(1, 4)).doesNotContain(Zone.MY_SON);
        }
    }

    @Nested
    class Validation {

        @Test
        void rejectsOutOfRangeInput() {
            assertField(request().days(6), "days");
            assertField(request().days(0), "days");
            assertField(request().adults(0), "adults");
            assertField(request().children(11), "children");
            assertField(request().budget(499_999), "budgetVnd");
            assertField(request().interests(), "interests");
            assertField(request().interests("a", "b", "c", "d", "e", "f"), "interests");
            assertField(request().must(1L, 2L, 3L, 4L, 5L, 6L), "mustInclude");
        }

        @Test
        void rejectsInvalidMustInclude() {
            assertField(request().must(17L), "mustInclude");     // quán ăn
            assertField(request().must(999L), "mustInclude");    // không tồn tại
            assertField(request().must(1L, 1L), "mustInclude");  // trùng
            assertField(request().must(1L).exclude(1L), "exclude");
        }

        private void assertField(EngineFixture.Builder b, String field) {
            assertThatThrownBy(() -> prepare(b))
                    .isInstanceOfSatisfying(TripValidationException.class, e -> assertThat(e.field()).isEqualTo(field));
        }
    }

    private static PlaceSnapshot place(long id, Zone zone, double rating, int reviews, Set<String> tags) {
        return new PlaceSnapshot(id, "p" + id, "p" + id, Category.ATTRACTION, zone, 16.0, 108.2, 60, 1,
                rating, reviews, false, tags, List.of(new Price(PriceType.TICKET_ADULT, 0, 0)), List.of());
    }
}
