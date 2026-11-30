package vn.smarttravel.place.service;

import vn.smarttravel.place.dto.OpeningHoursDto;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * Tính "đang mở" từ giờ mở cửa 7 ngày (thiếu ngày = đóng). Hỗ trợ khung qua đêm (close < open).
 * `close = 23:59` nghĩa là mở tới hết ngày (seed dùng 00:00–23:59 cho nơi mở 24h).
 */
public final class OpeningHours {

    private OpeningHours() {}

    static final LocalTime END_OF_DAY = LocalTime.of(23, 59);

    public static boolean isOpen(List<OpeningHoursDto> hours, LocalDateTime now) {
        int today = now.getDayOfWeek().getValue();
        int yesterday = today == 1 ? 7 : today - 1;
        LocalTime t = now.toLocalTime();
        for (OpeningHoursDto h : hours) {
            boolean overnight = h.close().isBefore(h.open());
            if (h.dow() == today) {
                if (overnight ? !t.isBefore(h.open())
                              : !t.isBefore(h.open()) && (t.isBefore(h.close()) || h.close().equals(END_OF_DAY))) return true;
            } else if (h.dow() == yesterday && overnight && t.isBefore(h.close())) {
                return true;
            }
        }
        return false;
    }
}
