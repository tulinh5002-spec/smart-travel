package vn.smarttravel.itinerary.engine;

/**
 * Các enum dùng riêng trong engine lộ trình (không phụ thuộc Spring hay JPA).
 * Tên hằng trùng với giá trị trong DB/API để ánh xạ trực tiếp bằng {@code valueOf}.
 */
public final class EngineTypes {

    private EngineTypes() {
    }

    public enum Category { ATTRACTION, FOOD, CAFE, HOTEL, ACTIVITY, SHOPPING }

    public enum PriceType { TICKET_ADULT, TICKET_CHILD, MEAL_PER_PERSON, ROOM_PER_NIGHT, SERVICE }

    /** Thứ tự khai báo dùng để hoà điểm khi sắp zone (tất định). */
    public enum Zone { TRUNG_TAM, NAM, BA_NA, MY_SON, CU_LAO_CHAM }

    public enum Pace { RELAXED, NORMAL, PACKED }

    public enum Transport { MOTORBIKE, CAR, WALK_GRAB }

    public enum SpendLevel { SAVING, STANDARD, PREMIUM }

    public enum LodgingMode { AUTO, PLACE, NONE }

    public enum ItemType { HOTEL, VISIT, MEAL, FREE }

    /** Buổi: bắt đầu trước 12:00 → sáng, trước 18:00 → chiều, còn lại → tối. */
    public enum Slot { MORNING, AFTERNOON, EVENING }

    public enum WarningCode {
        OVER_BUDGET, MUST_INCLUDE_DROPPED, PLACE_CLOSED, OUTSIDE_OPENING_HOURS,
        DAY_UNDERFILLED, DAY_OVERFILLED, NO_HOTEL_IN_BUDGET, TIME_OVERLAP
    }
}
