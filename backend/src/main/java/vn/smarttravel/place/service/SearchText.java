package vn.smarttravel.place.service;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/** Chuẩn hoá chuỗi tìm kiếm (docs/TECH.md 6.3): NFC, chữ thường, gộp khoảng trắng, áp alias theo từng từ. */
public final class SearchText {

    private SearchText() {}

    private static final Map<String, String> ALIASES = Map.ofEntries(
        Map.entry("bana", "ba na"),
        Map.entry("banahills", "ba na hills"),
        Map.entry("dn", "da nang"),
        Map.entry("danang", "da nang"),
        Map.entry("hoian", "hoi an"),
        Map.entry("nhs", "ngu hanh son"),
        Map.entry("nguhanhson", "ngu hanh son"),
        Map.entry("mykhe", "my khe"),
        Map.entry("sontra", "son tra"),
        Map.entry("myson", "my son"),
        Map.entry("culaocham", "cu lao cham"),
        Map.entry("clc", "cu lao cham"),
        Map.entry("haivan", "hai van"),
        Map.entry("caurong", "cau rong"),
        Map.entry("chohan", "cho han"),
        Map.entry("linhung", "linh ung"));

    /** Trả null nếu rỗng. */
    public static String normalize(String raw) {
        if (raw == null) return null;
        String s = Normalizer.normalize(raw, Normalizer.Form.NFC).toLowerCase(Locale.ROOT).strip();
        if (s.isEmpty()) return null;
        return Arrays.stream(s.split("\\s+"))
            .map(w -> ALIASES.getOrDefault(w, w))
            .collect(Collectors.joining(" "));
    }
}
