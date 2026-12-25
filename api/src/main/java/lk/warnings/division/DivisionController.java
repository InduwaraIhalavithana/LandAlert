package lk.warnings.division;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lk.warnings.web.Refused;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;

@RestController
@RequestMapping("/api/v1/divisions")
class DivisionController {
    record Here(@NotNull Double latitude, @NotNull Double longitude) {}

    private final DivisionRepository divisions;
    private final AreaFinder areas;

    DivisionController(DivisionRepository divisions, AreaFinder areas) {
        this.divisions = divisions;
        this.areas = areas;
    }

    /** All 340 at once: the list is small and fixed, so it is not paged. A browser may keep it for an hour. */
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<List<Division>> all() {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate()).body(divisions.findAll());
    }

    /**
     * The codes of the areas where someone is: two where shapes overlap. Asked with POST because addresses end up in logs and a body does not.
     * Answered from memory: the spot is neither stored nor logged.
     */
    @PostMapping(path = "/here", produces = MediaType.APPLICATION_JSON_VALUE)
    List<String> here(@Valid @RequestBody Here body) {
        List<String> found = areas.at(body.latitude(), body.longitude());
        if (found.isEmpty()) throw new Refused(HttpStatus.BAD_REQUEST, Refused.Reason.OUTSIDE, "This spot is not in Sri Lanka.");
        return found;
    }
}
