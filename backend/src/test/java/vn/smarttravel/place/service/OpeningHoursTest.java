package vn.smarttravel.place.service;

import org.junit.jupiter.api.Test;
import vn.smarttravel.place.dto.OpeningHoursDto;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OpeningHoursTest {

    // 2026-11-16 là thứ Hai (dow = 1).
    private static final LocalDateTime MON_10H = LocalDateTime.of(2026, 11, 16, 10, 0);

    private static OpeningHoursDto h(int dow, String open, String close) {
        return new OpeningHoursDto(dow, LocalTime.parse(open), LocalTime.parse(close));
    }

    @Test
    void openWithinTodaysWindow() {
        assertThat(OpeningHours.isOpen(List.of(h(1, "08:00", "17:00")), MON_10H)).isTrue();
    }

    @Test
    void closedOutsideWindowAndAtClosingTime() {
        var hours = List.of(h(1, "08:00", "10:00"));
        assertThat(OpeningHours.isOpen(hours, MON_10H)).isFalse();
        assertThat(OpeningHours.isOpen(hours, MON_10H.minusHours(3))).isFalse();
    }

    @Test
    void closeAt2359MeansOpenUntilMidnight() {
        var allDay = List.of(h(1, "00:00", "23:59"));
        assertThat(OpeningHours.isOpen(allDay, MON_10H.withHour(23).withMinute(59).withSecond(30))).isTrue();
        assertThat(OpeningHours.isOpen(allDay, MON_10H.withHour(0).withMinute(0))).isTrue();
        // 23:59 của thứ Hai không kéo sang thứ Ba.
        assertThat(OpeningHours.isOpen(allDay, MON_10H.plusDays(1).withHour(0))).isFalse();
    }

    @Test
    void missingDayMeansClosed() {
        assertThat(OpeningHours.isOpen(List.of(h(2, "00:00", "23:59")), MON_10H)).isFalse();
        assertThat(OpeningHours.isOpen(List.of(), MON_10H)).isFalse();
    }

    @Test
    void overnightWindowCarriesIntoNextDay() {
        // Chủ nhật 18:00 → 02:00 sáng thứ Hai.
        var hours = List.of(h(7, "18:00", "02:00"));
        assertThat(OpeningHours.isOpen(hours, MON_10H.withHour(1))).isTrue();
        assertThat(OpeningHours.isOpen(hours, MON_10H.withHour(3))).isFalse();
        assertThat(OpeningHours.isOpen(hours, MON_10H.minusDays(1).withHour(23))).isTrue();
    }
}
