package vn.smarttravel.place.seed;

import vn.smarttravel.place.domain.PlaceRules;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Kiểm tra dữ liệu seed trước khi ghi DB; gom mọi lỗi để sửa một lần. Hàm thuần, không đụng DB. */
public final class SeedValidator {

    // Khung toạ độ cho phép (docs/PARAMS.md): bắt lỗi đảo lat/lng hay gõ sai dấu thập phân.
    static final double MIN_LAT = 15.40, MAX_LAT = 16.25, MIN_LNG = 107.80, MAX_LNG = 108.80;

    private static final Pattern SLUG = Pattern.compile("^[a-z0-9]+(-[a-z0-9]+)*$");
    private static final Set<String> ZONES =Set.of("TRUNG_TAM", "NAM", "BA_NA", "MY_SON", "CU_LAO_CHAM");
    private static final Set<String> CATEGORIES = Set.of("ATTRACTION", "FOOD", "CAFE", "HOTEL", "ACTIVITY", "SHOPPING");
    private static final Set<String> PRICE_TYPES =
        Set.of("TICKET_ADULT", "TICKET_CHILD", "MEAL_PER_PERSON", "ROOM_PER_NIGHT", "SERVICE");

    /** Giới hạn cho highlights/tips (mỗi danh sách) và độ dài mỗi dòng; số ảnh phụ tối đa. */
    static final int MAX_LIST_ITEMS = 6, MAX_ITEM_LENGTH = 200, MAX_IMAGES = 10;

    private SeedValidator() {}

    /** Ném IllegalStateException liệt kê tất cả lỗi nếu có. */
    public static void validate(SeedData d) {
        List<String> errors = collect(d);
        if (!errors.isEmpty()) {
            throw new IllegalStateException("Dữ liệu seed không hợp lệ (" + errors.size() + " lỗi):\n - "
                + String.join("\n - ", errors));
        }
    }

    static List<String> collect(SeedData d) {
        List<String> e = new ArrayList<>();
        Set<String> areaSlugs = new HashSet<>();
        Set<String> tagSlugs = new HashSet<>();
        Set<String> placeSlugs = new HashSet<>();

        if (d.areas() == null || d.areas().isEmpty()) e.add("areas rỗng");
        if (d.tags() == null || d.tags().isEmpty()) e.add("tags rỗng");
        if (d.places() == null || d.places().isEmpty()) e.add("places rỗng");
        if (!e.isEmpty()) return e;

        for (var a : d.areas()) {
            String w = "area " + a.slug();
            slug(e, w, a.slug(), areaSlugs);
            if (blank(a.name())) e.add(w + ": thiếu name");
            if (a.zone() == null || !ZONES.contains(a.zone())) e.add(w + ": zone không hợp lệ: " + a.zone());
            coords(e, w, a.lat(), a.lng());
        }
        for (var t : d.tags()) {
            String w = "tag " + t.slug();
            slug(e, w, t.slug(), tagSlugs);
            if (blank(t.name())) e.add(w + ": thiếu name");
        }
        for (var p : d.places()) {
            String w = "place " + p.slug();
            slug(e, w, p.slug(), placeSlugs);
            if (PlaceRules.RESERVED_SLUGS.contains(p.slug())) e.add(w + ": slug trùng đường dẫn API (dành riêng)");
            if (blank(p.name())) e.add(w + ": thiếu name");
            if (p.category() == null || !CATEGORIES.contains(p.category())) e.add(w + ": category không hợp lệ: " + p.category());
            if (p.area() == null || !areaSlugs.contains(p.area())) e.add(w + ": area không tồn tại: " + p.area());
            coords(e, w, p.lat(), p.lng());
            if (p.avgVisitMinutes() <= 0) e.add(w + ": avgVisitMinutes phải > 0");
            if (p.priceLevel() < 1 || p.priceLevel() > 4) e.add(w + ": priceLevel phải trong 1..4");
            if (p.tags() == null) {
                e.add(w + ": thiếu tags (dùng [] nếu không có)");
            } else {
                Set<String> seen = new HashSet<>();
                for (String t : p.tags()) {
                    if (!tagSlugs.contains(t)) e.add(w + ": tag không tồn tại: " + t);
                    if (!seen.add(t)) e.add(w + ": tag trùng: " + t);
                }
            }
            if (p.prices() == null) {
                e.add(w + ": thiếu prices (dùng [] nếu không có)");
            } else {
                for (var pr : p.prices()) price(e, w, pr);
            }
            if (p.hours() != null) hours(e, w, p.hours());
            if (p.imageUrl() != null && !PlaceRules.isSafeImageUrl(p.imageUrl())) {
                e.add(w + ": imageUrl không hợp lệ: " + p.imageUrl());
            }
            if (p.imagesOrEmpty().size() > MAX_IMAGES) e.add(w + ": images tối đa " + MAX_IMAGES);
            for (String url : p.imagesOrEmpty()) {
                if (!PlaceRules.isSafeImageUrl(url)) e.add(w + ": images có URL không hợp lệ: " + url);
            }
            textList(e, w, "highlights", p.highlightsOrEmpty());
            textList(e, w, "tips", p.tipsOrEmpty());
        }
        return e;
    }

    private static void textList(List<String> e, String w, String field, List<String> items) {
        if (items.size() > MAX_LIST_ITEMS) e.add(w + ": " + field + " tối đa " + MAX_LIST_ITEMS + " dòng");
        for (String s : items) {
            if (blank(s)) e.add(w + ": " + field + " có dòng rỗng");
            else if (s.length() > MAX_ITEM_LENGTH) e.add(w + ": " + field + " có dòng dài quá " + MAX_ITEM_LENGTH + " ký tự");
        }
    }

    private static void price(List<String> e, String w, SeedData.PriceSeed pr) {
        String pw = w + " price '" + pr.label() + "'";
        if (pr.type() == null || !PRICE_TYPES.contains(pr.type())) e.add(pw + ": type không hợp lệ: " + pr.type());
        if (blank(pr.label())) e.add(w + ": price thiếu label");
        if (pr.minVnd() < 0) e.add(pw + ": minVnd < 0");
        if (pr.minVnd() > pr.maxVnd()) e.add(pw + ": minVnd > maxVnd");
        try {
            LocalDate.parse(pr.surveyedAt());
        } catch (DateTimeParseException | NullPointerException ex) {
            e.add(pw + ": surveyedAt không phải yyyy-MM-dd: " + pr.surveyedAt());
        }
    }

    private static void hours(List<String> e, String w, SeedData.HoursSeed h) {
        if (h.days() == null || h.days().isEmpty()) {
            e.add(w + ": hours.days rỗng");
        } else {
            Set<Integer> seen = new HashSet<>();
            for (int day : h.days()) {
                if (day < 1 || day > 7) e.add(w + ": hours.days ngoài 1..7: " + day);
                if (!seen.add(day)) e.add(w + ": hours.days trùng: " + day);
            }
        }
        try {
            LocalTime open = LocalTime.parse(h.open());
            LocalTime close = LocalTime.parse(h.close());
            // close < open = mở qua đêm (OpeningHours hỗ trợ); open == close không rõ nghĩa nên cấm.
            if (open.equals(close)) e.add(w + ": hours.open trùng hours.close (" + h.open() + ")");
        } catch (DateTimeParseException | NullPointerException ex) {
            e.add(w + ": hours.open/close không phải HH:mm: " + h.open() + " – " + h.close());
        }
    }

    private static void slug(List<String> e, String w, String slug, Set<String> seen) {
        if (slug == null || !SLUG.matcher(slug).matches()) e.add(w + ": slug không hợp lệ: " + slug);
        else if (!seen.add(slug)) e.add(w + ": slug trùng");
    }

    private static void coords(List<String> e, String w, double lat, double lng) {
        if (lat < MIN_LAT || lat > MAX_LAT || lng < MIN_LNG || lng > MAX_LNG) {
            e.add(w + ": toạ độ ngoài khung Đà Nẵng (lat " + lat + ", lng " + lng + ")");
        }
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
