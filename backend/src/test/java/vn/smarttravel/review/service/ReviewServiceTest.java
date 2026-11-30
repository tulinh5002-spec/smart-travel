package vn.smarttravel.review.service;

import org.junit.jupiter.api.Test;
import vn.smarttravel.common.error.ApiException;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class ReviewServiceTest {

    private static final String ZWSP = String.valueOf((char) 0x200B);
    private static final String ZWJ = String.valueOf((char) 0x200D);
    private static final String NBSP = String.valueOf((char) 0x00A0);
    private static final String BOM = String.valueOf((char) 0xFEFF);
    private static final String IDEO_SPACE = String.valueOf((char) 0x3000);

    private static String cp(int codePoint) {
        return new String(Character.toChars(codePoint));
    }

    @Test
    void trimBlankRemovesWhitespaceAndInvisibleCharsAtBothEnds() {
        assertThat(ReviewService.trimBlank(ZWSP + NBSP + " \n\tabc" + IDEO_SPACE + BOM + "\r\n")).isEqualTo("abc");
        // Ở giữa giữ nguyên (kể cả ZWJ của emoji ghép và dấu cách)
        String family = cp(0x1F468) + ZWJ + cp(0x1F469) + ZWJ + cp(0x1F467);
        assertThat(ReviewService.trimBlank(" a  " + ZWSP + " b " + family + " ")).isEqualTo("a  " + ZWSP + " b " + family);
        assertThat(ReviewService.trimBlank(ZWSP.repeat(5) + "   ")).isEmpty();
        assertThat(ReviewService.trimBlank("")).isEmpty();
        // Không cắt đôi cặp surrogate ở cuối
        assertThat(ReviewService.trimBlank("ok " + cp(0x1F600) + " ")).isEqualTo("ok " + cp(0x1F600));
    }

    @Test
    void trimBlankIsLinearOnLongBlankRunsInTheMiddle() {
        // Regex `[...]+$` cũ: 80k dấu cách ~39 s (O(n²)). Vòng lặp từ hai đầu: tức thì.
        String evil = "x" + " ".repeat(1_000_000) + "x";
        assertTimeoutPreemptively(Duration.ofSeconds(1), () -> assertThat(ReviewService.trimBlank(evil)).hasSize(1_000_002));
    }

    @Test
    void cleanContentRejectsHugeInputBeforeProcessing() {
        String evil = "x" + " ".repeat(5_000_000) + "x";
        assertTimeoutPreemptively(Duration.ofSeconds(1), () ->
            assertThatThrownBy(() -> ReviewService.cleanContent(evil)).isInstanceOf(ApiException.class));
        // Ngay trên trần thô vẫn là lỗi độ dài; nội dung hợp lệ có nhiều khoảng trắng hai đầu vẫn nhận
        assertThatThrownBy(() -> ReviewService.cleanContent("x".repeat(ReviewService.MAX_RAW_CONTENT + 1)))
            .isInstanceOf(ApiException.class);
        assertThat(ReviewService.cleanContent(" ".repeat(2000) + "Nội dung hợp lệ" + " ".repeat(1000)))
            .isEqualTo("Nội dung hợp lệ");
    }

    @Test
    void minimumCountsVisibleCharactersOnly() {
        assertThatThrownBy(() -> ReviewService.cleanContent(ZWSP.repeat(10))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> ReviewService.cleanContent("abc" + ZWSP.repeat(7) + "def")).isInstanceOf(ApiException.class);
        assertThat(ReviewService.cleanContent("abcde" + ZWSP + "fghij")).isEqualTo("abcde" + ZWSP + "fghij");
    }
}
