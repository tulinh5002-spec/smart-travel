package vn.smarttravel.itinerary.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.smarttravel.common.security.RateLimiter;
import vn.smarttravel.common.security.RateLimiter.Rule;
import vn.smarttravel.itinerary.dto.RecomputeRequest;
import vn.smarttravel.itinerary.dto.TripPlanDto;
import vn.smarttravel.itinerary.dto.TripRequest;
import vn.smarttravel.itinerary.service.ItineraryService;

/** Lập / tính lại lộ trình (docs/API.md, không cần đăng nhập). */
@RestController
@RequestMapping("/api/v1/itineraries")
public class ItineraryController {

    private final ItineraryService service;
    private final RateLimiter limiter;

    public ItineraryController(ItineraryService service, RateLimiter limiter) {
        this.service = service;
        this.limiter = limiter;
    }

    /** 30 lần / giờ / IP (docs/PARAMS.md); chỉ tính request đã qua kiểm tra hình dạng (@Valid chạy trước). */
    @PostMapping("/generate")
    public TripPlanDto generate(@Valid @RequestBody TripRequest request, HttpServletRequest http) {
        limiter.consume(Rule.GENERATE, http.getRemoteAddr());
        return service.generate(request);
    }

    @PostMapping("/recompute")
    public TripPlanDto recompute(@Valid @RequestBody RecomputeRequest request) {
        return service.recompute(request);
    }
}
