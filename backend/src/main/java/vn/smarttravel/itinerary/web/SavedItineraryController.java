package vn.smarttravel.itinerary.web;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.smarttravel.common.error.ApiException;
import vn.smarttravel.itinerary.dto.SavedItineraryDtos.ItineraryDto;
import vn.smarttravel.itinerary.dto.SavedItineraryDtos.ItinerarySummary;
import vn.smarttravel.itinerary.dto.SavedItineraryDtos.PublicItineraryDto;
import vn.smarttravel.itinerary.dto.SavedItineraryDtos.RenameRequest;
import vn.smarttravel.itinerary.dto.SavedItineraryDtos.SaveRequest;
import vn.smarttravel.itinerary.dto.SavedItineraryDtos.ShareResponse;
import vn.smarttravel.itinerary.dto.SavedItineraryDtos.UpdateRequest;
import vn.smarttravel.itinerary.service.SavedItineraryService;

import java.util.List;

/**
 * Lộ trình đã lưu (docs/API.md). Cần đăng nhập, trừ GET /public/itineraries/{token}; mỗi đường phải khai báo trong
 * SecurityConfig (mặc định denyAll). Quyền chủ sở hữu kiểm ở service.
 */
@RestController
@RequestMapping("/api/v1")
public class SavedItineraryController {

    private final SavedItineraryService service;

    public SavedItineraryController(SavedItineraryService service) {
        this.service = service;
    }

    @PostMapping("/itineraries")
    @ResponseStatus(HttpStatus.CREATED)
    public ItineraryDto create(@Valid @RequestBody SaveRequest body, Authentication auth) {
        return service.create(userId(auth), body);
    }

    @GetMapping("/itineraries")
    public List<ItinerarySummary> list(Authentication auth) {
        return service.list(userId(auth));
    }

    @GetMapping("/itineraries/{id}")
    public ItineraryDto get(@PathVariable long id, Authentication auth) {
        return service.get(userId(auth), id);
    }

    @PutMapping("/itineraries/{id}")
    public ItineraryDto update(@PathVariable long id, @Valid @RequestBody UpdateRequest body, Authentication auth) {
        return service.update(userId(auth), id, body);
    }

    @PatchMapping("/itineraries/{id}")
    public ItineraryDto rename(@PathVariable long id, @Valid @RequestBody RenameRequest body, Authentication auth) {
        return service.rename(userId(auth), id, body);
    }

    @DeleteMapping("/itineraries/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id, Authentication auth) {
        service.delete(userId(auth), id);
    }

    @PostMapping("/itineraries/{id}/duplicate")
    @ResponseStatus(HttpStatus.CREATED)
    public ItineraryDto duplicate(@PathVariable long id, Authentication auth) {
        return service.duplicate(userId(auth), id);
    }

    @PostMapping("/itineraries/{id}/share")
    public ShareResponse share(@PathVariable long id, Authentication auth) {
        return service.share(userId(auth), id);
    }

    @DeleteMapping("/itineraries/{id}/share")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unshare(@PathVariable long id, Authentication auth) {
        service.unshare(userId(auth), id);
    }

    @GetMapping("/public/itineraries/{token}")
    public PublicItineraryDto getShared(@PathVariable String token) {
        return service.getShared(token);
    }

    @PostMapping("/public/itineraries/{token}/copy")
    @ResponseStatus(HttpStatus.CREATED)
    public ItineraryDto copyShared(@PathVariable String token, Authentication auth) {
        return service.copyShared(userId(auth), token);
    }

    private static long userId(Authentication auth) {
        try {
            return Long.parseLong(auth.getName());
        } catch (RuntimeException e) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Token không hợp lệ");
        }
    }
}
