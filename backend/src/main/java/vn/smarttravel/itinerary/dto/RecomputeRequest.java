package vn.smarttravel.itinerary.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonDeserialize;
import vn.smarttravel.common.web.StrictIntDeserializer;
import vn.smarttravel.itinerary.engine.EngineTypes.ItemType;
import vn.smarttravel.itinerary.engine.EngineTypes.Slot;
import vn.smarttravel.itinerary.engine.EngineTypes.Zone;

import java.time.LocalTime;
import java.util.List;

/**
 * Body của POST /itineraries/recompute (docs/API.md). Khách sạn của lộ trình đi qua {@code request.lodging}
 * ({@code PLACE + placeId}); AUTO/NONE = không có khách sạn. Thứ tự mục giữ nguyên như người dùng xếp.
 */
public record RecomputeRequest(
    @NotNull(message = "Thiếu thông tin chuyến đi") @Valid TripRequest request,
    @NotNull(message = "Thiếu danh sách ngày") @Size(min = 1, max = 5, message = "Số ngày từ 1 đến 5")
    List<@NotNull(message = "Ngày không hợp lệ") @Valid Day> days) {

    /** Trần chi phí người dùng nhập cho một mục: 150 mục × 20 người × 1 tỷ vẫn xa giới hạn long. */
    public static final long MAX_USER_COST_VND = 1_000_000_000L;

    public record Day(
        @JsonDeserialize(using = StrictIntDeserializer.class)
        @NotNull(message = "Thiếu thứ tự ngày") @Min(value = 1, message = "Thứ tự ngày không hợp lệ")
        @Max(value = 5, message = "Thứ tự ngày không hợp lệ") Integer dayIndex,
        @NotNull(message = "Thiếu danh sách hoạt động") @Size(max = 30, message = "Tối đa 30 hoạt động mỗi ngày")
        List<@NotNull(message = "Hoạt động không hợp lệ") @Valid Item> items,
        /** Khu vực của ngày (lộ trình AI gửi lại từ TripPlan để giữ tên ngày); MANUAL bỏ qua. */
        Zone zone) {}

    public record Item(
        @NotNull(message = "Thiếu loại hoạt động") ItemType type,
        @NotNull(message = "Thiếu buổi") Slot slot,
        Long placeId,
        @JsonFormat(pattern = "HH:mm") LocalTime start,
        Boolean startLocked,
        @JsonDeserialize(using = StrictIntDeserializer.class)
        @Min(value = 0, message = "Thời lượng không hợp lệ") @Max(value = 1440, message = "Thời lượng không hợp lệ")
        Integer durationMinutes,
        @Size(max = 80, message = "Tên hoạt động tối đa 80 ký tự") String title,
        @Size(max = 200, message = "Địa chỉ tối đa 200 ký tự") String address,
        @Min(value = 0, message = "Chi phí không hợp lệ")
        @Max(value = MAX_USER_COST_VND, message = "Chi phí tối đa 1 tỷ đ") Long userCostVnd,
        Boolean costPerPerson,
        @Size(max = 300, message = "Ghi chú tối đa 300 ký tự") String note) {}
}
