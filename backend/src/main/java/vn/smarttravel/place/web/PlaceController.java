package vn.smarttravel.place.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.smarttravel.common.web.PageResponse;
import vn.smarttravel.place.dto.PlaceDtos.AutocompleteItem;
import vn.smarttravel.place.dto.PlaceDtos.PlaceCard;
import vn.smarttravel.place.dto.PlaceDtos.PlaceDetail;
import vn.smarttravel.place.service.PlaceService;

import java.util.List;

@RestController
@RequestMapping("/api/v1/places")
public class PlaceController {

    private final PlaceService places;

    public PlaceController(PlaceService places) {
        this.places = places;
    }

    @GetMapping
    public PageResponse<PlaceCard> list(
        @RequestParam(required = false) String q,
        @RequestParam(required = false) String category,
        @RequestParam(required = false) String area,
        @RequestParam(required = false) String tags,
        @RequestParam(required = false) Long priceMax,
        @RequestParam(required = false) Double ratingMin,
        @RequestParam(required = false) Boolean indoor,
        @RequestParam(required = false) Boolean favoritesOnly,
        @RequestParam(defaultValue = "relevance") String sort,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "12") int size) {
        return places.list(new PlaceService.ListParams(q, category, area, tags, priceMax, ratingMin, indoor, favoritesOnly, sort, page, size));
    }

    @GetMapping("/autocomplete")
    public List<AutocompleteItem> autocomplete(@RequestParam(required = false) String q) {
        return places.autocomplete(q);
    }

    @GetMapping("/{slug}")
    public PlaceDetail detail(@PathVariable String slug) {
        return places.detail(slug);
    }
}
