package vn.smarttravel.ai.chat;

import org.junit.jupiter.api.Test;
import vn.smarttravel.ai.chat.PriceAudit.Amount;
import vn.smarttravel.ai.chat.PriceAudit.Range;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PriceAuditTest {

    private static List<Long> vnd(String text) {
        return PriceAudit.amounts(text).stream().map(Amount::vnd).toList();
    }

    @Test
    void parsesUnitsAndSeparators() {
        assertThat(vnd("Vé 900.000 đ, trẻ em 750.000đ")).containsExactly(900_000L, 750_000L);
        assertThat(vnd("khoảng 50k hoặc 45 nghìn, 40 ngàn")).containsExactly(50_000L, 45_000L, 40_000L);
        assertThat(vnd("phòng 1,5 triệu hoặc 2 tr")).containsExactly(1_500_000L, 2_000_000L);
        assertThat(vnd("tổng 1.200.000 VND, 300,000 vnđ, 25000 đồng")).containsExactly(1_200_000L, 300_000L, 25_000L);
        assertThat(vnd("1.5 triệu")).containsExactly(1_500_000L);
    }

    @Test
    void dongSignAndSpaceSeparators() {
        assertThat(vnd("vé chỉ 50.000 ₫, phòng 1.200.000₫")).containsExactly(50_000L, 1_200_000L);
        assertThat(vnd("vé 850 000 đ, 2 500 000 đ, 70 000 ₫")).containsExactly(850_000L, 2_500_000L, 70_000L);
        // dấu ngăn khác nhau không ghép thành một số: "3" là số người, không phải 3.100.000
        assertThat(vnd("nhóm 3 100.000 đ/người")).containsExactly(100_000L);
        assertThat(PriceAudit.mismatches("Vé 850 000 đ", List.of(new Range(850_000, 850_000)))).isEmpty();
    }

    @Test
    void rangeTakesBothEnds() {
        assertThat(vnd("giá 150.000–200.000 đ/người")).containsExactly(150_000L, 200_000L);
        assertThat(vnd("từ 30 đến 50k")).containsExactly(30_000L, 50_000L);
        assertThat(vnd("2-3 triệu")).containsExactly(2_000_000L, 3_000_000L);
    }

    @Test
    void ignoresNumbersWithoutMoneyUnit() {
        assertThat(vnd("Mở cửa 07:00–17:00, cách 25 km, năm 2026, 3 ngày, 4.5/5 sao")).isEmpty();
        assertThat(vnd("đi 5 km")).isEmpty();
    }

    @Test
    void mismatchesAreAmountsOutsideEveryRangeWithOnePercentTolerance() {
        List<Range> facts = List.of(new Range(900_000, 900_000), new Range(40_000, 60_000));
        assertThat(PriceAudit.mismatches("Vé 900.000 đ, bữa 50k", facts)).isEmpty();
        assertThat(PriceAudit.mismatches("Vé 909.000 đ", facts)).isEmpty(); // +1%
        assertThat(PriceAudit.mismatches("Vé 910.000 đ", facts)).containsExactly("910.000 đ");
        assertThat(PriceAudit.mismatches("Vé 850.000 đ và 850.000 đ, bữa 70k", facts))
            .containsExactly("850.000 đ", "70k");
        assertThat(PriceAudit.mismatches("Vé 100.000 đ", List.of())).containsExactly("100.000 đ");
    }

    @Test
    void reportsAtMostFive() {
        String text = "1k 2k 3k 4k 5k 6k 7k";
        assertThat(PriceAudit.mismatches(text, List.of())).hasSize(PriceAudit.MAX_REPORTED);
    }

    @Test
    void absurdNumbersDoNotOverflow() {
        assertThat(vnd("99999999999999999999999 triệu")).isEmpty();
    }
}
