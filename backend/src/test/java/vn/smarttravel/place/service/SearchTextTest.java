package vn.smarttravel.place.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class SearchTextTest {

    @ParameterizedTest
    @CsvSource({
        "bana, ba na",
        "BaNa Hills, ba na hills",
        "  Bà   Nà  , bà nà",
        "dn, da nang",
        "hoian, hoi an",
        "nhs, ngu hanh son",
        "cầu rồng, cầu rồng",
    })
    void normalizesAndAppliesAliases(String input, String expected) {
        assertThat(SearchText.normalize(input)).isEqualTo(expected);
    }

    @Test
    void decomposedUnicodeIsComposedToNfc() {
        String decomposed = "Bà Nà"; // "Bà Nà" dạng NFD
        assertThat(SearchText.normalize(decomposed)).isEqualTo("bà nà");
    }

    @Test
    void blankBecomesNull() {
        assertThat(SearchText.normalize("   ")).isNull();
        assertThat(SearchText.normalize(null)).isNull();
    }

    @Test
    void aliasOnlyReplacesWholeWords() {
        assertThat(SearchText.normalize("banana")).isEqualTo("banana");
    }
}
