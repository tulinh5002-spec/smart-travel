package vn.smarttravel.ai.chat;

import vn.smarttravel.place.service.SearchText;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Xử lý chữ của câu hỏi chat (docs/TECH.md 7.3 bước 2–3): bỏ dấu, nhận intent bằng luật. Hàm thuần. */
public final class ChatText {

    private ChatText() {}

    public enum Intent { PRICE, HOURS, WEATHER, RECOMMEND, ITINERARY, GENERAL }

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern NON_WORD = Pattern.compile("[^a-z0-9]+");

    /**
     * Cụm bị bỏ trước khi xét intent vì sau khi bỏ dấu trùng từ khoá: "Đà Nẵng" (nang = nắng), "gia đình",
     * "người già", "tham gia"… (gia = giá). Review D14.
     */
    private static final Pattern NOISE = word("da nang|gia dinh|nguoi gia|tham gia|gia tri|gia vi|quoc gia"
        + "|chuyen gia|gia han|ong gia|ba gia");
    /**
     * "vé", "tiền", "tốn" chỉ tính trong cụm: "ve" đơn lẻ thường là "về"; "tien" trùng "phương tiện", "đầu tiên",
     * "tiện"; "ton" trùng "tôn"/"tồn" (review D14 vòng 3).
     */
    private static final Pattern PRICE = word("gia|gia ve|ve vao|ve vao cong|ve bao nhieu|mua ve|ve nguoi lon"
        + "|ve tre em|ve cap treo|ve tham quan|con bao nhieu|chi phi|bao nhieu tien|het bao nhieu|het nhieu|mat tien"
        + "|ton tien|ton bao nhieu|ton kem|tien ve|tien an|tien phong|tien xe|tien taxi");
    /**
     * "vé … bao nhiêu/giá" khi tên địa điểm chen giữa ("Vé Hội An bao nhiêu?" — review D14 vòng 5); "về đêm/chiều…"
     * không phải "vé" (review D14 vòng 6).
     */
    private static final Pattern TICKET_ASK = Pattern.compile(
        "\\bve\\b(?! (dem|chieu|sang|toi|khuya|trua)\\b).{1,40}?\\b(bao nhieu|gia|bn)\\b");
    /**
     * "bao nhiêu" + đơn vị không phải tiền ("bao nhiêu độ/km/phút…"): bỏ trước khi xét PRICE (review D14 vòng 6).
     * Không gồm "người/cho/quán/món": "hết bao nhiêu cho 2 người", "vé bao nhiêu người lớn" là hỏi giá (vòng 7).
     */
    private static final Pattern NON_MONEY_ASK = word("bao nhieu (do|km|phut|gio|tieng|ngay|lau|m|met|cay so|bai"
        + "|diem)");
    /** "lúc nào" không tính: "đẹp nhất lúc nào" không hỏi giờ mở cửa (review D14 vòng 3). */
    private static final Pattern HOURS = word("may gio|mo cua|dong cua|gio mo|gio dong|khung gio");
    /**
     * "mua" (mưa/mùa/mua/múa sau khi bỏ dấu) và "nắng" chỉ nhận trong cụm — đơn lẻ thì "mua đặc sản", "múa rối"
     * cũng khớp (review D14 vòng 2).
     */
    private static final Pattern WEATHER = word("thoi tiet|troi mua|co mua|mua khong|mua to|mua lon"
        + "|mua phun|mua rao|mua bao|mua mua|mua kho|mua nao|mua he|mua dong|mua dep|troi dang mua|dang mua to"
        + "|dang mua khong|bi mua|ngay mua|troi nang|nang nong|nang gat|co nang|nang khong|nhiet do|thang \\d{1,2}"
        + "|co bao khong|sap co bao|bao khong|bao to|bao lon|bao lu|troi lanh|co lanh|lanh khong|lanh lam"
        + "|troi nong|co nong|nong khong|nong lam|nong nuc");
    /** Cụm "mua" = mua hàng, bỏ trước khi xét WEATHER ("đáng mua", "có mua được vé", "mua khô mực"…). */
    private static final Pattern BUY = word("mua sam|mua qua|mua do|mua ve|di mua|nen mua|mua gi|cho mua"
        + "|dang mua nhat|rat dang mua|nao dang mua|co dang mua"
        + "|co mua duoc|mua duoc|mua kho muc|mua kho ga|mua kho bo|mua o dau");
    /** "quan" đơn lẻ / "quan nao" thường là "quận" / "quận nào". */
    private static final Pattern RECOMMEND = word("goi y|nen|an gi|o dau|quan an|quan ca phe|quan ngon"
        + "|choi gi|di dau|ngon|dac san|co gi choi|co gi an|co gi hay|co gi ngon|choi o dau");
    private static final Pattern ITINERARY = Pattern.compile(
        "\\b(lich trinh|ke hoach|tour|\\d+\\s*ngay|\\d+n\\d+d|ngay \\d+ dem|may ngay)\\b");
    /** "N đêm" đứng riêng chỉ là lịch trình khi không hỏi giá ("giá phòng 1 đêm" là hỏi giá — review D14 vòng 5). */
    private static final Pattern NIGHTS = Pattern.compile("\\b\\d+\\s*dem\\b");

    private static Pattern word(String alternatives) {
        return Pattern.compile("\\b(" + alternatives + ")\\b");
    }

    /** NFD bỏ dấu, đ→d, chữ thường, áp alias (bana → ba na), mọi ký tự không phải chữ/số thành một dấu cách. */
    public static String plain(String text) {
        String s = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFD);
        s = MARKS.matcher(s).replaceAll("").replace('đ', 'd').replace('Đ', 'D').toLowerCase(Locale.ROOT);
        s = NON_WORD.matcher(s).replaceAll(" ").strip();
        String aliased = SearchText.normalize(s);
        return aliased == null ? "" : aliased;
    }

    /** Một câu có thể khớp nhiều intent; không khớp gì → {GENERAL}. */
    public static Set<Intent> intents(String text) {
        String plain = NOISE.matcher(text).replaceAll(" ");
        Set<Intent> out = EnumSet.noneOf(Intent.class);
        String money = NON_MONEY_ASK.matcher(plain).replaceAll(" ");
        if (PRICE.matcher(money).find() || TICKET_ASK.matcher(money).find()) out.add(Intent.PRICE);
        if (HOURS.matcher(plain).find()) out.add(Intent.HOURS);
        if (WEATHER.matcher(BUY.matcher(plain).replaceAll(" ")).find()) out.add(Intent.WEATHER);
        if (RECOMMEND.matcher(plain).find()) out.add(Intent.RECOMMEND);
        if (ITINERARY.matcher(plain).find()
            || (NIGHTS.matcher(plain).find() && !out.contains(Intent.PRICE))) {
            out.add(Intent.ITINERARY);
        }
        if (out.isEmpty()) out.add(Intent.GENERAL);
        return out;
    }

    private static final List<String[]> CATEGORY_RULES = List.of(
        new String[] {"CAFE", "cafe|ca phe|cf|tra sua|do uong"},
        new String[] {"FOOD", "an gi|an o|an sang|an trua|an toi|di an|quan an|mon|dac san|nha hang|ngon|an uong"
            + "|hai san|bun|mi quang|banh"},
        new String[] {"HOTEL", "khach san|homestay|resort|nghi dem|cho o|o lai|luu tru|nha nghi"},
        // "cho" đơn lẻ là "cho"/"chỗ", không phải "chợ" → chỉ nhận cụm
        new String[] {"SHOPPING", "mua sam|cho han|cho con|di cho|cho dem|qua luu niem|mua qua|mua do"},
        new String[] {"ATTRACTION", "choi|tham quan|check in|canh|di dau|song ao|bai bien|chua|bao tang"});

    /** Loại địa điểm người hỏi muốn gợi ý (theo thứ tự ưu tiên ở trên), null nếu không rõ. */
    public static String category(String plain) {
        for (String[] rule : CATEGORY_RULES) {
            if (word(rule[1]).matcher(plain).find()) return rule[0];
        }
        return null;
    }

    private static final Set<String> STOP = Set.of(
        "a", "ai", "anh", "ban", "bao", "cho", "chi", "co", "cua", "da", "duoc", "gi", "hay", "khong", "la", "lam",
        "minh", "mot", "nao", "ne", "nha", "nhe", "nhi", "o", "oi", "roi", "sao", "the", "thi", "toi", "tu", "va",
        "voi", "vay", "em", "ko", "k", "di", "den", "nhung", "cac", "nay", "do", "kia", "may", "nhieu", "it",
        // từ chỉ intent: có trong mọi chunk PLACE ("Giá:", "Giờ mở cửa:") nên khớp FTS tràn lan (đo D14)
        "gia", "ve", "tien", "phi", "mo", "gio", "luc", "khi", "nen", "goi", "y", "ra");

    /** Từ chỉ hỏi giá / giờ, ngoài các từ đã có trong STOP ("gia", "ve", "gio", "mo"…). */
    private static final Set<String> FACT_WORDS = Set.of(
        "con", "het", "ton", "khung", "luc", "kem", "bn", "tien", "chi", "phi", "cua", "hom", "nay", "mua");
    /**
     * Cụm hỏi giá/giờ bỏ nguyên cụm (không bỏ từ lẻ "đêm", "bảy": "chợ đêm", "máy bay" là nội dung — review D14
     * vòng 6).
     */
    private static final Pattern FACT_PHRASES = word("\\d+ dem|mot dem|moi dem|qua dem|dem nay|toi nay"
        + "|thu bay|chu nhat|dong cua|gio dong|mat tien|mat phi|mat bao nhieu tien");

    /**
     * Từ nội dung còn lại của câu hỏi sau khi bỏ cụm nhiễu ("đà nẵng"…), từ dừng, từ chỉ hỏi giá/giờ, từ trong
     * {@code extraWords} (nhãn giá của các địa điểm đó: "người lớn", "cáp treo", "phòng"…), số, và TÊN địa điểm —
     * tên chỉ bị bỏ khi một đoạn liên tiếp ≥ 2 từ của tên (hoặc cả tên) có trong câu hỏi; không bỏ từ lẻ ("an" của
     * "Hội An" vẫn là "ăn" trong "Tiền ăn thì sao?" — review D14 vòng 5). Rỗng = câu chỉ hỏi giá/giờ của chính các
     * địa điểm đó.
     */
    public static List<String> residual(String plain, List<String> names, Collection<String> extraWords) {
        String text = " " + clean(plain) + " ";
        // cùng cách làm sạch cho tên, để "Novotel Danang …" khớp câu đã bỏ "da nang" (review D14 vòng 6)
        for (String n : names) text = removeNameRun(text, clean(plain(n)).split(" "));
        text = " " + FACT_PHRASES.matcher(text).replaceAll(" ").replaceAll("\\s+", " ").strip() + " ";
        Set<String> drop = new java.util.HashSet<>(FACT_WORDS);
        for (String e : extraWords) drop.addAll(List.of(plain(e).split(" ")));
        List<String> out = new ArrayList<>();
        for (String w : keywords(text.strip(), Integer.MAX_VALUE)) {
            if (!drop.contains(w) && !w.chars().allMatch(Character::isDigit)) out.add(w);
        }
        return out;
    }

    private static String clean(String plain) {
        return NOISE.matcher(plain).replaceAll(" ").replaceAll("\\s+", " ").strip();
    }

    /** Xoá đoạn liên tiếp dài nhất (≥ 2 từ, hoặc cả tên nếu tên 1 từ) của tên có trong {@code text} (" … "). */
    private static String removeNameRun(String text, String[] name) {
        String[] run = nameRun(text, name);
        return run == null ? text : text.replace(" " + String.join(" ", run) + " ", " ");
    }

    /** Đoạn liên tiếp dài nhất (≥ 2 từ, hoặc cả tên nếu tên 1 từ) của tên có trong {@code text} (" … "), hoặc null. */
    private static String[] nameRun(String text, String[] name) {
        int min = Math.min(2, name.length);
        for (int len = name.length; len >= min; len--) {
            for (int from = 0; from + len <= name.length; from++) {
                String[] run = java.util.Arrays.copyOfRange(name, from, from + len);
                if (text.contains(" " + String.join(" ", run) + " ")) return run;
            }
        }
        return null;
    }

    /**
     * Biểu thức tsquery theo cụm cho từng địa điểm: đoạn tên có trong câu ("Bà Nà" của "Bà Nà Hills" → {@code ba <-> na});
     * tên không có trong câu (câu nối tiếp "Còn giờ mở cửa?") thì bỏ — prompt giữ ngắn. Đoạn tên tìm trên chữ đã làm
     * sạch (bỏ "Đà Nẵng", alias) nhưng cụm dựng theo chữ GỐC của tên (chỉ bỏ dấu, như {@code content_tsv}); từ bị bỏ
     * nằm giữa thì tách cụm và nối bằng {@code &}: "Novotel Danang Premier Han River" →
     * {@code novotel & premier <-> han <-> river}, khớp cả "Novotel Danang …" lẫn "Novotel Đà Nẵng …" (review D14
     * vòng 10). Chỉ gồm từ [a-z0-9], không trùng.
     */
    public static List<String> nameRuns(String plain, List<String> names) {
        String text = " " + clean(plain) + " ";
        List<String> out = new ArrayList<>();
        for (String n : names) {
            String[] run = nameRun(text, clean(plain(n)).split(" "));
            if (run == null) continue;
            List<String> raw = unaccentedWords(n);
            String q = phraseQuery(List.of(run), raw);
            // alias đổi chữ ("Bana" → "ba na"): thêm cụm theo chữ gốc của các từ trong đoạn đó, để bài viết đúng tên
            // "Sun World Bana Hills" vẫn khớp (review D14 vòng 11)
            Set<String> inRun = Set.of(run);
            List<String> rawRun = raw.stream().filter(w -> {
                String p = clean(plain(w));
                return !p.isEmpty() && inRun.containsAll(List.of(p.split(" ")));
            }).toList();
            String alt = rawRun.isEmpty() ? null : phraseQuery(rawRun, raw);
            if (q != null && alt != null && !alt.equals(q)) q = "(" + q + ") | (" + alt + ")";
            if (q != null && !out.contains(q)) out.add(q);
        }
        return out;
    }

    /**
     * Cụm {@code run} theo vị trí trong {@code raw}: tìm lần lượt từng từ, các từ đứng liền nhau nối {@code <->}, các
     * nhóm nối {@code &}. Không tìm được theo thứ tự (alias đổi chữ) → nối cả cụm bằng {@code <->}.
     */
    static String phraseQuery(List<String> run, List<String> raw) {
        List<String> words = run.stream().filter(w -> w.matches("[a-z0-9]+")).toList();
        if (words.isEmpty()) return null;
        List<List<String>> groups = new ArrayList<>();
        int at = -2;
        for (String w : words) {
            int i = raw.subList(Math.max(at + 1, 0), raw.size()).indexOf(w);
            if (i < 0) return String.join(" <-> ", words);
            i += Math.max(at + 1, 0);
            if (i != at + 1 || groups.isEmpty()) groups.add(new ArrayList<>());
            groups.getLast().add(w);
            at = i;
        }
        List<String> parts = groups.stream().map(g -> String.join(" <-> ", g)).toList();
        return parts.size() == 1 ? parts.getFirst() : String.join(" & ", parts);
    }

    /** Từ của {@code text} chỉ bỏ dấu + chữ thường (không alias, không bỏ cụm nhiễu) — như {@code f_unaccent} + 'simple'. */
    private static List<String> unaccentedWords(String text) {
        String s = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFD);
        s = MARKS.matcher(s).replaceAll("").replace('đ', 'd').replace('Đ', 'D').toLowerCase(Locale.ROOT);
        return java.util.Arrays.stream(NON_WORD.matcher(s).replaceAll(" ").strip().split(" "))
            .filter(w -> !w.isEmpty()).toList();
    }

    /** Từ khoá cho FTS (chỉ [a-z0-9], đã bỏ từ dừng, không trùng), tối đa {@code max} từ. */
    public static List<String> keywords(String plain, int max) {
        Set<String> out = new LinkedHashSet<>();
        for (String w : plain.split(" ")) {
            if (w.isEmpty() || STOP.contains(w)) continue;
            out.add(w);
            if (out.size() >= max) break;
        }
        return new ArrayList<>(out);
    }
}
