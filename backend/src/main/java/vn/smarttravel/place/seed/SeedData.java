package vn.smarttravel.place.seed;

import java.util.List;

/** Dữ liệu seed đọc từ resources/seed/*.json. Ngày/giờ để dạng chuỗi và được SeedValidator kiểm tra. */
public record SeedData(List<AreaSeed> areas, List<TagSeed> tags, List<PlaceSeed> places) {

    public record AreaSeed(String slug, String name, String zone, double lat, double lng) {}

    public record TagSeed(String slug, String name) {}

    public record PriceSeed(String type, String label, long minVnd, long maxVnd, String surveyedAt) {}

    /** Một khung giờ áp dụng cho các thứ trong `days` (1 = thứ Hai … 7 = Chủ nhật). */
    public record HoursSeed(List<Integer> days, String open, String close) {}

    public record PlaceSeed(
        String slug,
        String name,
        String category,
        String area,
        List<String> tags,
        String address,
        double lat,
        double lng,
        String description,
        int avgVisitMinutes,
        int priceLevel,
        String imageUrl,
        String imageCredit,
        List<PriceSeed> prices,
        HoursSeed hours,
        // V4 (D5), đều tuỳ chọn: thiếu = ngoài trời / không có.
        Boolean indoor,
        List<String> images,
        List<String> highlights,
        List<String> tips) {

        public boolean isIndoor() {
            return Boolean.TRUE.equals(indoor);
        }

        public List<String> imagesOrEmpty() {
            return images == null ? List.of() : images;
        }

        public List<String> highlightsOrEmpty() {
            return highlights == null ? List.of() : highlights;
        }

        public List<String> tipsOrEmpty() {
            return tips == null ? List.of() : tips;
        }
    }
}
