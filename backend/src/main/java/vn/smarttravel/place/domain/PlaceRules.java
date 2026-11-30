package vn.smarttravel.place.domain;

import java.util.Set;
import java.util.regex.Pattern;

/** Quy tắc dữ liệu địa điểm dùng chung cho seed và (sau này) form admin. */
public final class PlaceRules {

    private PlaceRules() {}

    /** Trùng đoạn đường dẫn cố định dưới /api/v1/places/ nên không dùng làm slug địa điểm. */
    public static final Set<String> RESERVED_SLUGS = Set.of("autocomplete");

    /** Ảnh của site: /images/..., chỉ chữ thường, số, '/', '_', '.', '-' và không có "..". */
    private static final Pattern LOCAL_IMAGE = Pattern.compile("^/images/(?!.*\\.\\.)[a-z0-9/_.-]+$");
    /** Ảnh ngoài: https có host, không có khoảng trắng hay '\' (trình duyệt đổi '\' thành '/'). */
    private static final Pattern REMOTE_IMAGE = Pattern.compile("^https://[A-Za-z0-9.-]+(:\\d+)?/[^\\s\\\\]*$");

    /**
     * URL ảnh an toàn để đưa vào &lt;img src&gt;: chặn "javascript:", http, "//host" và "/\host" (cả hai đều được
     * trình duyệt hiểu là URL tới host khác). Dùng cho seed và form admin.
     */
    public static boolean isSafeImageUrl(String url) {
        return url != null && url.length() <= 500
            && (LOCAL_IMAGE.matcher(url).matches() || REMOTE_IMAGE.matcher(url).matches());
    }
}
