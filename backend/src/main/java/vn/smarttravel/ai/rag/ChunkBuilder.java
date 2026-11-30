package vn.smarttravel.ai.rag;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Dựng nội dung chunk (docs/TECH.md 7.2). Hàm thuần, không đụng DB. */
public final class ChunkBuilder {

    /** Mô tả dài hơn số từ này thì tách 2 chunk (phần đầu lặp lại ở cả hai). */
    public static final int SPLIT_WORDS = 350;
    public static final int REVIEWS_PER_CHUNK = 5;
    public static final int REVIEW_MAX_CHARS = 300;
    /** Chỉ chọn review trong chừng này review gần nhất (rồi lấy dài nhất). */
    public static final int REVIEW_RECENT_POOL = 20;

    private static final Map<String, String> CATEGORY = Map.of(
        "ATTRACTION", "điểm tham quan", "FOOD", "quán ăn", "CAFE", "quán cà phê",
        "HOTEL", "khách sạn", "ACTIVITY", "hoạt động", "SHOPPING", "mua sắm");
    private static final String[] DOW = {"", "T2", "T3", "T4", "T5", "T6", "T7", "CN"};
    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MM/yyyy");
    private static final Pattern WS = Pattern.compile("\\s+");
    private static final Pattern GUIDE_FILE = Pattern.compile("[a-z0-9][a-z0-9-]{0,59}");

    private ChunkBuilder() {}

    public record Hours(int dow, LocalTime open, LocalTime close) {}

    /** {@code type}: `place_price.price_type` (TICKET_ADULT, TICKET_CHILD, MEAL_PER_PERSON, ROOM_PER_NIGHT, SERVICE). */
    public record Price(String type, String label, long minVnd, long maxVnd, LocalDate surveyedAt) {}

    public record PlaceDoc(long id, String name, String category, String areaName, String address,
                           List<String> tags, List<Hours> hours, List<Price> prices, String description,
                           List<String> highlights, List<String> tips) {}

    public record ReviewDoc(long id, int rating, String content) {}

    // ---------- PLACE ----------

    public static List<RagChunk> placeChunks(PlaceDoc p) {
        String head = placeHeader(p);
        String desc = p.description() == null ? "" : p.description().strip();
        String[] words = desc.isEmpty() ? new String[0] : WS.split(desc);
        String key = "PLACE:" + p.id() + ":";
        if (words.length <= SPLIT_WORDS) {
            return List.of(new RagChunk("PLACE", key + 1, p.id(), join(head, desc)));
        }
        int half = (words.length + 1) / 2;
        String first = String.join(" ", Arrays.copyOfRange(words, 0, half));
        String second = String.join(" ", Arrays.copyOfRange(words, half, words.length));
        return List.of(
            new RagChunk("PLACE", key + 1, p.id(), join(head, first)),
            new RagChunk("PLACE", key + 2, p.id(), join(head, second)));
    }

    public static String placeHeader(PlaceDoc p) {
        StringBuilder sb = new StringBuilder();
        sb.append(p.name()).append(" — ").append(CATEGORY.getOrDefault(p.category(), p.category().toLowerCase(Locale.ROOT)))
            .append(" — khu ").append(p.areaName()).append(", Đà Nẵng.");
        if (p.address() != null && !p.address().isBlank()) sb.append("\nĐịa chỉ: ").append(p.address().strip()).append('.');
        if (!p.tags().isEmpty()) sb.append("\nTag: ").append(String.join(", ", p.tags())).append('.');
        sb.append("\nGiờ mở cửa: ").append(hoursText(p.hours())).append('.');
        sb.append("\nGiá: ").append(pricesText(p.prices()));
        if (!p.highlights().isEmpty()) sb.append("\nĐiểm nổi bật: ").append(String.join("; ", p.highlights())).append('.');
        if (!p.tips().isEmpty()) sb.append("\nLưu ý: ").append(String.join("; ", p.tips())).append('.');
        return sb.toString();
    }

    /** Gộp các ngày liền nhau cùng giờ: "T2–T6 08:00–17:00; T7–CN 07:00–18:00; nghỉ: …". */
    static String hoursText(List<Hours> hours) {
        if (hours.isEmpty()) return "chưa có dữ liệu";
        String[] byDow = new String[8];
        for (Hours h : hours) byDow[h.dow()] = h.open().format(HM) + "–" + h.close().format(HM);
        List<String> parts = new ArrayList<>();
        List<String> closed = new ArrayList<>();
        int d = 1;
        while (d <= 7) {
            if (byDow[d] == null) {
                closed.add(DOW[d]);
                d++;
                continue;
            }
            int end = d;
            while (end + 1 <= 7 && byDow[d].equals(byDow[end + 1])) end++;
            String days = d == 1 && end == 7 ? "hằng ngày" : (d == end ? DOW[d] : DOW[d] + "–" + DOW[end]);
            parts.add(days + " " + byDow[d]);
            d = end + 1;
        }
        if (!closed.isEmpty()) parts.add("nghỉ " + String.join(", ", closed));
        return String.join("; ", parts);
    }

    /** Đơn vị sau số tiền để LLM không hiểu nhầm giá phòng/suất ăn là tổng tiền. */
    static String priceUnit(String type) {
        return switch (type) {
            case "TICKET_ADULT" -> " đ/người lớn";
            case "TICKET_CHILD" -> " đ/trẻ em";
            case "MEAL_PER_PERSON" -> " đ/người";
            case "ROOM_PER_NIGHT" -> " đ/phòng/đêm";
            case "SERVICE" -> " đ (dịch vụ tuỳ chọn)";
            default -> " đ";
        };
    }

    static String pricesText(List<Price> prices) {
        if (prices.isEmpty()) return "chưa có dữ liệu.";
        StringBuilder sb = new StringBuilder();
        LocalDate latest = null;
        for (Price pr : prices) {
            if (!sb.isEmpty()) sb.append("; ");
            sb.append(pr.label()).append(": ").append(vnd(pr.minVnd()));
            if (pr.maxVnd() != pr.minVnd()) sb.append("–").append(vnd(pr.maxVnd()));
            sb.append(priceUnit(pr.type()));
            if (latest == null || pr.surveyedAt().isAfter(latest)) latest = pr.surveyedAt();
        }
        return sb.append(" (khảo sát ").append(latest.format(MONTH)).append(").").toString();
    }

    public static String vnd(long v) {
        return String.format(Locale.ROOT, "%,d", v).replace(',', '.');
    }

    // ---------- REVIEWS ----------

    /**
     * {@code recent}: review VISIBLE, chưa bị báo cáo, mới nhất trước (tối đa {@link #REVIEW_RECENT_POOL}).
     * Lấy {@link #REVIEWS_PER_CHUNK} review dài nhất, giữ thứ tự mới → cũ. Rỗng → không có chunk.
     */
    public static List<RagChunk> reviewsChunk(long placeId, String placeName, double avgRating, int reviewCount,
                                              List<ReviewDoc> recent) {
        if (recent.isEmpty()) return List.of();
        List<ReviewDoc> pool = recent.subList(0, Math.min(recent.size(), REVIEW_RECENT_POOL));
        List<ReviewDoc> longest = pool.stream()
            .sorted(Comparator.comparingInt((ReviewDoc r) -> r.content().codePointCount(0, r.content().length()))
                .reversed())
            .limit(REVIEWS_PER_CHUNK)
            .toList();
        StringBuilder sb = new StringBuilder();
        sb.append("Đánh giá của du khách về ").append(placeName).append(": điểm trung bình ")
            .append(String.format(Locale.ROOT, "%.1f", avgRating).replace('.', ',')).append("/5 từ ")
            .append(reviewCount).append(" đánh giá.");
        for (ReviewDoc r : pool) {
            if (!longest.contains(r)) continue;
            sb.append("\n- (").append(r.rating()).append("/5) ")
                .append(truncate(WS.matcher(r.content().strip()).replaceAll(" "), REVIEW_MAX_CHARS));
        }
        return List.of(new RagChunk("REVIEWS", "REVIEWS:" + placeId, placeId, sb.toString()));
    }

    /** Cắt theo code point (không cắt đôi emoji), thêm "…" khi bị cắt. */
    static String truncate(String s, int maxCodePoints) {
        if (s.codePointCount(0, s.length()) <= maxCodePoints) return s;
        return s.substring(0, s.offsetByCodePoints(0, maxCodePoints)).stripTrailing() + "…";
    }

    // ---------- GUIDE ----------

    /**
     * Bài `seed/guides/{file}.md`: dòng `# Tiêu đề` rồi các mục `## …`; mỗi mục `##` là một chunk
     * "{Tiêu đề} — {mục}\n{nội dung}". Phần trước mục `##` đầu tiên bị bỏ qua.
     */
    public static List<RagChunk> guideChunks(String file, String markdown) {
        if (!GUIDE_FILE.matcher(file).matches()) {
            throw new IllegalArgumentException("Tên bài guide không hợp lệ (a-z, 0-9, '-', ≤ 60 ký tự): " + file);
        }
        String title = null;
        List<RagChunk> out = new ArrayList<>();
        String heading = null;
        StringBuilder body = new StringBuilder();
        // File ghi bằng PowerShell hay có BOM ở đầu, làm dòng "# Tiêu đề" không khớp.
        String text = markdown.startsWith("\uFEFF") ? markdown.substring(1) : markdown;
        for (String line : text.replace("\r", "").split("\n", -1)) {
            if (line.startsWith("# ") && title == null) {
                title = line.substring(2).strip();
            } else if (line.startsWith("## ")) {
                addGuide(out, file, title, heading, body);
                heading = line.substring(3).strip();
                body.setLength(0);
            } else if (heading != null) {
                body.append(line).append('\n');
            }
        }
        addGuide(out, file, title, heading, body);
        if (title == null) throw new IllegalArgumentException("Bài guide thiếu dòng '# Tiêu đề': " + file);
        return out;
    }

    private static void addGuide(List<RagChunk> out, String file, String title, String heading, StringBuilder body) {
        if (heading == null) return;
        String text = body.toString().strip();
        if (text.isEmpty()) return;
        String content = (title == null ? "" : title + " — ") + heading + "\n" + text;
        out.add(new RagChunk("GUIDE", "GUIDE:" + file + "#" + (out.size() + 1), null, content));
    }

    private static String join(String head, String desc) {
        return desc.isEmpty() ? head : head + "\n" + desc;
    }
}
