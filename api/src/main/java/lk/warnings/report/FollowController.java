package lk.warnings.report;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lk.warnings.account.SignedIn;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** "Notify me": an email when a warning is confirmed, disputed, cleared or hidden. */
@RestController
@RequestMapping(path = "/api/v1/me/follows", produces = MediaType.APPLICATION_JSON_VALUE)
class FollowController {
    /** The language of the page, for the emails. */
    record NewFollow(@NotNull @Pattern(regexp = "en|si|ta") String language) {}

    private final FollowService follows;

    FollowController(FollowService follows) {
        this.follows = follows;
    }

    /** The active reports I get emails about. */
    @GetMapping
    List<Long> myFollows(HttpServletRequest request) {
        return follows.of(SignedIn.userId(request));
    }

    /** Sending it again changes nothing but the language. */
    @PutMapping("/{report}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void follow(@PathVariable long report, @Valid @RequestBody NewFollow body, HttpServletRequest request) {
        follows.follow(SignedIn.userId(request), report, body.language());
    }

    @DeleteMapping("/{report}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unfollow(@PathVariable long report, HttpServletRequest request) {
        follows.unfollow(SignedIn.userId(request), report);
    }
}
