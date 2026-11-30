package vn.smarttravel.ai.chat;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Hậu kiểm số tiền trong câu trả lời (docs/TECH.md 7.3 bước 9). Mỗi số tiền (có đơn vị đ/đồng/vnd/k/nghìn/ngàn/
 * triệu/tr) được đổi ra VND; số nào không nằm trong khoảng [min, max] (±1%) của một giá trong FACTS thì bị báo.
 * Hàm thuần.
 */
public final class PriceAudit {

    private PriceAudit() {}

    public record Range(long minVnd, long maxVnd) {}

    /** Tối đa chừng này số tiền sai được báo (câu trả lời dài vô lý vẫn không phình cảnh báo). */
    public static final int MAX_REPORTED = 5;
    static final double TOLERANCE = 0.01;

    /** Số có nhóm nghìn: cùng một loại dấu ngăn trong cả số (. , dấu cách, NBSP, NNBSP). */
    private static final String GROUPED_NUM = "\\d{1,3}(?:\\.\\d{3})+|\\d{1,3}(?:,\\d{3})+|\\d{1,3}(?:[ \u00A0\u202F]\\d{3})+";
    private static final String NUM = "(" + GROUPED_NUM + "|\\d+(?:[.,]\\d+)?)";
    private static final String UNIT = "(đồng|vnđ|vnd|đ|₫|nghìn|ngàn|triệu|tr|k)(?![\\p{L}\\d])";
    private static final Pattern RANGE = Pattern.compile(
        NUM + "\\s*(?:–|—|-|~|đến|tới)\\s*" + NUM + "\\s*" + UNIT, Pattern.UNICODE_CASE | Pattern.CASE_INSENSITIVE);
    private static final Pattern SINGLE = Pattern.compile(
        "(?<![\\d.,])" + NUM + "\\s*" + UNIT, Pattern.UNICODE_CASE | Pattern.CASE_INSENSITIVE);
    private static final Pattern GROUPED = Pattern.compile(GROUPED_NUM);

    public record Amount(String text, long vnd) {}

    /** Mọi số tiền trong {@code text}, theo thứ tự xuất hiện. Hai đầu của "150.000–200.000 đ" đều được lấy. */
    public static List<Amount> amounts(String text) {
        String s = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFC);
        List<Amount> out = new ArrayList<>();
        boolean[] used = new boolean[s.length() + 1];
        Matcher r = RANGE.matcher(s);
        while (r.find()) {
            long mult = multiplier(r.group(3));
            add(out, r.group(1) + " " + r.group(3), r.group(1), mult);
            add(out, r.group(2) + " " + r.group(3), r.group(2), mult);
            for (int i = r.start(); i < r.end(); i++) used[i] = true;
        }
        Matcher m = SINGLE.matcher(s);
        while (m.find()) {
            if (used[m.start()]) continue;
            add(out, m.group().strip(), m.group(1), multiplier(m.group(2)));
        }
        return out;
    }

    private static void add(List<Amount> out, String text, String number, long mult) {
        BigDecimal n;
        if (GROUPED.matcher(number).matches()) {
            n = new BigDecimal(number.replaceAll("\\D", ""));
        } else {
            n = new BigDecimal(number.replace(',', '.'));
        }
        BigDecimal v = n.multiply(BigDecimal.valueOf(mult)).setScale(0, RoundingMode.HALF_UP);
        if (v.compareTo(BigDecimal.valueOf(Long.MAX_VALUE / 2)) > 0) return; // số vô lý: bỏ, không tràn long
        out.add(new Amount(text, v.longValueExact()));
    }

    private static long multiplier(String unit) {
        return switch (unit.toLowerCase(Locale.ROOT)) {
            case "k", "nghìn", "ngàn" -> 1_000L;
            case "triệu", "tr" -> 1_000_000L;
            default -> 1L;
        };
    }

    /** Văn bản (đã cắt gọn) của các số tiền không khớp khoảng nào trong {@code allowed}, không trùng, tối đa 5. */
    public static List<String> mismatches(String answer, List<Range> allowed) {
        Set<String> out = new LinkedHashSet<>();
        for (Amount a : amounts(answer)) {
            if (!matches(a.vnd(), allowed)) out.add(a.text());
            if (out.size() >= MAX_REPORTED) break;
        }
        return List.copyOf(out);
    }

    static boolean matches(long vnd, List<Range> allowed) {
        for (Range r : allowed) {
            if (vnd >= r.minVnd() * (1 - TOLERANCE) && vnd <= r.maxVnd() * (1 + TOLERANCE)) return true;
        }
        return false;
    }
}
