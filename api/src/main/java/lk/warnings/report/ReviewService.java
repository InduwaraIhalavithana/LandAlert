package lk.warnings.report;

import lk.warnings.admin.AdminLog;
import lk.warnings.admin.AdminLog.Action;
import lk.warnings.report.ReviewRepository.Corrected;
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
    record ReviewPage(List<Review> reports, boolean more) {}

    private final ReviewRepository reviews;
    private final Strikes strikes;
    private final ReportBoard board;
    private final AdminLog log;
    private final TransactionTemplate transaction;

    ReviewService(ReviewRepository reviews, Strikes strikes, ReportBoard board, AdminLog log, TransactionTemplate transaction) {
        this.reviews = reviews;
        this.strikes = strikes;
        this.board = board;
        this.log = log;
        this.transaction = transaction;
    }

    ReviewPage page(boolean hidden, long before) {
        List<Review> found = hidden ? reviews.hidden(before) : reviews.open(before);
        return new ReviewPage(found.stream().limit(ReviewRepository.PAGE).toList(), found.size() > ReviewRepository.PAGE);
    }

    void hide(long admin, long id, Report.HiddenReason reason) {
        Hidden hidden = Objects.requireNonNull(transaction.execute(t -> {
            Hidden result = reviews.hide(id, reason);
            if (result == Hidden.HIDDEN) log.add(admin, reason == Report.HiddenReason.FAKE ? Action.HIDDEN_FAKE : Action.HIDDEN_MISTAKE, id);
            return result;
        }));
        switch (hidden) {
            case HIDDEN, SAME -> board.changed();
            case OTHER -> throw new Refused(HttpStatus.CONFLICT, Refused.Reason.REPORT_HIDDEN, "This warning was already hidden for the other reason.");
            case NONE -> throw ReportService.ended();
        }
    }

    /** A warning hidden as fake was only a mistake: it stays hidden and its strike goes. The public list does not change. */
    void correct(long admin, long id) {
        transaction.executeWithoutResult(t -> {
            Corrected result = reviews.correct(id);
            if (result == Corrected.NONE) throw ReportService.ended();
            if (result == Corrected.CORRECTED) log.add(admin, Action.FAKE_CORRECTED, id);
        });
    }

    /** Sends the alert although the warning is not confirmed. The public list does not change. */
    void approve(long admin, long id) {
        transaction.executeWithoutResult(t -> {
            switch (reviews.approve(id)) {
                case APPROVED -> log.add(admin, Action.PUSH_APPROVED, id);
                case SAME -> { }
                case NO -> throw new Refused(HttpStatus.CONFLICT, Refused.Reason.NO_ALERT, "The alert can only be sent for a real warning that nobody has confirmed, disputed or cleared yet.");
                case NONE -> throw ReportService.ended();
            }
        });
    }

    ReviewRepository.AlertState alert(long id) {
        return reviews.alert(id);
    }

    List<Strikes.Blocked> blocked() {
        return strikes.blocked();
    }

    void unblock(long admin, long account) {
        transaction.executeWithoutResult(t -> {
            if (!reviews.unblock(account)) throw new Refused(HttpStatus.NOT_FOUND, Refused.Reason.NOT_BLOCKED, "This person is not blocked.");
            log.add(admin, Action.UNBLOCKED, account);
        });
    }
}
