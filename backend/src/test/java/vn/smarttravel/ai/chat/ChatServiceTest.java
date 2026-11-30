package vn.smarttravel.ai.chat;

import org.junit.jupiter.api.Test;
import vn.smarttravel.common.error.ApiException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChatServiceTest {

    @Test
    void rrfRewardsChunksFoundByBothLists() {
        // 3 đứng đầu cả hai danh sách; 1 chỉ đứng đầu vector; 5 hạng 2 ở cả hai > 1 hạng 1 ở một danh sách
        assertThat(ChatService.rrf(List.of(3L, 5L, 1L), List.of(3L, 5L, 9L)))
            .containsExactly(3L, 5L, 1L, 9L);
        assertThat(ChatService.rrf(List.of(), List.of(7L, 2L))).containsExactly(7L, 2L);
        // hoà điểm → id nhỏ trước
        assertThat(ChatService.rrf(List.of(8L), List.of(4L))).containsExactly(4L, 8L);
    }

    @Test
    void messageIsNormalisedAndLimited() {
        assertThat(ChatService.validMessage("  Ba\u0300 Na\u0300?  ")).isEqualTo("Bà Nà?");
        assertThat(ChatService.validMessage("dòng 1\ndòng\t2")).isEqualTo("dòng 1\ndòng\t2");
        assertThat(ChatService.validMessage("😀".repeat(500))).hasSize(1000);
        assertThatThrownBy(() -> ChatService.validMessage("😀".repeat(501))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> ChatService.validMessage(" \n ")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> ChatService.validMessage(null)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> ChatService.validMessage("a\u0000b")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> ChatService.validMessage("a\u2028b")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> ChatService.validMessage("x".repeat(2001))).isInstanceOf(ApiException.class);
        for (String bad : List.of("\u202E", "\u2066", "\u2069", "\u200F", "\u061C", "\uFEFF")) {
            assertThatThrownBy(() -> ChatService.validMessage("a" + bad + "b")).as("U+%04X", (int) bad.charAt(0))
                .isInstanceOf(ApiException.class);
        }
        // ZWJ trong emoji ghép vẫn được
        assertThat(ChatService.validMessage("gia đình 👨\u200D👩\u200D👧")).contains("\u200D");
    }

    private static boolean factsOnly(String q, String name, String... labels) {
        String plain = ChatText.plain(q);
        return ChatService.factsOnly(ChatText.intents(plain), plain, name == null ? List.of() : List.of(name),
            List.of(labels));
    }

    @Test
    void factsOnlyWhenNothingButPriceOrHoursOfTheKnownPlace() {
        String bana = "Bà Nà Hills";
        String[] banaLabels = {"Vé người lớn (đã gồm cáp treo)", "Vé trẻ em 1m–1,4m (đã gồm cáp treo)"};
        assertThat(factsOnly("Giá vé Bà Nà Hills bao nhiêu?", bana, banaLabels)).isTrue();
        assertThat(factsOnly("Bana mở cửa mấy giờ", bana, banaLabels)).isTrue();
        assertThat(factsOnly("Còn giờ mở cửa thì sao?", bana, banaLabels)).as("câu nối tiếp").isTrue();
        assertThat(factsOnly("Vé bao nhiêu tiền?", bana, banaLabels)).isTrue();
        // từ trong nhãn giá, "hôm nay", "Đà Nẵng", số: vẫn chỉ hỏi giá của Bà Nà
        assertThat(factsOnly("Giá vé người lớn Bà Nà?", bana, banaLabels)).isTrue();
        assertThat(factsOnly("Vé trẻ em Bà Nà bao nhiêu?", bana, banaLabels)).isTrue();
        assertThat(factsOnly("Giá vé Bà Nà hôm nay", bana, banaLabels)).isTrue();
        assertThat(factsOnly("Đà Nẵng giá vé Bà Nà", bana, banaLabels)).isTrue();
        assertThat(factsOnly("Mua vé Bà Nà giá bao nhiêu?", bana, banaLabels)).isTrue();
        assertThat(factsOnly("Giá phòng 1 đêm bao nhiêu?", "Novotel Danang Premier Han River",
            "Phòng tiêu chuẩn (tham khảo)")).isTrue();
        // hỏi giá thứ khác → vẫn truy hồi
        assertThat(factsOnly("Khách sạn gần Cầu Rồng giá bao nhiêu?", "Cầu Rồng")).isFalse();
        assertThat(factsOnly("Thuê xe máy giá bao nhiêu một ngày?", bana, banaLabels)).isFalse();
        assertThat(factsOnly("Đi taxi từ sân bay về trung tâm hết bao nhiêu tiền?", bana, banaLabels)).isFalse();
        assertThat(factsOnly("Đi Bà Nà bằng phương tiện gì", bana, banaLabels)).isFalse();
        assertThat(factsOnly("Giá vé Bà Nà Hills bao nhiêu?", null)).as("không có địa điểm").isFalse();
        // từ lẻ của tên không bị bỏ: "an" (Hội An) vẫn là "ăn"
        String hoiAn = "Phố cổ Hội An";
        String hoiAnLabel = "Vé tham quan (tham quan một số điểm trong phố cổ)";
        assertThat(factsOnly("Tiền ăn thì sao?", hoiAn, hoiAnLabel)).isFalse();
        assertThat(factsOnly("Hội An tiền ăn bao nhiêu?", hoiAn, hoiAnLabel)).isFalse();
        assertThat(factsOnly("Vé Hội An bao nhiêu?", hoiAn, hoiAnLabel)).isTrue();
        assertThat(factsOnly("Mì Quảng Bà Mua giá bao nhiêu?", "Mì Quảng Bà Mua", "Một tô mì Quảng")).isTrue();
        // "máy bay", "chợ đêm" là nội dung, không phải từ hỏi giá/giờ (review D14 vòng 6)
        assertThat(factsOnly("Giá vé máy bay bao nhiêu?", bana, banaLabels)).isFalse();
        assertThat(factsOnly("Chợ đêm mở cửa mấy giờ?", bana, banaLabels)).isFalse();
        assertThat(factsOnly("Thứ bảy Bà Nà mở cửa không?", bana, banaLabels)).isTrue();
        assertThat(factsOnly("Bà Nà mấy giờ đóng cửa?", bana, banaLabels)).isTrue();
        // "mất bao lâu" là nội dung (thời gian đi lại), không phải từ hỏi giá/giờ (review D14 vòng 8)
        assertThat(factsOnly("Bà Nà mở cửa mấy giờ, đi mất bao lâu?", bana, banaLabels)).isFalse();
        assertThat(factsOnly("Vé Bà Nà mất bao nhiêu tiền?", bana, banaLabels)).isTrue();
        // "đông (người)" là nội dung, cần truy hồi review (review D14 vòng 7)
        assertThat(factsOnly("Bà Nà mấy giờ mở cửa, có đông không?", bana, banaLabels)).isFalse();
        // tên có "Danang" vẫn được bỏ
        String novotel = "Novotel Danang Premier Han River";
        assertThat(factsOnly(novotel + " giá phòng bao nhiêu?", novotel, "Phòng tiêu chuẩn (tham khảo)")).isTrue();
        assertThat(factsOnly("Đường tới Mì Quảng Bà Mua giá bao nhiêu?", "Mì Quảng Bà Mua", "Một tô mì Quảng"))
            .isFalse();
    }

    @Test
    void priceOrHoursFollowUpsKeepThePreviousPlace() {
        java.util.function.BiPredicate<String, Boolean> inherits =
            (q, list) -> ChatService.inheritsFocus(ChatText.intents(ChatText.plain(q)), list);
        assertThat(inherits.test("Giờ mở cửa thế nào, có nên đi sớm không?", false)).isTrue();
        assertThat(inherits.test("Giá phòng 1 đêm bao nhiêu?", false)).isTrue();
        assertThat(inherits.test("Có nên đặt phòng trước không?", false)).as("RECOMMEND không có danh sách").isTrue();
        // đổi chủ đề thì không giữ, kể cả khi có hỏi giá/giờ (review D14 vòng 6)
        // thời tiết + hỏi giờ/giá vẫn giữ: cần giờ/giá của chính địa điểm đó (review D14 vòng 7)
        assertThat(inherits.test("Mấy giờ mở cửa, trời mưa có đi được không?", false)).isTrue();
        assertThat(inherits.test("Nếu trời mưa thì có mở cửa không?", false)).isTrue();
        assertThat(inherits.test("Quán cà phê ở Sơn Trà giá bao nhiêu?", true)).isFalse();
        assertThat(inherits.test("Lịch trình 3 ngày hết bao nhiêu tiền?", false)).isFalse();
        assertThat(inherits.test("Nhiệt độ về đêm bao nhiêu?", false)).isFalse();
        assertThat(inherits.test("Gợi ý quán ăn ngon ở Hải Châu", true)).isFalse();
        assertThat(inherits.test("Lên lịch trình 3 ngày 2 đêm", false)).isFalse();
        assertThat(inherits.test("Tháng 10 có mưa không", false)).isFalse();
    }

    @Test
    void weatherCodesHaveVietnameseText() {
        assertThat(ChatService.weatherText(0)).isEqualTo("trời quang");
        assertThat(ChatService.weatherText(63)).isEqualTo("mưa");
        assertThat(ChatService.weatherText(81)).isEqualTo("mưa rào");
        assertThat(ChatService.weatherText(95)).isEqualTo("dông");
    }
}
