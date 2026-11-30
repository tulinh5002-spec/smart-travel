package vn.smarttravel.itinerary.engine;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import vn.smarttravel.itinerary.engine.EngineTypes.ItemType;
import vn.smarttravel.itinerary.engine.EngineTypes.Slot;
import vn.smarttravel.itinerary.engine.EngineTypes.Zone;
import vn.smarttravel.itinerary.engine.Preparation.HotelChoice;
import vn.smarttravel.itinerary.engine.Preparation.Warning;

/**
 * Kết quả engine (bước 6–10 hoặc recompute), tầng web (D10) ánh xạ sang {@code TripPlan} của API.md.
 * Mọi con số (giờ, tiền, phút di chuyển) do Java tính hoặc do người dùng nhập.
 */
public record Plan(
        HotelChoice hotel,
        List<Day> days,
        Totals totals,
        long budgetVnd,
        List<Warning> warnings,
        List<Unscheduled> unscheduled) {

    public Plan {
        days = List.copyOf(days);
        warnings = List.copyOf(warnings);
        unscheduled = List.copyOf(unscheduled);
    }

    /** {@code zone} null khi không có ứng viên nào cho ngày đó (hoặc recompute). {@code returnTravelMinutes}: chặng về khách sạn. */
    public record Day(int dayIndex, LocalDate date, Zone zone, List<Item> items, int returnTravelMinutes) {
        public Day {
            items = List.copyOf(items);
        }
    }

    /**
     * Một mục trong ngày. {@code place} null với FREE (và MEAL khi không có quán nào).
     * {@code travelMinutes} = di chuyển từ mục trước (hoặc khách sạn) tới mục này;
     * MEAL ăn ngay trong điểm tham quan dài (vd khu du lịch cả ngày) có {@code place} = điểm đó và travel 0.
     */
    public record Item(
            ItemType type,
            Slot slot,
            PlaceSnapshot place,
            String title,
            LocalTime start,
            LocalTime end,
            boolean startLocked,
            int durationMinutes,
            int travelMinutes,
            long estCostVnd,
            Long userCostVnd,
            boolean costPerPerson) {
    }

    public record Totals(long lodgingVnd, long mealsVnd, long ticketsVnd, long transportVnd, long otherVnd) {
        public long grandVnd() {
            return lodgingVnd + mealsVnd + ticketsVnd + transportVnd + otherVnd;
        }
    }

    /** Điểm bắt buộc không xếp được: {@code reason} = {@code NO_DAY_FOR_ZONE | CLOSED | NO_TIME}. */
    public record Unscheduled(long placeId, String reason) {
    }

    /** Đầu vào recompute: các mục của một ngày theo đúng thứ tự người dùng xếp. */
    public record DayInput(int dayIndex, List<ItemInput> items) {
        public DayInput {
            items = List.copyOf(items);
        }
    }

    /**
     * Mục do người dùng xếp. {@code start} chỉ dùng khi {@code startLocked}; {@code durationMinutes} null → mặc định
     * (VISIT: thời gian tham quan trung bình, MEAL: thời lượng bữa theo buổi, FREE: 60 phút).
     */
    public record ItemInput(
            ItemType type,
            Slot slot,
            Long placeId,
            LocalTime start,
            boolean startLocked,
            Integer durationMinutes,
            String title,
            Long userCostVnd,
            boolean costPerPerson) {
    }
}
