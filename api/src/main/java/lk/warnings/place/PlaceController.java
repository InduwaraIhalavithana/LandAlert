package lk.warnings.place;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lk.warnings.account.SignedIn;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;

/** The spot is sent in the body, never in the address, because addresses end up in logs. */
@RestController
@RequestMapping(path = "/api/v1/me/places", produces = MediaType.APPLICATION_JSON_VALUE)
class PlaceController {
    private static final String REACH = "3|5|10|" + Place.AREA;

    record NewPlace(@NotNull @Size(max = 200) String name, @NotNull Double latitude, @NotNull Double longitude,
                    @NotNull @Pattern(regexp = REACH) String reach) {}

    /** {@code off}: all types that send no alert for this place. Without it they stay as they are. */
    record PlaceChange(@NotNull @Size(max = 200) String name, @NotNull @Pattern(regexp = REACH) String reach,
                       @Size(max = 20) Set<@NotNull @Pattern(regexp = Place.TYPE) String> off) {}

    private final PlaceService places;

    PlaceController(PlaceService places) {
        this.places = places;
    }

    @GetMapping
    List<Place> places(HttpServletRequest request) {
        return places.all(SignedIn.userId(request));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Place addPlace(@Valid @RequestBody NewPlace body, HttpServletRequest request) {
        return places.add(SignedIn.userId(request), body.name(), body.latitude(), body.longitude(), body.reach());
    }

    @PutMapping("/{id}")
    Place changePlace(@PathVariable long id, @Valid @RequestBody PlaceChange body, HttpServletRequest request) {
        return places.change(SignedIn.userId(request), id, body.name(), body.reach(), body.off());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deletePlace(@PathVariable long id, HttpServletRequest request) {
        places.delete(SignedIn.userId(request), id);
    }
}
