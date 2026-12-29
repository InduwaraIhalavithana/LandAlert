package lk.warnings.report;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lk.warnings.account.SignedIn;
import lk.warnings.report.CommentService.CommentPage;
import lk.warnings.report.CommentService.FlaggedPage;
import lk.warnings.report.CommentService.MyComments;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Comments on warnings. Reading is for everyone and the same for everyone; what belongs to one person is under /me. */
@RestController
@RequestMapping(path = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
class CommentController {
    record NewComment(@NotNull String text) {}

    /** A comment of the signed-in person. */
    record MyComment(long id) {}

    private final CommentService comments;

    CommentController(CommentService comments) {
        this.comments = comments;
    }

    /** Newest first. For the next page, send the last number as {@code before}. Empty when the report has ended, was hidden or never was. */
    @GetMapping("/reports/{report}/comments")
    CommentPage comments(@PathVariable long report, @RequestParam(required = false) Long before) {
        return comments.of(report, before == null ? Long.MAX_VALUE : before);
    }

    /** Which comments on this report I wrote and which I reported. */
    @GetMapping("/me/reports/{report}/comments")
    MyComments myComments(@PathVariable long report, HttpServletRequest request) {
        return comments.mine(SignedIn.userId(request), report);
    }

    /** The same text sent again within ten minutes gives the first one back. */
    @PostMapping("/me/reports/{report}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    MyComment say(@PathVariable long report, @Valid @RequestBody NewComment body, HttpServletRequest request) {
        return new MyComment(comments.say(SignedIn.userId(request), report, body.text()));
    }

    @DeleteMapping("/me/comments/{comment}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unsay(@PathVariable long comment, HttpServletRequest request) {
        comments.unsay(SignedIn.userId(request), comment);
    }

    /** Asks the admin to look at a bad comment. Sending it again changes nothing. */
    @PutMapping("/me/comment-flags/{comment}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void flagComment(@PathVariable long comment, HttpServletRequest request) {
        comments.flag(SignedIn.userId(request), comment);
    }

    /** The reported ones, newest first. For the next page, send the last number as {@code before}. */
    @GetMapping("/admin/comments")
    FlaggedPage flaggedComments(@RequestParam(required = false) Long before, HttpServletRequest request) {
        return comments.flagged(SignedIn.userId(request), before == null ? Long.MAX_VALUE : before);
    }

    /** Any comment can be deleted, also one that nobody reported. */
    @DeleteMapping("/admin/comments/{comment}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteComment(@PathVariable long comment, HttpServletRequest request) {
        comments.delete(SignedIn.userId(request), comment);
    }
}
