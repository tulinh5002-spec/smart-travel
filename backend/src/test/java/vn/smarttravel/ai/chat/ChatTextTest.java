package vn.smarttravel.ai.chat;

import org.junit.jupiter.api.Test;
import vn.smarttravel.ai.chat.ChatText.Intent;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ChatTextTest {

    @Test
    void plainRemovesAccentsPunctuationAndAppliesAliases() {
        assertThat(ChatText.plain("Giá vé Bà Nà Hills bao nhiêu?")).isEqualTo("gia ve ba na hills bao nhieu");
        assertThat(ChatText.plain("ĐI BANA mấy ngày")).isEqualTo("di ba na may ngay");
        assertThat(ChatText.plain("  ")).isEmpty();
    }

    @Test
    void intentsFollowTheRules() {
        assertThat(ChatText.intents(ChatText.plain("Giá vé Bà Nà bao nhiêu?"))).containsExactly(Intent.PRICE);
        assertThat(ChatText.intents(ChatText.plain("Cầu Rồng mấy giờ phun lửa"))).containsExactly(Intent.HOURS);
        assertThat(ChatText.intents(ChatText.plain("Tháng 10 có mưa nhiều không")))
            .containsExactly(Intent.WEATHER);
        assertThat(ChatText.intents(ChatText.plain("Gợi ý quán ăn ngon ở Hải Châu")))
            .containsExactly(Intent.RECOMMEND);
        assertThat(ChatText.intents(ChatText.plain("Lên lịch trình 3 ngày 2 đêm")))
            .containsExactly(Intent.ITINERARY);
        assertThat(ChatText.intents(ChatText.plain("Xin chào"))).containsExactly(Intent.GENERAL);
        // một câu nhiều intent
        assertThat(ChatText.intents(ChatText.plain("Bà Nà mở cửa mấy giờ, vé bao nhiêu tiền?")))
            .containsExactlyInAnyOrder(Intent.PRICE, Intent.HOURS);
    }

    @Test
    void buyingIsNotWeatherAndBaoNhieuIsNotStorm() {
        assertThat(ChatText.intents(ChatText.plain("Nên mua quà gì ở chợ Hàn"))).doesNotContain(Intent.WEATHER);
        assertThat(ChatText.intents(ChatText.plain("Đi mua sắm ở đâu"))).doesNotContain(Intent.WEATHER);
        assertThat(ChatText.intents(ChatText.plain("Vé bao nhiêu"))).doesNotContain(Intent.WEATHER);
        assertThat(ChatText.intents(ChatText.plain("Mùa nào đẹp nhất"))).contains(Intent.WEATHER);
    }

    @Test
    void commonWordsDoNotTriggerIntents() {
        // "Đà Nẵng" không phải "nắng"
        assertThat(ChatText.intents(ChatText.plain("Lên lịch trình 3 ngày 2 đêm ở Đà Nẵng")))
            .containsExactly(Intent.ITINERARY);
        assertThat(ChatText.intents(ChatText.plain("Đặc sản Đà Nẵng là gì?"))).containsExactly(Intent.RECOMMEND);
        assertThat(ChatText.intents(ChatText.plain("Bãi biển nào đẹp nhất Đà Nẵng")))
            .containsExactly(Intent.GENERAL);
        assertThat(ChatText.intents(ChatText.plain("Trời nắng nóng nên đi đâu"))).contains(Intent.WEATHER);
        // "về", "gia đình" không phải giá vé
        assertThat(ChatText.intents(ChatText.plain("Kể về Bà Nà Hills"))).containsExactly(Intent.GENERAL);
        assertThat(ChatText.intents(ChatText.plain("Ngũ Hành Sơn có hợp cho gia đình không?")))
            .containsExactly(Intent.GENERAL);
        assertThat(ChatText.intents(ChatText.plain("Vé vào cổng Mỹ Sơn"))).containsExactly(Intent.PRICE);
        assertThat(ChatText.intents(ChatText.plain("Bà Nà giá thế nào"))).containsExactly(Intent.PRICE);
        // "quận" không phải "quán"
        assertThat(ChatText.intents(ChatText.plain("Bảo tàng Chăm ở quận nào"))).containsExactly(Intent.GENERAL);
    }

    @Test
    void muaAloneIsNotWeather() {
        assertThat(ChatText.intents(ChatText.plain("Mua đặc sản ở đâu ngon"))).containsExactly(Intent.RECOMMEND);
        assertThat(ChatText.intents(ChatText.plain("Múa rối nước ở đâu"))).containsExactly(Intent.RECOMMEND);
        assertThat(ChatText.intents(ChatText.plain("Mùa mưa ở Đà Nẵng kéo dài bao lâu?")))
            .containsExactly(Intent.WEATHER);
        assertThat(ChatText.intents(ChatText.plain("Hôm nay trời mưa không"))).containsExactly(Intent.WEATHER);
        assertThat(ChatText.intents(ChatText.plain("Quận Sơn Trà có gì chơi"))).containsExactly(Intent.RECOMMEND);
    }

    @Test
    void tienAndLucNaoAndBuyPhrasesDoNotMisfire() {
        // "phương tiện", "đầu tiên" không phải tiền; "lúc nào" không phải giờ mở cửa
        assertThat(ChatText.intents(ChatText.plain("Đi Bà Nà bằng phương tiện gì"))).containsExactly(Intent.GENERAL);
        assertThat(ChatText.intents(ChatText.plain("Lần đầu tiên đi Bà Nà cần chuẩn bị gì")))
            .containsExactly(Intent.GENERAL);
        assertThat(ChatText.intents(ChatText.plain("Bà Nà đẹp nhất lúc nào"))).containsExactly(Intent.GENERAL);
        assertThat(ChatText.intents(ChatText.plain("Đi Bà Nà hết bao nhiêu tiền"))).containsExactly(Intent.PRICE);
        // "còn bao nhiêu/bao lâu" không phải bão; các cụm mua hàng không phải mưa/mùa
        assertThat(ChatText.intents(ChatText.plain("Vé Bà Nà còn bao nhiêu"))).containsExactly(Intent.PRICE);
        assertThat(ChatText.intents(ChatText.plain("Còn bao lâu nữa thì Cầu Rồng phun lửa")))
            .containsExactly(Intent.GENERAL);
        assertThat(ChatText.intents(ChatText.plain("Đặc sản nào đáng mua nhất"))).containsExactly(Intent.RECOMMEND);
        // hỏi cách mua vé, không hỏi giá → GENERAL (vẫn truy hồi), quan trọng là không thành WEATHER
        assertThat(ChatText.intents(ChatText.plain("Có mua được vé Bà Nà online không")))
            .containsExactly(Intent.GENERAL);
        assertThat(ChatText.intents(ChatText.plain("Mua nhiều có được giảm giá không"))).containsExactly(Intent.PRICE);
        assertThat(ChatText.intents(ChatText.plain("Mua khô mực ở đâu"))).containsExactly(Intent.RECOMMEND);
        // vẫn nhận đúng thời tiết
        assertThat(ChatText.intents(ChatText.plain("Đà Nẵng có mưa nhiều không"))).containsExactly(Intent.WEATHER);
        assertThat(ChatText.intents(ChatText.plain("Mùa khô ở Đà Nẵng"))).containsExactly(Intent.WEATHER);
        assertThat(ChatText.intents(ChatText.plain("Sắp có bão không"))).containsExactly(Intent.WEATHER);
        assertThat(ChatText.intents(ChatText.plain("Trời đang mưa thì đi đâu"))).contains(Intent.WEATHER);
    }

    @Test
    void coBaoAndLanhNongAloneAreNotWeather() {
        assertThat(ChatText.intents(ChatText.plain("Đà Nẵng có bao nhiêu bãi biển?"))).doesNotContain(Intent.WEATHER);
        assertThat(ChatText.intents(ChatText.plain("Có bao nhiêu điểm tham quan"))).doesNotContain(Intent.WEATHER);
        assertThat(ChatText.intents(ChatText.plain("Giá vé Bà Nà có bao gồm buffet không")))
            .containsExactly(Intent.PRICE);
        assertThat(ChatText.intents(ChatText.plain("Bà Nà mở cửa lúc mấy giờ, có bao gồm vé cáp treo không")))
            .containsExactlyInAnyOrder(Intent.PRICE, Intent.HOURS);
        assertThat(ChatText.intents(ChatText.plain("Lãnh sự quán ở đâu"))).doesNotContain(Intent.WEATHER);
        assertThat(ChatText.intents(ChatText.plain("Nông trại ở đâu"))).doesNotContain(Intent.WEATHER);
        assertThat(ChatText.intents(ChatText.plain("Bánh xèo ăn nóng ở đâu ngon"))).doesNotContain(Intent.WEATHER);
        // vẫn nhận
        assertThat(ChatText.intents(ChatText.plain("Đà Nẵng có bão không"))).contains(Intent.WEATHER);
        assertThat(ChatText.intents(ChatText.plain("Bà Nà có lạnh không"))).contains(Intent.WEATHER);
        assertThat(ChatText.intents(ChatText.plain("Tháng 6 trời nóng lắm không"))).contains(Intent.WEATHER);
    }

    @Test
    void veWithNonMoneyUnitsIsNotPrice() {
        assertThat(ChatText.intents(ChatText.plain("Nhiệt độ về đêm bao nhiêu?"))).containsExactly(Intent.WEATHER);
        assertThat(ChatText.intents(ChatText.plain("Thời tiết về chiều bao nhiêu độ?")))
            .containsExactly(Intent.WEATHER);
        assertThat(ChatText.intents(ChatText.plain("Đi về hết bao nhiêu phút?"))).doesNotContain(Intent.PRICE);
        assertThat(ChatText.intents(ChatText.plain("Từ đó về Hội An bao nhiêu km?"))).doesNotContain(Intent.PRICE);
        assertThat(ChatText.intents(ChatText.plain("Vé Hội An bao nhiêu?"))).containsExactly(Intent.PRICE);
        // "bao nhiêu cho N người / người lớn" vẫn là hỏi giá (review D14 vòng 7)
        assertThat(ChatText.intents(ChatText.plain("Ở 2 đêm hết bao nhiêu cho 2 người?")))
            .containsExactly(Intent.PRICE);
        assertThat(ChatText.intents(ChatText.plain("Hết bao nhiêu cho 4 người?"))).containsExactly(Intent.PRICE);
        assertThat(ChatText.intents(ChatText.plain("Vé Bà Nà bao nhiêu người lớn?"))).containsExactly(Intent.PRICE);
        assertThat(ChatText.intents(ChatText.plain("Đi Bà Nà hết bao nhiêu tiền"))).containsExactly(Intent.PRICE);
    }

    @Test
    void nightsWithPriceIsNotItinerary() {
        assertThat(ChatText.intents(ChatText.plain("Giá phòng 1 đêm bao nhiêu?"))).containsExactly(Intent.PRICE);
        assertThat(ChatText.intents(ChatText.plain("Ở 2 đêm hết bao nhiêu tiền?"))).containsExactly(Intent.PRICE);
        assertThat(ChatText.intents(ChatText.plain("Đi 2 đêm thì nên ở đâu"))).contains(Intent.ITINERARY);
        assertThat(ChatText.intents(ChatText.plain("Lịch trình 3 ngày 2 đêm giá bao nhiêu")))
            .contains(Intent.ITINERARY, Intent.PRICE);
    }

    @Test
    void choIsNotMarketUnlessPhrase() {
        assertThat(ChatText.category(ChatText.plain("Gợi ý chỗ chơi cho trẻ em ở Sơn Trà")))
            .isEqualTo("ATTRACTION");
        assertThat(ChatText.category(ChatText.plain("Nên đi đâu chơi cho gia đình"))).isEqualTo("ATTRACTION");
        assertThat(ChatText.category(ChatText.plain("Gợi ý điểm tham quan cho người già")))
            .isEqualTo("ATTRACTION");
        assertThat(ChatText.category(ChatText.plain("Đi chợ Hàn mua gì"))).isEqualTo("SHOPPING");
    }

    @Test
    void categoryFromQuestion() {
        assertThat(ChatText.category(ChatText.plain("Ăn gì ở Hội An"))).isEqualTo("FOOD");
        assertThat(ChatText.category(ChatText.plain("Quán cà phê view đẹp"))).isEqualTo("CAFE");
        assertThat(ChatText.category(ChatText.plain("Khách sạn gần biển"))).isEqualTo("HOTEL");
        assertThat(ChatText.category(ChatText.plain("Mua quà lưu niệm ở chợ nào"))).isEqualTo("SHOPPING");
        assertThat(ChatText.category(ChatText.plain("Tham quan ở Sơn Trà"))).isEqualTo("ATTRACTION");
        // "Hội An" không bị hiểu là "ăn"
        assertThat(ChatText.category(ChatText.plain("Hội An có gì"))).isNull();
    }

    @Test
    void keywordsDropStopWordsAndDuplicates() {
        assertThat(ChatText.keywords(ChatText.plain("Mì Quảng ở đâu ngon, mì quảng nào ngon?"), 12))
            .containsExactly("mi", "quang", "dau", "ngon");
        assertThat(ChatText.keywords("a b c d e", 2)).containsExactly("b", "c");
    }

    @Test
    void nameRunsAreThePartOfTheNameInTheQuestion() {
        String bana = "Bà Nà Hills";
        assertThat(ChatText.nameRuns(ChatText.plain("Giá vé Bà Nà bao nhiêu?"), List.of(bana)))
            .containsExactly("ba <-> na");
        assertThat(ChatText.nameRuns(ChatText.plain("Giá vé Bà Nà Hills?"), List.of(bana, "Bà Nà Hills")))
            .containsExactly("ba <-> na <-> hills");
        // câu không nhắc tên → không có cụm (không kéo bài hướng dẫn)
        assertThat(ChatText.nameRuns(ChatText.plain("Còn giờ mở cửa thì sao?"), List.of(bana))).isEmpty();
        // từ lẻ của tên không đủ ("an" của Hội An)
        assertThat(ChatText.nameRuns(ChatText.plain("Tiền ăn bao nhiêu?"), List.of("Phố cổ Hội An"))).isEmpty();
        // "Danang" bị bỏ khi so với câu nhưng vẫn nằm giữa tên trong bài viết → tách cụm, nối & (review D14 vòng 10)
        String novotel = "Novotel Danang Premier Han River";
        assertThat(ChatText.nameRuns(ChatText.plain(novotel + " giá phòng?"), List.of(novotel)))
            .containsExactly("novotel & premier <-> han <-> river");
        assertThat(ChatText.nameRuns(ChatText.plain("Novotel Đà Nẵng Premier giá phòng?"), List.of(novotel)))
            .containsExactly("novotel & premier");
    }

    @Test
    void phraseQueryFollowsTheOriginalWordPositions() {
        assertThat(ChatText.phraseQuery(List.of("a", "c"), List.of("a", "b", "a", "c"))).isEqualTo("a & c");
        assertThat(ChatText.phraseQuery(List.of("a", "b"), List.of("x", "a", "b"))).isEqualTo("a <-> b");
        assertThat(ChatText.phraseQuery(List.of("b", "a"), List.of("a", "b", "a"))).isEqualTo("b <-> a");
        // alias đổi chữ, không tìm được theo thứ tự → nối cả cụm
        assertThat(ChatText.phraseQuery(List.of("ba", "na"), List.of("bana"))).isEqualTo("ba <-> na");
        assertThat(ChatText.phraseQuery(List.of("x-y"), List.of("x"))).isNull();
    }

    @Test
    void aliasedNameAlsoGetsTheOriginalSpelling() {
        // "Bana" bị alias thành "ba na": thêm cụm theo chữ gốc (review D14 vòng 11)
        String name = "Sun World Bana Hills";
        assertThat(ChatText.nameRuns(ChatText.plain("Giá vé Bana Hills?"), List.of(name)))
            .containsExactly("(ba <-> na <-> hills) | (bana <-> hills)");
        assertThat(ChatText.nameRuns(ChatText.plain("Giá vé Sun World Bà Nà Hills?"), List.of(name)))
            .containsExactly("(sun <-> world <-> ba <-> na <-> hills) | (sun <-> world <-> bana <-> hills)");
        // không có alias → giữ nguyên một cụm
        assertThat(ChatText.nameRuns(ChatText.plain("Giá vé Bà Nà Hills?"), List.of("Bà Nà Hills")))
            .containsExactly("ba <-> na <-> hills");
    }
}
