package vn.smarttravel.place.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.smarttravel.common.error.ApiException;
import vn.smarttravel.common.web.PageResponse;
import vn.smarttravel.place.dto.OpeningHoursDto;
import vn.smarttravel.place.dto.PlaceDtos.AutocompleteItem;
import vn.smarttravel.place.dto.PlaceDtos.PlaceCard;
import vn.smarttravel.place.dto.PlaceDtos.PlaceDetail;
import vn.smarttravel.place.dto.PlaceQuery;
import vn.smarttravel.place.repo.PlaceRepository;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
@Transactional(readOnly = true)
public class PlaceService {

    static final int MAX_PAGE_SIZE = 50;
    static final int MAX_Q_LENGTH = 100;
    static final double NEARBY_RADIUS_KM = 5.0;
    static final int NEARBY_LIMIT = 6;
    static final int SIMILAR_LIMIT = 3;
    static final int AUTOCOMPLETE_MIN_CHARS = 2;
    static final int AUTOCOMPLETE_LIMIT = 8;

    private static final Set<String> CATEGORIES = Set.of("ATTRACTION", "FOOD", "CAFE", "HOTEL", "ACTIVITY", "SHOPPING");

    private final PlaceRepository repo;
    private final Clock clock;

    public PlaceService(PlaceRepository repo, Clock clock) {
        this.repo = repo;
        this.clock = clock;
    }

    /** Tham số thô từ query string; kiểm tra ở đây để trả lỗi VALIDATION_ERROR thống nhất. */
    public record ListParams(String q, String category, String area, String tags, Long priceMax, Double ratingMin,
                             Boolean indoor, Boolean favoritesOnly, String sort, int page, int size) {}

    public PageResponse<PlaceCard> list(ListParams p) {
        PlaceQuery query = toQuery(p);
        var rows = repo.search(query);
        return new PageResponse<>(rows.items(), query.page(), query.size(), rows.total());
    }

    public PlaceDetail detail(String slug) {
        var row = repo.findBySlug(slug)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy địa điểm"));
        var base = row.base();
        PlaceCard c = base.card();
        List<OpeningHoursDto> hours = repo.openingHours(c.id());
        List<PlaceCard> nearby = repo.nearby(c.id(), base.lat(), base.lng(), NEARBY_RADIUS_KM, NEARBY_LIMIT);
        List<Long> exclude = new ArrayList<>(nearby.stream().map(PlaceCard::id).toList());
        exclude.add(c.id());
        List<PlaceCard> similar = repo.similar(c.category(), base.areaId(), exclude, SIMILAR_LIMIT);
        return new PlaceDetail(
            c.id(), c.slug(), c.name(), c.category(), c.area(), c.imageUrl(),
            c.avgRating(), c.reviewCount(), c.priceFrom(), c.tags(), c.avgVisitMinutes(),
            c.indoor(), c.favorite(), c.wishlisted(),
            row.address(), base.lat(), base.lng(), row.description(),
            gallery(c.imageUrl(), row.images()), row.highlights(), row.tips(),
            repo.prices(c.id()), hours, OpeningHours.isOpen(hours, LocalDateTime.now(clock)),
            nearby, similar);
    }

    /** Gallery = ảnh đại diện (nếu có) rồi tới ảnh phụ, bỏ trùng, giữ thứ tự. */
    static List<String> gallery(String imageUrl, List<String> images) {
        var all = new LinkedHashSet<String>();
        if (imageUrl != null) all.add(imageUrl);
        all.addAll(images);
        return List.copyOf(all);
    }

    public List<AutocompleteItem> autocomplete(String rawQ) {
        checkText("q", rawQ);
        // Gợi ý khi gõ: cắt bớt thay vì báo lỗi; cắt trên chuỗi người dùng gõ (trước alias).
        String raw = rawQ == null ? null : rawQ.strip();
        if (raw != null && raw.length() > MAX_Q_LENGTH) raw = raw.substring(0, MAX_Q_LENGTH);
        String q = SearchText.normalize(raw);
        if (q == null || q.length() < AUTOCOMPLETE_MIN_CHARS) return List.of();
        return repo.autocomplete(q, AUTOCOMPLETE_LIMIT);
    }

    private static PlaceQuery toQuery(ListParams p) {
        checkText("q", p.q());
        checkText("category", p.category());
        checkText("area", p.area());
        checkText("tags", p.tags());
        // Giới hạn độ dài tính trên chuỗi người dùng gõ, không tính phần alias mở rộng.
        if (p.q() != null && p.q().strip().length() > MAX_Q_LENGTH) throw invalid("q", "Tối đa " + MAX_Q_LENGTH + " ký tự");
        if (p.favoritesOnly() != null) throw invalid("favoritesOnly", "Chưa hỗ trợ (cần danh sách yêu thích, D18)");
        String q = SearchText.normalize(p.q());
        String category = blankToNull(p.category());
        if (category != null) {
            category = category.toUpperCase(Locale.ROOT);
            if (!CATEGORIES.contains(category)) throw invalid("category", "Loại địa điểm không hợp lệ");
        }
        List<String> tags = p.tags() == null ? List.of()
            : Arrays.stream(p.tags().split(",")).map(String::strip).filter(s -> !s.isEmpty()).distinct().toList();
        if (p.priceMax() != null && p.priceMax() < 0) throw invalid("priceMax", "Phải ≥ 0");
        if (p.ratingMin() != null && (p.ratingMin().isNaN() || p.ratingMin() < 0 || p.ratingMin() > 5)) throw invalid("ratingMin", "Phải trong 0–5");
        if (p.page() < 0) throw invalid("page", "Phải ≥ 0");
        if (p.size() < 1 || p.size() > MAX_PAGE_SIZE) throw invalid("size", "Phải trong 1–" + MAX_PAGE_SIZE);
        PlaceQuery.Sort sort = switch (p.sort() == null ? "relevance" : p.sort()) {
            case "relevance" -> PlaceQuery.Sort.RELEVANCE;
            case "rating" -> PlaceQuery.Sort.RATING;
            case "price" -> PlaceQuery.Sort.PRICE;
            case "price_desc" -> PlaceQuery.Sort.PRICE_DESC;
            default -> throw invalid("sort", "Chỉ nhận relevance, rating, price, price_desc");
        };
        return new PlaceQuery(q, category, blankToNull(p.area()), tags, p.priceMax(), p.ratingMin(),
            p.indoor(), sort, p.page(), p.size());
    }

    /** Chặn ký tự điều khiển (vd NUL): PostgreSQL không nhận 0x00 trong text, để lọt xuống sẽ thành lỗi 500. */
    private static void checkText(String field, String value) {
        if (value == null) return;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isISOControl(c) && c != '\t' && c != '\n' && c != '\r') {
                throw invalid(field, "Chứa ký tự không hợp lệ");
            }
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private static ApiException invalid(String field, String message) {
        return ApiException.invalidField(field, message);
    }
}
