package lk.warnings.report;

import lk.warnings.admin.AdminLog;
import lk.warnings.admin.AdminLog.Action;
import lk.warnings.report.ReviewRepository.Banned;
import lk.warnings.report.ReviewRepository.Hidden;
import lk.warnings.report.ReviewRepository.Review;
import lk.warnings.web.Refused;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Objects;

/** What the admin does with bad reports and the people who post them. Each change is saved together with its line in the log. */
@Service
class ReviewService {
    /** {@code me}: the admin's own account, the only one that cannot be blocked. {@code comments}: so many reported comments wait in the other list. */
    record ReviewPage(List<Review> reports, boolean more, long me, int comments) {}

    private final ReviewRepository reviews;
    private final CommentRepository comments;
    private final Blocks blocks;
    private final ReportBoard board;
    private final AdminLog log;
    private final TransactionTemplate transaction;

    ReviewService(ReviewRepository reviews, CommentRepository comments, Blocks blocks, ReportBoard board, AdminLog log, TransactionTemplate transaction) {
        this.reviews = reviews;
        this.comments = comments;
        this.blocks = blocks;
        this.board = board;
        this.log = log;
        this.transaction = transaction;
    }

    ReviewPage page(long admin, boolean hidden, long before) {
        List<Review> found = hidden ? reviews.hidden(before) : reviews.open(before);
        return new ReviewPage(found.stream().limit(ReviewRepository.PAGE).toList(), found.size() > ReviewRepository.PAGE, admin, comments.waiting());
    }

    void hide(long admin, long id) {
        Hidden hidden = Objects.requireNonNull(transaction.execute(t -> {
            Hidden result = reviews.hide(id);
            if (result == Hidden.HIDDEN) log.add(admin, Action.HIDDEN, id);
            return result;
        }));
        if (hidden == Hidden.NONE) throw ReportService.ended();
        board.changed();
    }

    /** Blocking someone who is blocked already changes nothing. */
    void block(long admin, long account) {
        if (account == admin) throw new Refused(HttpStatus.FORBIDDEN, Refused.Reason.ADMIN_NOT_BLOCKED, "The admin cannot be blocked.");
        transaction.executeWithoutResult(t -> {
            Banned result = reviews.block(account);
            if (result == Banned.NONE) throw new Refused(HttpStatus.NOT_FOUND, Refused.Reason.NO_ACCOUNT, "This account is gone.");
            if (result == Banned.BLOCKED) log.add(admin, Action.BLOCKED, account);
        });
    }

    List<Blocks.Blocked> blocked() {
        return blocks.all();
    }

    void unblock(long admin, long account) {
        transaction.executeWithoutResult(t -> {
            if (!reviews.unblock(account)) throw new Refused(HttpStatus.NOT_FOUND, Refused.Reason.NOT_BLOCKED, "This person is not blocked.");
            log.add(admin, Action.UNBLOCKED, account);
        });
    }
}
