package vn.smarttravel.place.dto;

import java.util.List;

/** Tham số đã kiểm tra của GET /places. `q` đã chuẩn hoá (NFC, chữ thường, alias) hoặc null; `indoor` null = không lọc. */
public record PlaceQuery(
    String q, String category, String area, List<String> tags, Long priceMax, Double ratingMin,
    Boolean indoor, Sort sort, int page, int size) {

    public enum Sort { RELEVANCE, RATING, PRICE, PRICE_DESC }
}
