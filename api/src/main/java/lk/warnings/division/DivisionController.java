package lk.warnings.division;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;

@RestController
@RequestMapping("/api/v1/divisions")
class DivisionController {
    private final DivisionRepository divisions;

    DivisionController(DivisionRepository divisions) {
        this.divisions = divisions;
    }

    /** All 340 at once: the list is small and fixed, so it is not paged. A browser may keep it for an hour. */
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<List<Division>> all() {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate()).body(divisions.findAll());
    }
}
