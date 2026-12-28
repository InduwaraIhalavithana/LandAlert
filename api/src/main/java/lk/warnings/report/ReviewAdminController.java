package lk.warnings.report;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lk.warnings.account.SignedIn;
import lk.warnings.report.ReviewService.ReviewPage;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** SecurityConfig lets only the admin reach anything under /api/v1/admin. */
@RestController
@RequestMapping(path = "/api/v1/admin", produces = MediaType.APPLICATION_JSON_VALUE)
class ReviewAdminController {
    record AlertAbout(@NotNull ReviewRepository.AlertState state) {}

    record Hiding(@NotNull Report.HiddenReason reason) {}

    private final ReviewService reviews;

    ReviewAdminController(ReviewService reviews) {
        this.reviews = reviews;
    }

    /** Flagged or disputed ones, or with {@code hidden} the hidden ones. Newest first. For the next page, send the last number as {@code before}. */
    @GetMapping("/reports")
    ReviewPage reviews(@RequestParam(defaultValue = "false") boolean hidden, @RequestParam(required = false) Long before) {
        return reviews.page(hidden, before == null ? Long.MAX_VALUE : before);
    }

    /** Any report can be hidden, also one that nobody flagged or that has ended. */
    @PutMapping("/reports/{id}/hidden")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void hide(@PathVariable long id, @Valid @RequestBody Hiding body, HttpServletRequest request) {
        reviews.hide(SignedIn.userId(request), id, body.reason());
    }

    /** It was hidden as fake but was only a mistake. The warning stays hidden. */
    @DeleteMapping("/reports/{id}/strike")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void correct(@PathVariable long id, HttpServletRequest request) {
        reviews.correct(SignedIn.userId(request), id);
    }

    /** Whether people were told about this warning, or whether the admin can do that now. */
    @GetMapping("/reports/{id}/alert")
    AlertAbout alert(@PathVariable long id) {
        return new AlertAbout(reviews.alert(id));
    }

    /** Sends the alert before the warning is confirmed. It cannot be taken back; hiding the warning sends a correction. */
    @PutMapping("/reports/{id}/alert")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void approve(@PathVariable long id, HttpServletRequest request) {
        reviews.approve(SignedIn.userId(request), id);
    }

    @GetMapping("/blocked")
    List<Strikes.Blocked> blocked() {
        return reviews.blocked();
    }

    /** Takes all strikes of this person away. */
    @DeleteMapping("/blocked/{account}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unblock(@PathVariable long account, HttpServletRequest request) {
        reviews.unblock(SignedIn.userId(request), account);
    }
}
