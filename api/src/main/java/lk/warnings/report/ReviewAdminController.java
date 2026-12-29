package lk.warnings.report;

import jakarta.servlet.http.HttpServletRequest;
import lk.warnings.account.SignedIn;
import lk.warnings.report.ReviewService.ReviewPage;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** SecurityConfig lets only the admin reach anything under /api/v1/admin. */
@RestController
@RequestMapping(path = "/api/v1/admin", produces = MediaType.APPLICATION_JSON_VALUE)
class ReviewAdminController {
    private final ReviewService reviews;

    ReviewAdminController(ReviewService reviews) {
        this.reviews = reviews;
    }

    /** Flagged or disputed ones, or with {@code hidden} the hidden ones. Newest first. For the next page, send the last number as {@code before}. */
    @GetMapping("/reports")
    ReviewPage reviews(@RequestParam(defaultValue = "false") boolean hidden, @RequestParam(required = false) Long before, HttpServletRequest request) {
        return reviews.page(SignedIn.userId(request), hidden, before == null ? Long.MAX_VALUE : before);
    }

    /** Any report can be hidden, also one that nobody flagged or that has ended. */
    @PutMapping("/reports/{id}/hidden")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void hide(@PathVariable long id, HttpServletRequest request) {
        reviews.hide(SignedIn.userId(request), id);
    }

    @GetMapping("/blocked")
    List<Blocks.Blocked> blocked() {
        return reviews.blocked();
    }

    /** This person may read and report, but no longer post, vote or comment. What they did stays. */
    @PutMapping("/blocked/{account}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void block(@PathVariable long account, HttpServletRequest request) {
        reviews.block(SignedIn.userId(request), account);
    }

    @DeleteMapping("/blocked/{account}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unblock(@PathVariable long account, HttpServletRequest request) {
        reviews.unblock(SignedIn.userId(request), account);
    }
}
