package vn.smarttravel.itinerary.engine;

import java.util.List;
import java.util.Map;

import vn.smarttravel.itinerary.engine.EngineTypes.WarningCode;
import vn.smarttravel.itinerary.engine.EngineTypes.Zone;

/**
 * Kết quả bước 1–5 của engine (TECH 7.1): số phòng/đêm, khách sạn, chi phí cố định,
 * ngân sách tham quan, ứng viên đã chấm điểm và zone của từng ngày. Bước 6–10 (D9) dùng tiếp.
 */
public record Preparation(
        int rooms,
        int nights,
        HotelChoice hotel,
        FixedCosts fixed,
        long budgetVisitVnd,
        double lambda,
        List<ScoredCandidate> candidates,
        List<Zone> dayZones,
        List<Warning> warnings) {

    public Preparation {
        candidates = List.copyOf(candidates);
        dayZones = List.copyOf(dayZones);
        warnings = List.copyOf(warnings);
    }

    /** {@code hotel} null khi đi 1 ngày, lodging NONE, hoặc AUTO mà không có khách sạn nào có giá phòng. */
    public record HotelChoice(PlaceSnapshot place, long pricePerNightVnd, long costVnd) {
    }

    /**
     * Chi phí cố định (bước 3); {@code mealPerPersonVnd} = trung vị giá một bữa / người.
     * {@code transportVnd} = dự phòng tiền chặng (xăng/Grab/ô tô) cho {@code dailyTransportKm} km mỗi ngày;
     * bước 6–9 tiêu khoản này cùng ngân sách tham quan.
     */
    public record FixedCosts(long lodgingVnd, long mealsVnd, long vehicleRentalVnd, long transportVnd,
                             long mealPerPersonVnd) {
        public long totalVnd() {
            return lodgingVnd + mealsVnd + vehicleRentalVnd + transportVnd;
        }
    }

    /**
     * Ứng viên tham quan (bước 4). {@code costVnd} = chi phí cả nhóm tại điểm này.
     * Danh sách sắp theo {@code score} giảm dần, hoà thì id tăng dần.
     */
    public record ScoredCandidate(PlaceSnapshot place, double score, long costVnd, double costNorm,
                                  boolean mustInclude) {
    }

    public record Warning(WarningCode code, Map<String, Object> params) {
        public Warning {
            params = Map.copyOf(params);
        }
    }
}
