package vn.smarttravel.itinerary.engine;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

import vn.smarttravel.itinerary.engine.EngineTypes.Pace;
import vn.smarttravel.itinerary.engine.EngineTypes.SpendLevel;

/**
 * Tham số engine (docs/PARAMS.md, bảng "Tham số lộ trình" và "Mức chi tiêu").
 * D10 sẽ nạp từ {@code app.itinerary.*}; test dùng {@link #defaults()}.
 */
public record EngineParams(
        Map<Pace, PaceParams> pace,
        Map<SpendLevel, SpendTier> spendTiers,
        double hotelBudgetShare,
        double reserveShare,
        int adultsPerRoom,
        int adultsPerMotorbike,
        long motorbikeRentalPerDayVnd,
        int mealsPerDay,
        long fallbackMealVnd,
        double weightPref,
        double weightRating,
        double weightPop,
        double weightFit,
        double lambda,
        double lambdaLowBudget,
        long lowVisitBudgetPerPersonDayVnd,
        double bayesC,
        double fitShareOfDay,
        double fitPenalty,
        int zoneTopN,
        long minVisitBudgetPerDayVnd,
        RouteParams route) {

    public EngineParams {
        pace = Map.copyOf(pace);
        spendTiers = Map.copyOf(spendTiers);
        Objects.requireNonNull(route, "route");
    }

    /**
     * Tham số bước 6–10 (PARAMS "Tham số lộ trình"): khung giờ, bữa ăn, di chuyển, sửa lỗi.
     * Giờ tính bằng phút từ 00:00.
     */
    public record RouteParams(
            int dayStartMinute,
            int dayEndMinute,
            MealWindow lunch,
            MealWindow dinner,
            double detourFactor,
            double motorbikeKmh,
            long motorbikeFuelPerKmVnd,
            double carKmh,
            long carPerKmVnd,
            long carMinPerLegVnd,
            int carSeats,
            double walkKmh,
            double walkMaxKm,
            double grabBikeKmh,
            long grabBikePerKmVnd,
            long grabBikeMinPerLegVnd,
            double sameCategoryPenalty,
            int maxRepairRounds,
            int fillFreeMinutes,
            int mealInsideMinVisitMinutes,
            double minVisitShare,
            double dailyTransportKm,
            int mealMaxTravelMinutes) {
    }

    /** Khung giờ bữa ăn: bắt đầu sớm nhất, bắt đầu muộn nhất, thời lượng (phút). */
    public record MealWindow(int fromMinute, int toMinute, int durationMinutes) {
    }

    /** Số giờ tham quan và phút đệm mỗi điểm theo nhịp độ. */
    public record PaceParams(int visitHours, int bufferMinutes) {
    }

    /** Khoảng {@code price_level} (1–4, gồm cả hai đầu) của khách sạn và quán ăn theo mức chi tiêu. */
    public record SpendTier(int hotelMinLevel, int hotelMaxLevel, int foodMinLevel, int foodMaxLevel) {
    }

    public static EngineParams defaults() {
        Map<Pace, PaceParams> pace = new EnumMap<>(Pace.class);
        pace.put(Pace.RELAXED, new PaceParams(5, 20));
        pace.put(Pace.NORMAL, new PaceParams(7, 15));
        pace.put(Pace.PACKED, new PaceParams(9, 10));

        Map<SpendLevel, SpendTier> tiers = new EnumMap<>(SpendLevel.class);
        tiers.put(SpendLevel.SAVING, new SpendTier(1, 2, 1, 1));
        tiers.put(SpendLevel.STANDARD, new SpendTier(2, 3, 1, 2));
        tiers.put(SpendLevel.PREMIUM, new SpendTier(3, 4, 2, 4));

        return new EngineParams(pace, tiers,
                0.40, 0.10,
                2, 2, 150_000L,
                2, 50_000L,
                0.45, 0.25, 0.15, 0.15,
                0.2, 0.5, 300_000L,
                5.0,
                0.40, 0.5,
                4,
                200_000L,
                new RouteParams(
                        8 * 60, 21 * 60,
                        new MealWindow(11 * 60 + 30, 13 * 60 + 30, 60),
                        new MealWindow(18 * 60, 20 * 60, 75),
                        1.3,
                        30, 2_000L,
                        30, 14_000L, 30_000L, 4,
                        4.5, 1.2,
                        30, 6_000L, 15_000L,
                        0.8, 10, 90, 240, 0.75,
                        30, 20));
    }
}
