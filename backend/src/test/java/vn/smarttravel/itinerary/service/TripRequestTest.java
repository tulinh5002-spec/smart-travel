package vn.smarttravel.itinerary.service;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import jakarta.validation.ValidatorFactory;
import vn.smarttravel.common.error.ApiException;
import vn.smarttravel.itinerary.dto.TripRequest;
import vn.smarttravel.itinerary.dto.TripRequest.Lodging;
import vn.smarttravel.itinerary.engine.EngineTypes.LodgingMode;
import vn.smarttravel.itinerary.engine.EngineTypes.Pace;
import vn.smarttravel.itinerary.engine.EngineTypes.SpendLevel;
import vn.smarttravel.itinerary.engine.EngineTypes.Transport;
import vn.smarttravel.itinerary.engine.TripInput;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TripRequestTest {

    private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
    private static final Validator VALIDATOR = FACTORY.getValidator();

    @AfterAll
    static void close() {
        FACTORY.close();
    }

    private static TripRequest valid() {
        return new TripRequest(TripRequest.Mode.AI, LocalDate.of(2026, 12, 1), 3, 2, 1, "Hà Nội", 5_000_000L,
            SpendLevel.STANDARD, List.of("bien"), Pace.NORMAL, Transport.MOTORBIKE,
            new Lodging(LodgingMode.PLACE, 15L), List.of(1L, 2L), List.of(3L), "có trẻ nhỏ");
    }

    private static Set<String> invalidFields(TripRequest r) {
        return VALIDATOR.validate(r).stream().map(ConstraintViolation::getPropertyPath).map(Object::toString)
            .collect(java.util.stream.Collectors.toSet());
    }

    @Test
    void validRequestHasNoViolationsAndMapsEveryField() {
        assertThat(invalidFields(valid())).isEmpty();

        TripInput in = ItineraryService.toInput(valid());
        assertThat(in).isEqualTo(new TripInput(LocalDate.of(2026, 12, 1), 3, 2, 1, 5_000_000L, SpendLevel.STANDARD,
            List.of("bien"), Pace.NORMAL, Transport.MOTORBIKE, LodgingMode.PLACE, 15L, List.of(1L, 2L), List.of(3L)));
    }

    @Test
    void shapeErrorsAreReportedPerField() {
        TripRequest r = new TripRequest(null, null, 6, 0, 11, "x".repeat(81), null, null,
            List.of("a", "b", "c", "d", "e", "f"), null, null, new Lodging(null, null),
            Arrays.asList(1L, null), List.of(), "x".repeat(501));

        assertThat(invalidFields(r)).contains("mode", "startDate", "days", "adults", "children", "origin", "interests",
            "pace", "transport", "lodging.mode", "mustInclude[1].<list element>", "notes");
    }

    @Test
    void missingLodgingIsInvalid() {
        TripRequest v = valid();
        TripRequest r = new TripRequest(v.mode(), v.startDate(), v.days(), v.adults(), v.children(), v.origin(),
            v.budgetVnd(), v.spendLevel(), v.interests(), v.pace(), v.transport(), null, v.mustInclude(), v.exclude(),
            v.notes());
        assertThat(invalidFields(r)).containsExactly("lodging");
    }

    @Test
    void manualModeAndMissingBudgetAreRejectedBeforeEngine() {
        TripRequest v = valid();
        TripRequest manual = new TripRequest(TripRequest.Mode.MANUAL, v.startDate(), v.days(), v.adults(), v.children(),
            v.origin(), v.budgetVnd(), v.spendLevel(), v.interests(), v.pace(), v.transport(), v.lodging(),
            v.mustInclude(), v.exclude(), v.notes());
        assertThatThrownBy(() -> ItineraryService.toInput(manual))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.errors().getFirst().field()).isEqualTo("mode"));

        TripRequest noBudget = new TripRequest(v.mode(), v.startDate(), v.days(), v.adults(), v.children(), v.origin(),
            null, v.spendLevel(), v.interests(), v.pace(), v.transport(), v.lodging(), v.mustInclude(), v.exclude(),
            v.notes());
        assertThatThrownBy(() -> ItineraryService.toInput(noBudget))
            .isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.errors().getFirst().field()).isEqualTo("budgetVnd"));
    }
}
