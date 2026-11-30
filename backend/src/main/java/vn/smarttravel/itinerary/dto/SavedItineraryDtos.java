package vn.smarttravel.itinerary.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.time.LocalDate;

/** Lộ trình đã lưu (docs/API.md: POST/GET /itineraries). */
public final class SavedItineraryDtos {

    private SavedItineraryDtos() {}

    /** Độ dài tên lộ trình (sau khi bỏ khoảng trắng hai đầu; service kiểm). */
    public static final int MAX_TITLE = 100;

    /**
     * Body của POST /itineraries. {@code plan} có cùng dạng body recompute ({@code request} + {@code days} với
     * {@code placeId}): server tự tính lại rồi mới lưu, nên giờ, tiền, cảnh báo đã lưu luôn do engine Java tính.
     */
    public record SaveRequest(
        @NotBlank(message = "Nhập tên lộ trình") String title,
        @NotNull(message = "Thiếu lộ trình") @Valid RecomputeRequest plan) {}

    /** PUT /itineraries/{id}: lưu thay đổi; {@code version} là bản client đang sửa (lệch → 409 VERSION_CONFLICT). */
    public record UpdateRequest(
        @NotBlank(message = "Nhập tên lộ trình") String title,
        @NotNull(message = "Thiếu lộ trình") @Valid RecomputeRequest plan,
        @NotNull(message = "Thiếu phiên bản") Integer version) {}

    /** PATCH /itineraries/{id}: đổi tên. */
    public record RenameRequest(
        @NotBlank(message = "Nhập tên lộ trình") String title,
        @NotNull(message = "Thiếu phiên bản") Integer version) {}

    /** POST /itineraries/{id}/share. */
    public record ShareResponse(String shareToken) {}

    /**
     * GET /public/itineraries/{token}: lộ trình chỉ đọc cho người có link. Bỏ trường riêng tư: id, version, link chia sẻ,
     * ngày tạo, nơi xuất phát và ghi chú của yêu cầu.
     */
    public record PublicItineraryDto(
        String title,
        String mode,
        Instant updatedAt,
        String narrative,
        @JsonUnwrapped TripPlanDto plan) {}

    /** Itinerary = TripPlan + thông tin lưu (API.md: {@code Itinerary extends TripPlan}). */
    public record ItineraryDto(
        long id,
        String title,
        String mode,
        int version,
        String shareToken,
        Instant createdAt,
        Instant updatedAt,
        String narrative,
        @JsonUnwrapped TripPlanDto plan) {}

    /** Một dòng của GET /itineraries; {@code grand} và ảnh bìa lấy từ plan đã lưu. */
    public record ItinerarySummary(
        long id,
        String title,
        String mode,
        LocalDate startDate,
        int days,
        long grand,
        String coverImageUrl,
        boolean shared,
        Instant updatedAt) {}
}
