package vn.smarttravel.itinerary.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
import vn.smarttravel.common.error.ApiException;
import vn.smarttravel.itinerary.dto.SavedItineraryDtos;
import vn.smarttravel.itinerary.dto.SavedItineraryDtos.ItineraryDto;
import vn.smarttravel.itinerary.dto.SavedItineraryDtos.ItinerarySummary;
import vn.smarttravel.itinerary.dto.SavedItineraryDtos.PublicItineraryDto;
import vn.smarttravel.itinerary.dto.SavedItineraryDtos.RenameRequest;
import vn.smarttravel.itinerary.dto.SavedItineraryDtos.SaveRequest;
import vn.smarttravel.itinerary.dto.SavedItineraryDtos.ShareResponse;
import vn.smarttravel.itinerary.dto.SavedItineraryDtos.UpdateRequest;
import vn.smarttravel.itinerary.dto.TripPlanDto;
import vn.smarttravel.itinerary.dto.TripRequest;
import vn.smarttravel.itinerary.repo.SavedItineraryRepository;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Lưu / đọc / sửa lộ trình của người dùng. Khi lưu hoặc sửa, lộ trình client gửi được tính lại bằng recompute (bước 8 +
 * 10 của engine) rồi mới ghi, nên con số đã lưu không lấy từ client. Lộ trình của người khác trả 404 (không lộ id nào
 * tồn tại). Sửa nội dung / đổi tên dùng khoá lạc quan theo {@code version} (lệch → 409 VERSION_CONFLICT).
 */
@Service
public class SavedItineraryService {

    /** Số lộ trình tối đa mỗi người (docs/PARAMS.md); vượt → 409 LIST_FULL. */
    public static final int MAX_PER_USER = 50;

    /** Hậu tố tên khi nhân bản (docs/API.md). */
    static final String COPY_SUFFIX = " (bản sao)";

    /** Token chia sẻ: 24 byte ngẫu nhiên → 32 ký tự base64url (cột share_token tối đa 40). */
    private static final int TOKEN_BYTES = 24;
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{1,40}");

    private final SavedItineraryRepository repo;
    private final ItineraryService itineraries;
    private final JsonMapper json;
    private final SecureRandom random = new SecureRandom();

    public SavedItineraryService(SavedItineraryRepository repo, ItineraryService itineraries, JsonMapper json) {
        this.repo = repo;
        this.itineraries = itineraries;
        this.json = json;
    }

    @Transactional
    public ItineraryDto create(long userId, SaveRequest body) {
        String title = cleanTitle(body.title());
        // Khoá + đếm trước khi tính lại: user đã đủ giới hạn không tốn một lần recompute
        lockUserWithRoom(userId);
        TripPlanDto plan = itineraries.recompute(body.plan());
        TripRequest req = plan.request();
        long id = repo.insert(userId, title, req.mode().name(), req.startDate(), req.days(), budgetOf(req),
            json.writeValueAsString(plan));
        return get(userId, id);
    }

    @Transactional(readOnly = true)
    public List<ItinerarySummary> list(long userId) {
        return repo.listByUser(userId);
    }

    @Transactional(readOnly = true)
    public ItineraryDto get(long userId, long id) {
        SavedItineraryRepository.Row row = owned(userId, id);
        return new ItineraryDto(row.id(), row.title(), row.mode(), row.version(), row.shareToken(), row.createdAt(),
            row.updatedAt(), null, readPlan(row));
    }

    /** PUT: lưu thay đổi. Kiểm version trước khi tính lại (lệch thì khỏi tốn recompute), rồi ghi có điều kiện version. */
    @Transactional
    public ItineraryDto update(long userId, long id, UpdateRequest body) {
        String title = cleanTitle(body.title());
        if (owned(userId, id).version() != body.version()) throw versionConflict();
        TripPlanDto plan = itineraries.recompute(body.plan());
        TripRequest req = plan.request();
        int n = repo.update(id, userId, body.version(), title, req.mode().name(), req.startDate(), req.days(),
            budgetOf(req), json.writeValueAsString(plan));
        if (n == 0) throw missingOrConflict(userId, id);
        return get(userId, id);
    }

    /** PATCH: đổi tên. */
    @Transactional
    public ItineraryDto rename(long userId, long id, RenameRequest body) {
        String title = cleanTitle(body.title());
        if (repo.rename(id, userId, body.version(), title) == 0) throw missingOrConflict(userId, id);
        return get(userId, id);
    }

    @Transactional
    public void delete(long userId, long id) {
        if (repo.delete(id, userId) == 0) throw notFound();
    }

    /** Nhân bản: "… (bản sao)", không chép link chia sẻ; tính vào giới hạn số lộ trình. */
    @Transactional
    public ItineraryDto duplicate(long userId, long id) {
        lockUserWithRoom(userId);
        SavedItineraryRepository.Row source = repo.findByIdForCopy(id).filter(r -> r.userId() == userId)
            .orElseThrow(SavedItineraryService::notFound);
        long copy = repo.insertCopy(source.id(), userId, copyTitle(source.title()))
            .orElseThrow(SavedItineraryService::notFound);
        return get(userId, copy);
    }

    @Transactional
    public ShareResponse share(long userId, long id) {
        return repo.enableShare(id, userId, newToken()).map(ShareResponse::new).orElseThrow(SavedItineraryService::notFound);
    }

    @Transactional
    public void unshare(long userId, long id) {
        if (repo.disableShare(id, userId) == 0) throw notFound();
    }

    /** Xem qua link chia sẻ (không cần đăng nhập). Tắt chia sẻ / token sai → 404. */
    @Transactional(readOnly = true)
    public PublicItineraryDto getShared(String token) {
        checkToken(token);
        SavedItineraryRepository.Row row = repo.findByShareToken(token).orElseThrow(SavedItineraryService::notFound);
        return new PublicItineraryDto(row.title(), row.mode(), row.updatedAt(), null, publicPlan(readPlan(row)));
    }

    /**
     * "Tạo bản sao cho tôi" từ link chia sẻ: giữ nguyên tên, tính vào giới hạn của người sao chép. Ghi bản đã bỏ thông
     * tin riêng (như trang công khai), không chép nguyên cột plan của chủ.
     */
    @Transactional
    public ItineraryDto copyShared(long userId, String token) {
        checkToken(token);
        lockUserWithRoom(userId);
        SavedItineraryRepository.Row source = repo.findByShareTokenForCopy(token)
            .orElseThrow(SavedItineraryService::notFound);
        TripPlanDto plan = publicPlan(readPlan(source));
        TripRequest req = plan.request();
        long copy = repo.insert(userId, source.title(), source.mode(), req.startDate(), req.days(), budgetOf(req),
            json.writeValueAsString(plan));
        return get(userId, copy);
    }

    /** Bỏ nơi xuất phát và ghi chú của yêu cầu: thông tin riêng của người lập, không đi theo link chia sẻ. */
    private static TripPlanDto publicPlan(TripPlanDto plan) {
        TripRequest r = plan.request();
        TripRequest publicRequest = r == null ? null : new TripRequest(r.mode(), r.startDate(), r.days(), r.adults(),
            r.children(), null, r.budgetVnd(), r.spendLevel(), r.interests(), r.pace(), r.transport(), r.lodging(),
            r.mustInclude(), r.exclude(), null);
        return new TripPlanDto(publicRequest, plan.hotel(), plan.days(), plan.totals(), plan.budgetVnd(),
            plan.warnings(), plan.unscheduled());
    }

    // ---------- tiện ích ----------

    /**
     * Bỏ khoảng trắng hai đầu rồi mới kiểm độ dài (tên 99 ký tự kèm dấu cách vẫn hợp lệ). Chặn ký tự điều khiển, ký tự
     * ngắt dòng U+2028/2029 và ký tự định dạng (đảo chiều bidi, BOM…), trừ ZWNJ/ZWJ và ký tự tag dùng trong emoji.
     */
    static String cleanTitle(String raw) {
        String title = raw == null ? "" : raw.strip();
        if (title.isEmpty()) throw ApiException.invalidField("title", "Nhập tên lộ trình");
        if (title.length() > SavedItineraryDtos.MAX_TITLE) {
            throw ApiException.invalidField("title", "Tên lộ trình tối đa " + SavedItineraryDtos.MAX_TITLE + " ký tự");
        }
        if (title.codePoints().anyMatch(SavedItineraryService::forbiddenInTitle)) {
            throw ApiException.invalidField("title", "Tên lộ trình không hợp lệ");
        }
        return title;
    }

    private static boolean forbiddenInTitle(int c) {
        if (Character.isISOControl(c)) return true;
        int type = Character.getType(c);
        if (type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR) return true;
        if (type != Character.FORMAT) return false;
        boolean emojiJoiner = c == 0x200C || c == 0x200D;
        boolean emojiTag = c >= 0xE0020 && c <= 0xE007F;
        return !emojiJoiner && !emojiTag;
    }

    /** Tên + " (bản sao)", cắt bớt tên gốc (theo code point, không cắt đôi emoji) để vừa giới hạn. */
    static String copyTitle(String title) {
        int room = SavedItineraryDtos.MAX_TITLE - COPY_SUFFIX.length();
        String base = title;
        if (base.length() > room) {
            int end = 0;
            while (end < base.length()) {
                int next = base.offsetByCodePoints(end, 1);
                if (next > room) break;
                end = next;
            }
            base = base.substring(0, end).stripTrailing();
        }
        return base + COPY_SUFFIX;
    }

    private void lockUserWithRoom(long userId) {
        if (!repo.lockUser(userId)) {
            // Token còn hạn nhưng tài khoản đã bị xoá: báo 401 thay vì để insert lỗi khoá ngoại (500)
            throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Tài khoản không còn tồn tại");
        }
        if (repo.countByUser(userId) >= MAX_PER_USER) {
            throw new ApiException(HttpStatus.CONFLICT, "LIST_FULL",
                "Bạn đã lưu tối đa " + MAX_PER_USER + " lộ trình. Xoá bớt để lưu thêm.");
        }
    }

    private SavedItineraryRepository.Row owned(long userId, long id) {
        return repo.findById(id).filter(r -> r.userId() == userId).orElseThrow(SavedItineraryService::notFound);
    }

    private static void checkToken(String token) {
        if (token == null || !TOKEN.matcher(token).matches()) throw notFound();
    }

    private TripPlanDto readPlan(SavedItineraryRepository.Row row) {
        // Bỏ FAIL_ON_NULL_FOR_PRIMITIVES (mặc định bật ở Jackson 3): dòng lưu trước khi DTO thêm trường số
        // (vd PlaceCard.lat/lng) vẫn đọc được, trường thiếu nhận giá trị mặc định thay vì trả 500
        return json.readerFor(TripPlanDto.class)
            .without(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .readValue(row.planJson());
    }

    private String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static long budgetOf(TripRequest req) {
        return req.budgetVnd() == null ? 0 : req.budgetVnd();
    }

    private ApiException missingOrConflict(long userId, long id) {
        return repo.existsForUser(id, userId) ? versionConflict() : notFound();
    }

    private static ApiException versionConflict() {
        return new ApiException(HttpStatus.CONFLICT, "VERSION_CONFLICT",
            "Lộ trình đã được sửa ở nơi khác. Tải lại để xem bản mới nhất.");
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy lộ trình");
    }
}
