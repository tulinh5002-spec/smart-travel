package vn.smarttravel.review.dto;

import jakarta.validation.constraints.Max;
import tools.jackson.databind.annotation.JsonDeserialize;
import vn.smarttravel.common.web.StrictIntDeserializer;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class ReviewDtos {

    private ReviewDtos() {}

    /** Review theo docs/API.md. `mine` = review của người đang gọi (có Bearer). */
    public record ReviewDto(long id, int rating, String content, Author author, Instant createdAt, Instant updatedAt,
                            boolean mine) {}

    public record Author(long id, String displayName) {}

    /** Độ dài `content` (10–1000, sau khi bỏ khoảng trắng đầu/cuối) kiểm ở service. */
    public record ReviewRequest(
        @JsonDeserialize(using = StrictIntDeserializer.class)
        @NotNull(message = "Chưa chấm sao") @Min(value = 1, message = "Từ 1 đến 5 sao")
        @Max(value = 5, message = "Từ 1 đến 5 sao") Integer rating,
        @NotNull(message = "Nội dung không được trống") String content) {}

    public record ReportRequest(@Size(max = 300, message = "Lý do tối đa 300 ký tự") String reason) {}
}
