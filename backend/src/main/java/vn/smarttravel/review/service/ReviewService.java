package vn.smarttravel.review.service;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.smarttravel.common.error.ApiException;
import vn.smarttravel.common.web.PageResponse;
import vn.smarttravel.review.dto.ReviewDtos.ReviewDto;
import vn.smarttravel.review.repo.ReviewRepository;
import vn.smarttravel.review.repo.ReviewRepository.ReviewRef;
import vn.smarttravel.review.repo.ReviewRepository.Sort;

import java.util.Locale;
import java.util.regex.Pattern;

/** Review địa điểm (PRD US3.1–3.3). Tham số ở docs/PARAMS.md. */
@Service
public class ReviewService {

    public static final int PAGE_SIZE = 10;
    public static final int MIN_CONTENT = 10;
    public static final int MAX_CONTENT = 1000;
    /** Review tự ẩn khi số báo cáo đạt ngưỡng này. */
    public static final int HIDE_THRESHOLD = 3;
    /** Không có user nào id -1: dùng cho khách để truy vấn không cần tham số null. */
    static final long ANONYMOUS = -1;

    /** Trần độ dài chuỗi thô trước khi xử lý (dư cho khoảng trắng/ký tự vô hình ở hai đầu của nội dung ≤ 1000). */
    static final int MAX_RAW_CONTENT = MAX_CONTENT * 4;
    /** Ký tự vô hình để đo độ dài "thấy được" (giữ trong nội dung lưu: ZWJ cần cho emoji ghép). */
    private static final Pattern INVISIBLE = Pattern.compile("\\p{Cf}");

    /** Ký tự điều khiển trừ xuống dòng/tab (nội dung nhiều dòng là hợp lệ). */
    private static final Pattern CONTROL = Pattern.compile("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F-\\x9F]");

    private final ReviewRepository reviews;
    private final ApplicationEventPublisher events;

    public ReviewService(ReviewRepository reviews, ApplicationEventPublisher events) {
        this.reviews = reviews;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public PageResponse<ReviewDto> list(long placeId, Long me, String sort, int page) {
        Sort s = parseSort(sort);
        if (page < 0) throw ApiException.invalidField("page", "Phải ≥ 0");
        long user = me == null ? ANONYMOUS : me;
        if (!reviews.placePublished(placeId)) throw placeNotFound();
        long offset = (long) page * PAGE_SIZE;
        return new PageResponse<>(reviews.page(placeId, user, s, PAGE_SIZE, offset), page, PAGE_SIZE,
            reviews.count(placeId, user));
    }

    @Transactional
    public ReviewDto create(long placeId, long me, int rating, String content) {
        String text = cleanContent(content);
        if (!reviews.lockPlace(placeId, true)) throw placeNotFound();
        long id;
        try {
            id = reviews.insert(placeId, me, rating, text);
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_REVIEWED", "Bạn đã viết review cho địa điểm này");
        }
        changed(placeId);
        return reviews.find(id, me).orElseThrow();
    }

    @Transactional
    public ReviewDto update(long reviewId, long me, int rating, String content) {
        String text = cleanContent(content);
        ReviewRef r = lockOwned(reviewId, me);
        reviews.update(r.id(), rating, text);
        changed(r.placeId());
        return reviews.find(r.id(), me).orElseThrow();
    }

    @Transactional
    public void delete(long reviewId, long me) {
        ReviewRef r = lockOwned(reviewId, me);
        // Xoá rồi đăng lại sẽ xoá luôn các báo cáo (cascade) và né cơ chế tự ẩn: review đang ẩn chờ admin xử lý.
        if (!"VISIBLE".equals(r.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "REVIEW_HIDDEN",
                "Review đang bị ẩn do nhiều báo cáo, chờ quản trị viên xem xét nên chưa thể xoá");
        }
        reviews.delete(r.id());
        changed(r.placeId());
    }

    @Transactional
    public void report(long reviewId, long me, String reason) {
        ReviewRef r = lockReview(reviewId);
        // Review đã ẩn không còn hiện với người khác → coi như không tồn tại
        if (!"VISIBLE".equals(r.status())) throw reviewNotFound();
        if (r.userId() == me) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Không thể báo cáo review của chính bạn");
        }
        String why = reason == null || reason.isBlank() ? null : CONTROL.matcher(reason.strip()).replaceAll(" ");
        if (!reviews.insertReport(r.id(), me, why)) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_REPORTED", "Bạn đã báo cáo review này");
        }
        if (reviews.incrementReports(r.id(), HIDE_THRESHOLD)) {
            reviews.recomputeRating(r.placeId());
        }
        // Chunk RAG chỉ lấy review chưa bị báo cáo nên lần báo cáo nào cũng cần index lại.
        events.publishEvent(new ReviewsChangedEvent(r.placeId()));
    }

    /** Tính lại rating và báo cho RAG index lại địa điểm (sau commit). */
    private void changed(long placeId) {
        reviews.recomputeRating(placeId);
        events.publishEvent(new ReviewsChangedEvent(placeId));
    }

    /** Khoá place của review (thứ tự khoá place → review giống lúc tạo, tránh deadlock) rồi đọc lại review. */
    private ReviewRef lockReview(long reviewId) {
        ReviewRef first = reviews.ref(reviewId).orElseThrow(ReviewService::reviewNotFound);
        reviews.lockPlace(first.placeId(), false);
        // Có thể đã bị xoá trong lúc chờ khoá
        return reviews.ref(reviewId).orElseThrow(ReviewService::reviewNotFound);
    }

    private ReviewRef lockOwned(long reviewId, long me) {
        ReviewRef r = lockReview(reviewId);
        if (r.userId() != me) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Bạn chỉ sửa/xoá được review của mình");
        }
        return r;
    }

    static String cleanContent(String content) {
        String raw = content == null ? "" : content;
        // Chặn sớm chuỗi quá dài (body JSON không giới hạn kích thước) trước mọi bước xử lý
        if (raw.length() > MAX_RAW_CONTENT) throw contentLength();
        String text = trimBlank(raw);
        if (CONTROL.matcher(text).find()) throw ApiException.invalidField("content", "Nội dung chứa ký tự không hợp lệ");
        // Tối thiểu tính trên ký tự thấy được (chặn review chỉ gồm U+200B…); tối đa tính trên chuỗi lưu (UTF-16 như cột/FE)
        int visible = INVISIBLE.matcher(text).replaceAll("").length();
        if (visible < MIN_CONTENT || text.length() > MAX_CONTENT) throw contentLength();
        return text;
    }

    private static ApiException contentLength() {
        return ApiException.invalidField("content", "Nội dung từ " + MIN_CONTENT + " đến " + MAX_CONTENT + " ký tự");
    }

    /**
     * Bỏ khoảng trắng (kể cả NBSP, `\p{Z}`) và ký tự định dạng vô hình (`\p{Cf}`) ở hai đầu. Duyệt theo code point
     * từ mỗi đầu, O(n) — regex `[...]+$` tương đương chạy O(n²) với dãy khoảng trắng dài ở giữa chuỗi.
     */
    static String trimBlank(String s) {
        int start = 0;
        int end = s.length();
        while (start < end) {
            int cp = s.codePointAt(start);
            if (!isBlank(cp)) break;
            start += Character.charCount(cp);
        }
        while (end > start) {
            int cp = s.codePointBefore(end);
            if (!isBlank(cp)) break;
            end -= Character.charCount(cp);
        }
        return s.substring(start, end);
    }

    private static boolean isBlank(int cp) {
        return Character.isWhitespace(cp) || Character.isSpaceChar(cp) || Character.getType(cp) == Character.FORMAT;
    }

    static Sort parseSort(String sort) {
        if (sort == null) return Sort.NEW;
        return switch (sort.toLowerCase(Locale.ROOT)) {
            case "new" -> Sort.NEW;
            case "high" -> Sort.HIGH;
            case "low" -> Sort.LOW;
            default -> throw ApiException.invalidField("sort", "Chỉ nhận new, high, low");
        };
    }

    private static ApiException placeNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy địa điểm");
    }

    private static ApiException reviewNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy review");
    }
}
