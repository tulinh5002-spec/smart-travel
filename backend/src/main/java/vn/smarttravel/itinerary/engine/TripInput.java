package vn.smarttravel.itinerary.engine;

import java.time.LocalDate;
import java.util.List;

import vn.smarttravel.itinerary.engine.EngineTypes.LodgingMode;
import vn.smarttravel.itinerary.engine.EngineTypes.Pace;
import vn.smarttravel.itinerary.engine.EngineTypes.SpendLevel;
import vn.smarttravel.itinerary.engine.EngineTypes.Transport;

/** Đầu vào của engine (chế độ AI), ánh xạ từ {@code TripRequest} ở tầng web (D10). */
public record TripInput(
        LocalDate startDate,
        int days,
        int adults,
        int children,
        long budgetVnd,
        SpendLevel spendLevel,
        List<String> interests,
        Pace pace,
        Transport transport,
        LodgingMode lodgingMode,
        Long lodgingPlaceId,
        List<Long> mustInclude,
        List<Long> exclude) {

    public TripInput {
        interests = interests == null ? List.of() : List.copyOf(interests);
        mustInclude = mustInclude == null ? List.of() : List.copyOf(mustInclude);
        exclude = exclude == null ? List.of() : List.copyOf(exclude);
    }

    public int people() {
        return adults + children;
    }
}
