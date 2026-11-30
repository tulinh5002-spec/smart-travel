package vn.smarttravel.review.web;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.smarttravel.common.error.ApiException;
import vn.smarttravel.common.security.RateLimiter;
import vn.smarttravel.common.security.RateLimiter.Rule;
import vn.smarttravel.common.web.PageResponse;
import vn.smarttravel.review.dto.ReviewDtos.ReportRequest;
import vn.smarttravel.review.dto.ReviewDtos.ReviewDto;
import vn.smarttravel.review.dto.ReviewDtos.ReviewRequest;
import vn.smarttravel.review.service.ReviewService;

@RestController
@RequestMapping("/api/v1")
public class ReviewController {

    private final ReviewService reviews;
    private final RateLimiter limiter;

    public ReviewController(ReviewService reviews, RateLimiter limiter) {
        this.reviews = reviews;
        this.limiter = limiter;
    }

    /** Công khai; có Bearer thì đánh dấu `mine` và đưa review của người gọi lên đầu trang 0. */
    @GetMapping("/places/{placeId}/reviews")
    public PageResponse<ReviewDto> list(@PathVariable long placeId,
                                        @RequestParam(defaultValue = "new") String sort,
                                        @RequestParam(defaultValue = "0") int page,
                                        Authentication auth) {
        return reviews.list(placeId, optionalUserId(auth), sort, page);
    }

    @PostMapping("/places/{placeId}/reviews")
    public ResponseEntity<ReviewDto> create(@PathVariable long placeId, @Valid @RequestBody ReviewRequest req,
                                            Authentication auth) {
        long me = userId(auth);
        String key = Long.toString(me);
        // Chỉ review tạo THÀNH CÔNG mới tiêu lượt (400/404/409 không tính). Hai request song song lúc còn đúng
        // 1 lượt có thể cùng lọt qua `check` — chấp nhận lệch nhỏ này.
        limiter.check(Rule.REVIEW, key);
        ReviewDto created = reviews.create(placeId, me, req.rating(), req.content());
        limiter.record(Rule.REVIEW, key);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/reviews/{id}")
    public ReviewDto update(@PathVariable long id, @Valid @RequestBody ReviewRequest req, Authentication auth) {
        return reviews.update(id, userId(auth), req.rating(), req.content());
    }

    @DeleteMapping("/reviews/{id}")
    public ResponseEntity<Void> delete(@PathVariable long id, Authentication auth) {
        reviews.delete(id, userId(auth));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/reviews/{id}/report")
    public ResponseEntity<Void> report(@PathVariable long id, @Valid @RequestBody(required = false) ReportRequest req,
                                       Authentication auth) {
        reviews.report(id, userId(auth), req == null ? null : req.reason());
        return ResponseEntity.noContent().build();
    }

    private static Long optionalUserId(Authentication auth) {
        return auth instanceof JwtAuthenticationToken ? userId(auth) : null;
    }

    private static long userId(Authentication auth) {
        try {
            return Long.parseLong(auth.getName());
        } catch (RuntimeException e) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Token không hợp lệ");
        }
    }
}
