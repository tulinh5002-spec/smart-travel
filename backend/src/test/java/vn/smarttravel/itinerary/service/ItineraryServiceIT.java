package vn.smarttravel.itinerary.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import vn.smarttravel.FixedClockTestConfiguration;
import vn.smarttravel.TestcontainersConfiguration;
import vn.smarttravel.itinerary.dto.TripRequest;
import vn.smarttravel.itinerary.dto.TripRequest.Lodging;
import vn.smarttravel.itinerary.engine.EngineExceptions.BudgetTooLowException;
import vn.smarttravel.itinerary.engine.EngineExceptions.TripValidationException;
import vn.smarttravel.itinerary.engine.EngineTypes.Category;
import vn.smarttravel.itinerary.engine.EngineTypes.LodgingMode;
import vn.smarttravel.itinerary.engine.EngineTypes.Pace;
import vn.smarttravel.itinerary.engine.EngineTypes.SpendLevel;
import vn.smarttravel.itinerary.engine.EngineTypes.Transport;
import vn.smarttravel.itinerary.engine.EngineTypes.Zone;
import vn.smarttravel.itinerary.engine.PlaceSnapshot;
import vn.smarttravel.itinerary.engine.Preparation;
import vn.smarttravel.itinerary.repo.PlaceSnapshotRepository;
import vn.smarttravel.place.seed.SeedService;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Import({TestcontainersConfiguration.class, FixedClockTestConfiguration.class})
@SpringBootTest
class ItineraryServiceIT {

    @Autowired SeedService seed;
    @Autowired JdbcClient jdbc;
    @Autowired PlaceSnapshotRepository snapshots;
    @Autowired ItineraryService service;

    @BeforeEach
    void load() {
        seed.load();
    }

    // Container dùng chung với các IT khác nên phải dọn sau mỗi test.
    @AfterEach
    void cleanUp() {
        jdbc.sql("DELETE FROM place").update();
        jdbc.sql("DELETE FROM area").update();
        jdbc.sql("DELETE FROM tag").update();
    }

    private long idOf(String slug) {
        return jdbc.sql("SELECT id FROM place WHERE slug = :s").param("s", slug).query(Long.class).single();
    }

    private static TripRequest request(int days, long budget, List<Long> mustInclude) {
        return new TripRequest(TripRequest.Mode.AI, LocalDate.of(2026, 12, 1), days, 2, 0, "Hà Nội", budget,
            SpendLevel.STANDARD, List.of("bien", "van-hoa"), Pace.NORMAL, Transport.MOTORBIKE,
            new Lodging(LodgingMode.AUTO, null), mustInclude, List.of(), null);
    }

    @Test
    void snapshotsCarryZoneTagsPricesAndHours() {
        List<PlaceSnapshot> all = snapshots.findAllPublished();
        long published = jdbc.sql("SELECT count(*) FROM place WHERE status = 'PUBLISHED'").query(Long.class).single();
        assertThat(all).hasSize((int) published);

        PlaceSnapshot banaHills = all.stream().filter(p -> p.slug().equals("ba-na-hills")).findFirst().orElseThrow();
        assertThat(banaHills.category()).isEqualTo(Category.ATTRACTION);
        assertThat(banaHills.zone()).isEqualTo(Zone.BA_NA);
        assertThat(banaHills.tags()).isNotEmpty();
        assertThat(banaHills.prices()).isNotEmpty();
        assertThat(banaHills.hours()).isNotEmpty();
        assertThat(all).extracting(PlaceSnapshot::id).isSorted();
    }

    @Test
    void preparesThreeDayTripFromSeedData() {
        Preparation p = service.prepare(request(3, 15_000_000, List.of(idOf("cau-rong"))));

        assertThat(p.dayZones()).hasSize(3);
        assertThat(p.hotel()).isNotNull();
        assertThat(p.candidates()).isNotEmpty();
    }

    @Test
    void budgetTooLowCarriesMinimum() {
        assertThatThrownBy(() -> service.prepare(request(3, 500_000, List.of())))
            .isInstanceOfSatisfying(BudgetTooLowException.class,
                e -> assertThat(e.minBudgetVnd()).isGreaterThan(500_000));
    }

    @Test
    void mustIncludeMustBeVisitablePlace() {
        long hotel = idOf("novotel-danang-han-river");
        assertThatThrownBy(() -> service.prepare(request(2, 10_000_000, List.of(hotel))))
            .isInstanceOfSatisfying(TripValidationException.class, e -> assertThat(e.field()).isEqualTo("mustInclude"));
    }
}
