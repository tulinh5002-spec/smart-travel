package vn.smarttravel.itinerary.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.smarttravel.common.error.ApiException;
import vn.smarttravel.itinerary.dto.RecomputeRequest;
import vn.smarttravel.itinerary.dto.TripPlanDto;
import vn.smarttravel.itinerary.dto.TripRequest;
import vn.smarttravel.itinerary.engine.EngineParams;
import vn.smarttravel.itinerary.engine.EngineTypes.LodgingMode;
import vn.smarttravel.itinerary.engine.EngineTypes.Zone;
import vn.smarttravel.itinerary.engine.ItineraryEngine;
import vn.smarttravel.itinerary.engine.Plan;
import vn.smarttravel.itinerary.engine.PlaceSnapshot;
import vn.smarttravel.itinerary.engine.Preparation;
import vn.smarttravel.itinerary.engine.TripInput;
import vn.smarttravel.itinerary.repo.PlaceSnapshotRepository;
import vn.smarttravel.place.dto.PlaceDtos.PlaceCard;
import vn.smarttravel.place.repo.PlaceRepository;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Nối tầng web với engine: ánh xạ {@link TripRequest} → {@link TripInput}, nạp snapshot địa điểm, chạy engine rồi
 * đổi {@link Plan} sang {@link TripPlanDto}. Lỗi engine ({@code TripValidationException}, {@code BudgetTooLowException})
 * do GlobalExceptionHandler ánh xạ (400 / 422).
 */
@Service
public class ItineraryService {

    private static final Map<Zone, String> ZONE_TITLES = Map.of(
        Zone.TRUNG_TAM, "Trung tâm Đà Nẵng",
        Zone.NAM, "Ngũ Hành Sơn & Hội An",
        Zone.BA_NA, "Bà Nà Hills",
        Zone.MY_SON, "Thánh địa Mỹ Sơn",
        Zone.CU_LAO_CHAM, "Cù Lao Chàm");

    /** Khoảng ngày bắt đầu hợp lệ (theo giờ VN): generate từ hôm qua, recompute (sửa lộ trình đã lưu) từ 1 năm trước. */
    static final int GENERATE_PAST_DAYS = 1;
    static final int RECOMPUTE_PAST_DAYS = 365;
    static final int FUTURE_DAYS = 730;

    private final PlaceSnapshotRepository snapshots;
    private final PlaceRepository places;
    private final Clock clock;
    private final ItineraryEngine engine;

    public ItineraryService(PlaceSnapshotRepository snapshots, PlaceRepository places, Clock clock) {
        this.snapshots = snapshots;
        this.places = places;
        this.clock = clock;
        // Tham số engine dùng giá trị mặc định (docs/PARAMS.md); nạp từ application.yml ghi ở BACKLOG "Để sau"
        this.engine = new ItineraryEngine(EngineParams.defaults());
    }

    /** Bước 1–5 (dùng cho test / chẩn đoán). */
    @Transactional(readOnly = true)
    public Preparation prepare(TripRequest req) {
        return engine.prepare(toInput(req), snapshots.findAllPublished());
    }

    /** POST /itineraries/generate: chỉ chế độ AI. */
    @Transactional(readOnly = true)
    public TripPlanDto generate(TripRequest req) {
        checkStartDate(req, GENERATE_PAST_DAYS);
        Plan plan = engine.generate(toInput(req), snapshots.findAllPublished());
        // Ghi khách sạn engine đã chọn vào request trả về: client gửi lại nguyên `plan.request` cho recompute
        // vẫn giữ đúng khách sạn (AUTO thì recompute không biết khách sạn nào)
        // AUTO mà không có khách sạn nào (vd khách sạn bị ẩn/chưa có giá) → NONE, khớp tiền lưu trú 0
        TripRequest echo = plan.hotel() != null
            ? withLodging(req, new TripRequest.Lodging(LodgingMode.PLACE, plan.hotel().place().id()))
            : req.lodging().mode() == LodgingMode.AUTO ? withLodging(req, new TripRequest.Lodging(LodgingMode.NONE, null))
            : req;
        return toDto(echo, plan, null);
    }

    /** POST /itineraries/recompute: tính lại giờ, tiền, cảnh báo trên đúng thứ tự người dùng xếp (AI hoặc MANUAL). */
    @Transactional(readOnly = true)
    public TripPlanDto recompute(RecomputeRequest body) {
        TripRequest req = body.request();
        checkStartDate(req, RECOMPUTE_PAST_DAYS);
        if (req.days() > 1 && req.lodging().mode() == LodgingMode.AUTO) {
            // AUTO không cho biết khách sạn nào → recompute sẽ bỏ tiền lưu trú mà không cảnh báo
            throw ApiException.invalidField("lodging.mode", "Gửi khách sạn của lộ trình (PLACE) hoặc NONE");
        }
        if (req.lodging().mode() == LodgingMode.PLACE && req.lodging().placeId() == null) {
            // Thiếu id thì engine coi như không có khách sạn → mất tiền lưu trú không cảnh báo
            throw ApiException.invalidField("lodging.placeId", "Chọn khách sạn");
        }
        TripInput in = toRecomputeInput(req);
        Long hotelId = req.lodging().mode() == LodgingMode.PLACE ? req.lodging().placeId() : null;
        List<Plan.DayInput> days = body.days().stream()
            .map(d -> new Plan.DayInput(d.dayIndex(), d.items().stream().map(ItineraryService::toItemInput).toList()))
            .toList();
        Plan plan = engine.recompute(in, hotelId, days, snapshots.findAllPublished());
        return toDto(req, plan, body.days());
    }

    private void checkStartDate(TripRequest req, int pastDays) {
        LocalDate today = LocalDate.now(clock);
        if (req.startDate().isBefore(today.minusDays(pastDays)) || req.startDate().isAfter(today.plusDays(FUTURE_DAYS))) {
            throw ApiException.invalidField("startDate", "Ngày bắt đầu không hợp lệ");
        }
    }

    private static TripRequest withLodging(TripRequest r, TripRequest.Lodging lodging) {
        return new TripRequest(r.mode(), r.startDate(), r.days(), r.adults(), r.children(), r.origin(), r.budgetVnd(),
            r.spendLevel(), r.interests(), r.pace(), r.transport(), lodging, r.mustInclude(), r.exclude(), r.notes());
    }

    /** Chỉ chế độ AI đi qua generate; MANUAL (tự lập, D19) dùng recompute. */
    static TripInput toInput(TripRequest r) {
        if (r.mode() != TripRequest.Mode.AI) {
            throw ApiException.invalidField("mode", "Chỉ hỗ trợ lập bằng AI");
        }
        if (r.budgetVnd() == null) {
            throw ApiException.invalidField("budgetVnd", "Nhập ngân sách");
        }
        return new TripInput(r.startDate(), r.days(), r.adults(), r.children(), r.budgetVnd(), r.spendLevel(),
            r.interests(), r.pace(), r.transport(), r.lodging().mode(), r.lodging().placeId(), r.mustInclude(),
            r.exclude());
    }

    /** Recompute: ngân sách không bắt buộc (MANUAL); không có thì không cảnh báo OVER_BUDGET. */
    static TripInput toRecomputeInput(TripRequest r) {
        if (r.budgetVnd() != null && r.budgetVnd() < 0) {
            throw ApiException.invalidField("budgetVnd", "Ngân sách không hợp lệ");
        }
        return new TripInput(r.startDate(), r.days(), r.adults(), r.children(),
            r.budgetVnd() == null ? 0 : r.budgetVnd(), r.spendLevel(), r.interests(), r.pace(), r.transport(),
            r.lodging().mode(), r.lodging().placeId(), r.mustInclude(), r.exclude());
    }

    private static Plan.ItemInput toItemInput(RecomputeRequest.Item it) {
        return new Plan.ItemInput(it.type(), it.slot(), it.placeId(), it.start(), Boolean.TRUE.equals(it.startLocked()),
            it.durationMinutes(), it.title(), it.userCostVnd(), Boolean.TRUE.equals(it.costPerPerson()));
    }

    // ---------------------------------------------------------------- Plan → TripPlanDto

    private TripPlanDto toDto(TripRequest req, Plan plan, List<RecomputeRequest.Day> input) {
        Set<Long> ids = new LinkedHashSet<>();
        if (plan.hotel() != null) ids.add(plan.hotel().place().id());
        for (Plan.Day d : plan.days()) {
            for (Plan.Item it : d.items()) {
                if (it.place() != null) ids.add(it.place().id());
            }
        }
        Map<Long, PlaceCard> cards = new HashMap<>();
        for (PlaceCard c : places.findCardsByIds(ids)) cards.put(c.id(), c);

        List<TripPlanDto.Day> days = new ArrayList<>();
        for (int i = 0; i < plan.days().size(); i++) {
            Plan.Day d = plan.days().get(i);
            RecomputeRequest.Day in = input != null && i < input.size() ? input.get(i) : null;
            List<RecomputeRequest.Item> echo = in != null ? in.items() : List.of();
            // Recompute không gán zone; lộ trình AI giữ zone client gửi lại (API.md: chỉ MANUAL mới null)
            Zone zone = d.zone() != null ? d.zone()
                : in != null && req.mode() == TripRequest.Mode.AI ? in.zone() : null;
            List<TripPlanDto.Item> items = new ArrayList<>();
            for (int j = 0; j < d.items().size(); j++) {
                // Recompute giữ nguyên số mục và thứ tự → trả lại địa chỉ / ghi chú người dùng nhập theo vị trí
                RecomputeRequest.Item src = echo.size() == d.items().size() ? echo.get(j) : null;
                items.add(toItem(d.items().get(j), cards, src));
            }
            String title = zone != null ? ZONE_TITLES.get(zone) : "Ngày " + d.dayIndex();
            days.add(new TripPlanDto.Day(d.dayIndex(), d.date(), zone == null ? null : zone.name(), title, items));
        }

        Plan.Totals t = plan.totals();
        return new TripPlanDto(
            req,
            plan.hotel() == null ? null : cards.get(plan.hotel().place().id()),
            days,
            new TripPlanDto.Totals(t.lodgingVnd(), t.mealsVnd(), t.ticketsVnd(), t.transportVnd(), t.otherVnd(),
                t.grandVnd()),
            plan.budgetVnd() > 0 ? plan.budgetVnd() : null,
            plan.warnings().stream().map(w -> new TripPlanDto.Warning(w.code().name(), w.params())).toList(),
            plan.unscheduled().stream().map(u -> new TripPlanDto.Unscheduled(u.placeId(), u.reason())).toList());
    }

    private static TripPlanDto.Item toItem(Plan.Item it, Map<Long, PlaceCard> cards, RecomputeRequest.Item src) {
        PlaceSnapshot p = it.place();
        return new TripPlanDto.Item(it.type().name(), it.slot().name(), p == null ? null : cards.get(p.id()),
            it.title(), src == null ? null : src.address(), it.start(), it.end(), it.startLocked(),
            it.durationMinutes(), it.travelMinutes(), it.estCostVnd(), it.userCostVnd(), it.costPerPerson(),
            src == null ? null : src.note());
    }
}
