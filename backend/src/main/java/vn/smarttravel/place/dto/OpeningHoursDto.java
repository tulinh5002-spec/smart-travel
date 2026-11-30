package vn.smarttravel.place.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalTime;

/** Một ngày mở cửa: `dow` 1 = thứ Hai … 7 = Chủ nhật; `close < open` nghĩa là mở qua đêm. */
public record OpeningHoursDto(
    int dow,
    @JsonFormat(pattern = "HH:mm") LocalTime open,
    @JsonFormat(pattern = "HH:mm") LocalTime close) {}
