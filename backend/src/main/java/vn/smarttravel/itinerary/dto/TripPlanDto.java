package vn.smarttravel.itinerary.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import vn.smarttravel.place.dto.PlaceDtos.PlaceCard;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

/** TripPlan theo docs/API.md. Mọi con số do engine Java tính hoặc do người dùng nhập (không lấy từ LLM). */
public record TripPlanDto(
    TripRequest request,
    PlaceCard hotel,
    List<Day> days,
    Totals totals,
    Long budgetVnd,
    List<Warning> warnings,
    List<Unscheduled> unscheduled) {

    public record Day(int dayIndex, LocalDate date, String zone, String title, List<Item> items) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Item(
        String type,
        String slot,
        @JsonInclude(JsonInclude.Include.ALWAYS) PlaceCard place,
        String title,
        String address,
        @JsonFormat(pattern = "HH:mm") LocalTime start,
        @JsonFormat(pattern = "HH:mm") LocalTime end,
        boolean startLocked,
        int durationMinutes,
        int travelMinutes,
        long estCostVnd,
        Long userCostVnd,
        boolean costPerPerson,
        String note) {}

    public record Totals(long lodging, long meals, long tickets, long transport, long other, long grand) {}

    public record Warning(String code, Map<String, Object> params) {}

    public record Unscheduled(long placeId, String reason) {}
}
