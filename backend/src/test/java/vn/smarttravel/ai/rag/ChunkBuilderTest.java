package vn.smarttravel.ai.rag;

import org.junit.jupiter.api.Test;
import vn.smarttravel.ai.rag.ChunkBuilder.Hours;
import vn.smarttravel.ai.rag.ChunkBuilder.PlaceDoc;
import vn.smarttravel.ai.rag.ChunkBuilder.Price;
import vn.smarttravel.ai.rag.ChunkBuilder.ReviewDoc;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChunkBuilderTest {

    static Hours h(int dow, String open, String close) {
        return new Hours(dow, LocalTime.parse(open), LocalTime.parse(close));
    }

    static PlaceDoc place(String description, List<Hours> hours, List<Price> prices) {
        return new PlaceDoc(7, "Bà Nà Hills", "ATTRACTION", "Bà Nà", "Hoà Ninh, Hoà Vang",
            List.of("Gia đình", "Ngắm cảnh"), hours, prices, description, List.of("Cầu Vàng"), List.of("Mang áo khoác"));
    }

    static String words(int n, String prefix) {
        return IntStream.range(0, n).mapToObj(i -> prefix + i).collect(Collectors.joining(" "));
    }

    @Test
    void placeChunkHasHeaderFieldsAndDescription() {
        var prices = List.of(
            new Price("TICKET_ADULT", "Vé người lớn", 900_000, 950_000, LocalDate.of(2026, 10, 1)),
            new Price("TICKET_CHILD", "Vé trẻ em", 750_000, 750_000, LocalDate.of(2026, 11, 9)));
        var hours = IntStream.rangeClosed(1, 7).mapToObj(d -> h(d, "07:00", "17:30")).toList();
        List<RagChunk> chunks = ChunkBuilder.placeChunks(place("Khu du lịch trên núi.", hours, prices));

        assertThat(chunks).hasSize(1);
        RagChunk c = chunks.getFirst();
        assertThat(c.sourceType()).isEqualTo("PLACE");
        assertThat(c.sourceKey()).isEqualTo("PLACE:7:1");
        assertThat(c.placeId()).isEqualTo(7L);
        assertThat(c.content()).isEqualTo("""
            Bà Nà Hills — điểm tham quan — khu Bà Nà, Đà Nẵng.
            Địa chỉ: Hoà Ninh, Hoà Vang.
            Tag: Gia đình, Ngắm cảnh.
            Giờ mở cửa: hằng ngày 07:00–17:30.
            Giá: Vé người lớn: 900.000–950.000 đ/người lớn; Vé trẻ em: 750.000 đ/trẻ em (khảo sát 11/2026).
            Điểm nổi bật: Cầu Vàng.
            Lưu ý: Mang áo khoác.
            Khu du lịch trên núi.""");
        assertThat(c.contentHash()).hasSize(64).isEqualTo(new RagChunk("X", "k", null, c.content()).contentHash());
    }

    @Test
    void missingDataIsStatedNotOmitted() {
        var p = new PlaceDoc(1, "Quán A", "FOOD", "Hải Châu", null, List.of(), List.of(), List.of(), null,
            List.of(), List.of());
        assertThat(ChunkBuilder.placeChunks(p).getFirst().content()).isEqualTo("""
            Quán A — quán ăn — khu Hải Châu, Đà Nẵng.
            Giờ mở cửa: chưa có dữ liệu.
            Giá: chưa có dữ liệu.""");
    }

    @Test
    void hoursGroupConsecutiveDaysAndListClosedDays() {
        var hours = new ArrayList<Hours>();
        for (int d = 1; d <= 5; d++) hours.add(h(d, "08:00", "17:00"));
        hours.add(h(6, "07:00", "21:00"));
        assertThat(ChunkBuilder.hoursText(hours)).isEqualTo("T2–T6 08:00–17:00; T7 07:00–21:00; nghỉ CN");
        assertThat(ChunkBuilder.hoursText(List.of(h(2, "18:00", "02:00"), h(4, "18:00", "02:00"))))
            .isEqualTo("T3 18:00–02:00; T5 18:00–02:00; nghỉ T2, T4, T6, T7, CN");
    }

    @Test
    void longDescriptionSplitsInTwoWithHeaderRepeated() {
        String desc = words(351, "w");
        List<RagChunk> chunks = ChunkBuilder.placeChunks(place(desc, List.of(), List.of()));
        assertThat(chunks).extracting(RagChunk::sourceKey).containsExactly("PLACE:7:1", "PLACE:7:2");
        String head = ChunkBuilder.placeHeader(place(desc, List.of(), List.of()));
        assertThat(chunks.get(0).content()).startsWith(head + "\nw0 ").endsWith(" w175");
        assertThat(chunks.get(1).content()).startsWith(head + "\nw176 ").endsWith(" w350");

        assertThat(ChunkBuilder.placeChunks(place(words(350, "w"), List.of(), List.of()))).hasSize(1);
    }

    @Test
    void reviewsChunkTakesFiveLongestKeepsRecencyOrderAndTruncates() {
        List<ReviewDoc> recent = new ArrayList<>();
        recent.add(new ReviewDoc(10, 5, "ngắn"));                       // mới nhất, ngắn → bị loại
        recent.add(new ReviewDoc(9, 4, "x".repeat(400)));               // dài nhất → cắt 300 ký tự
        recent.add(new ReviewDoc(8, 3, "dòng một\n\n  dòng hai rất dài hơn"));
        recent.add(new ReviewDoc(7, 5, "review số bảy khá dài đấy"));
        recent.add(new ReviewDoc(6, 2, "review số sáu cũng dài"));
        recent.add(new ReviewDoc(5, 1, "review năm dài vừa"));
        recent.add(new ReviewDoc(4, 5, "a"));

        List<RagChunk> chunks = ChunkBuilder.reviewsChunk(7, "Bà Nà Hills", 4.256, 12, recent);
        assertThat(chunks).hasSize(1);
        RagChunk c = chunks.getFirst();
        assertThat(c.sourceKey()).isEqualTo("REVIEWS:7");
        assertThat(c.sourceType()).isEqualTo("REVIEWS");
        assertThat(c.content()).isEqualTo("Đánh giá của du khách về Bà Nà Hills: điểm trung bình 4,3/5 từ 12 đánh giá.\n"
            + "- (4/5) " + "x".repeat(300) + "…\n"
            + "- (3/5) dòng một dòng hai rất dài hơn\n"
            + "- (5/5) review số bảy khá dài đấy\n"
            + "- (2/5) review số sáu cũng dài\n"
            + "- (1/5) review năm dài vừa");
        assertThat(ChunkBuilder.reviewsChunk(7, "X", 0, 0, List.of())).isEmpty();
    }

    @Test
    void reviewsOnlyLookAtRecentPool() {
        List<ReviewDoc> recent = new ArrayList<>();
        for (int i = 0; i < 20; i++) recent.add(new ReviewDoc(100 - i, 4, "ngắn " + i));
        recent.add(new ReviewDoc(1, 5, "review cũ rất rất rất rất rất rất dài nằm ngoài nhóm gần đây"));
        assertThat(ChunkBuilder.reviewsChunk(1, "X", 4, 21, recent).getFirst().content()).doesNotContain("cũ");
    }

    @Test
    void truncateDoesNotSplitEmoji() {
        String s = "ab😀😀";
        assertThat(ChunkBuilder.truncate(s, 3)).isEqualTo("ab😀…");
        assertThat(ChunkBuilder.truncate(s, 4)).isEqualTo(s);
    }

    @Test
    void guideEachSecondLevelHeadingIsAChunk() {
        String md = """
            # Di chuyển
            <!-- ghi chú bị bỏ -->
            Đoạn mở đầu bị bỏ.

            ## Sân bay
            Gần trung tâm.
            Đi taxi.

            ## Trống

            ## Bà Nà
            Đi xe.
            """;
        List<RagChunk> chunks = ChunkBuilder.guideChunks("di-chuyen", md);
        assertThat(chunks).extracting(RagChunk::sourceKey).containsExactly("GUIDE:di-chuyen#1", "GUIDE:di-chuyen#2");
        assertThat(chunks).allSatisfy(c -> {
            assertThat(c.placeId()).isNull();
            assertThat(c.sourceType()).isEqualTo("GUIDE");
        });
        assertThat(chunks.get(0).content()).isEqualTo("Di chuyển — Sân bay\nGần trung tâm.\nĐi taxi.");
        assertThat(chunks.get(1).content()).isEqualTo("Di chuyển — Bà Nà\nĐi xe.");
    }

    @Test
    void guideRejectsBadFileNameOrMissingTitle() {
        assertThatThrownBy(() -> ChunkBuilder.guideChunks("Bad Name", "# T\n## A\nx"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ChunkBuilder.guideChunks("x".repeat(61), "# T\n## A\nx"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ChunkBuilder.guideChunks("ok", "## A\nx"))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void pricesCarryUnitByType() {
        LocalDate d = LocalDate.of(2026, 11, 11);
        assertThat(ChunkBuilder.pricesText(List.of(
            new Price("ROOM_PER_NIGHT", "Phòng tiêu chuẩn", 2_000_000, 3_500_000, d),
            new Price("MEAL_PER_PERSON", "Bánh xèo", 80_000, 150_000, d),
            new Price("SERVICE", "Thang máy", 15_000, 15_000, d))))
            .isEqualTo("Phòng tiêu chuẩn: 2.000.000–3.500.000 đ/phòng/đêm; Bánh xèo: 80.000–150.000 đ/người; "
                + "Thang máy: 15.000 đ (dịch vụ tuỳ chọn) (khảo sát 11/2026).");
    }

    @Test
    void guideWithByteOrderMarkStillParses() {
        List<RagChunk> chunks = ChunkBuilder.guideChunks("bom", "\uFEFF# Tiêu đề\r\n## A\r\nNội dung\r\n");
        assertThat(chunks).extracting(RagChunk::content).containsExactly("Tiêu đề — A\nNội dung");
    }

    static Resource guide(String file, String md) {
        return new ByteArrayResource(md.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return file;
            }
        };
    }

    @Test
    void brokenGuideFileIsSkippedOthersStillLoad() {
        List<RagChunk> chunks = RagIndexer.loadGuides(new Resource[] {
            guide("b-hong.md", "## Thiếu tiêu đề\nx"),
            guide("Sai Ten.md", "# T\n## A\nx"),
            guide("a-tot.md", "# Tốt\n## A\nx"),
            guide("c-tot.md", "\uFEFF# Tốt 2\n## B\ny"),
        });
        assertThat(chunks).extracting(RagChunk::sourceKey).containsExactly("GUIDE:a-tot#1", "GUIDE:c-tot#1");
    }

    /** Bài đóng gói phải parse được hết (loadGuides chỉ WARN rồi bỏ qua bài lỗi, nên kiểm từng file ở đây). */
    @Test
    void bundledGuidesParse() throws Exception {
        Resource[] files = new PathMatchingResourcePatternResolver().getResources(RagIndexer.GUIDE_PATTERN);
        assertThat(files).hasSizeGreaterThanOrEqualTo(2);
        int total = 0;
        for (Resource f : files) {
            String name = f.getFilename();
            List<RagChunk> chunks = ChunkBuilder.guideChunks(name.substring(0, name.length() - 3),
                f.getContentAsString(StandardCharsets.UTF_8));
            assertThat(chunks).as(name).isNotEmpty();
            total += chunks.size();
        }
        List<RagChunk> guides = RagIndexer.loadGuides();
        assertThat(guides).hasSize(total).hasSizeGreaterThanOrEqualTo(8);
        assertThat(guides).allSatisfy(g -> assertThat(g.sourceKey().length()).isLessThanOrEqualTo(100));
    }
}
