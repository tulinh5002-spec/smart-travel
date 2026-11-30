package vn.smarttravel.itinerary.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonDeserialize;
import vn.smarttravel.common.web.StrictIntDeserializer;
import vn.smarttravel.itinerary.engine.EngineTypes.LodgingMode;
import vn.smarttravel.itinerary.engine.EngineTypes.Pace;
import vn.smarttravel.itinerary.engine.EngineTypes.SpendLevel;
import vn.smarttravel.itinerary.engine.EngineTypes.Transport;

import java.time.LocalDate;
import java.util.List;

/**
 * TripRequest theo docs/API.md. Ở đây chỉ kiểm hình dạng (thiếu trường, khoảng số, độ dài, phần tử null);
 * ràng buộc nghiệp vụ (ngân sách tối thiểu, 1–5 sở thích, điểm bắt buộc hợp lệ…) do engine kiểm ở bước 1.
 */
public record TripRequest(
    @NotNull(message = "Chọn cách lập") Mode mode,
    @NotNull(message = "Chọn ngày bắt đầu") LocalDate startDate,
    @JsonDeserialize(using = StrictIntDeserializer.class)
    @NotNull(message = "Chọn số ngày") @Min(value = 1, message = "Số ngày từ 1 đến 5")
    @Max(value = 5, message = "Số ngày từ 1 đến 5") Integer days,
    @JsonDeserialize(using = StrictIntDeserializer.class)
    @NotNull(message = "Nhập số người lớn") @Min(value = 1, message = "Số người lớn từ 1 đến 10")
    @Max(value = 10, message = "Số người lớn từ 1 đến 10") Integer adults,
    @JsonDeserialize(using = StrictIntDeserializer.class)
    @NotNull(message = "Nhập số trẻ em") @Min(value = 0, message = "Số trẻ em từ 0 đến 10")
    @Max(value = 10, message = "Số trẻ em từ 0 đến 10") Integer children,
    @Size(max = 80, message = "Nơi xuất phát tối đa 80 ký tự") String origin,
    @Max(value = TripRequest.MAX_BUDGET_VND, message = "Ngân sách tối đa 100 tỷ đ") Long budgetVnd,
    SpendLevel spendLevel,
    @Size(max = 5, message = "Chọn từ 1 đến 5 sở thích")
    List<@NotBlank(message = "Sở thích không hợp lệ") @Size(max = 60, message = "Sở thích không hợp lệ") String> interests,
    @NotNull(message = "Chọn nhịp độ") Pace pace,
    @NotNull(message = "Chọn phương tiện") Transport transport,
    @NotNull(message = "Chọn cách lưu trú") @Valid Lodging lodging,
    @Size(max = 5, message = "Tối đa 5 địa điểm bắt buộc")
    List<@NotNull(message = "Địa điểm không hợp lệ") Long> mustInclude,
    @Size(max = 50, message = "Tối đa 50 địa điểm loại trừ")
    List<@NotNull(message = "Địa điểm không hợp lệ") Long> exclude,
    @Size(max = 500, message = "Ghi chú tối đa 500 ký tự") String notes) {

    /** Trần ngân sách (khớp FE): chặn số vượt Number.MAX_SAFE_INTEGER và tràn khi cộng dồn. */
    public static final long MAX_BUDGET_VND = 100_000_000_000L;

    public enum Mode { AI, MANUAL }

    public record Lodging(@NotNull(message = "Chọn cách lưu trú") LodgingMode mode, Long placeId) {}
}
