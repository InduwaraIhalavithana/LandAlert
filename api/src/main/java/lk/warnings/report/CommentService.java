package lk.warnings.report;

import lk.warnings.admin.AdminLog;
import lk.warnings.admin.AdminLog.Action;
import lk.warnings.limit.Limits;
import lk.warnings.report.CommentRepository.Comment;
import lk.warnings.report.CommentRepository.FlaggedComment;
import lk.warnings.report.CommentRepository.Said;
import lk.warnings.report.CommentRepository.Saying;
import lk.warnings.web.Refused;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/** Short texts under a warning. The user's id always comes from the session. A text is never logged and never mailed. */
@Service
class CommentService {
    record CommentPage(List<Comment> comments, boolean more) {}

    /** The numbers of the comments on one report that a person wrote and reported. */
    record MyComments(List<Long> own, List<Long> flagged) {}

    /** {@code me}: the admin's own account, the only one that cannot be blocked. */
    record FlaggedPage(List<FlaggedComment> comments, boolean more, long me) {}

    static final int LONGEST = 300, AN_HOUR = 30, TRIES_AN_HOUR = 60;

    private final CommentRepository comments;
    private final Limits limits;
    private final AdminLog log;
    private final TransactionTemplate transaction;

    CommentService(CommentRepository comments, Limits limits, AdminLog log, TransactionTemplate transaction) {
        this.comments = comments;
        this.limits = limits;
        this.log = log;
        this.transaction = transaction;
    }

    CommentPage of(long report, long before) {
        List<Comment> found = comments.of(report, before);
        return new CommentPage(found.stream().limit(CommentRepository.PAGE).toList(), found.size() > CommentRepository.PAGE);
    }

    MyComments mine(long user, long report) {
        return new MyComments(comments.by(user, report), comments.flaggedBy(user, report));
    }

    long say(long user, long report, String written) {
        limits.take("comment-try", String.valueOf(user), TRIES_AN_HOUR, Duration.ofHours(1));
        String text = clean(written);
        Saying saying = Objects.requireNonNull(transaction.execute(t -> {
            Saying s = comments.say(user, report, text);
            // Last, so that only a comment that is really made counts.
            if (s.result() == Said.SAID) limits.takeWithCaller("comment", String.valueOf(user), AN_HOUR, Duration.ofHours(1));
            return s;
        }));
        return switch (saying.result()) {
            case SAID, SAME -> saying.id();
            case CLEARED -> throw ReportService.cleared();
            case BLOCKED -> throw ReportService.blocked();
            case NONE -> throw ReportService.ended();
            case GONE -> throw Refused.signedOut();
        };
    }

    void unsay(long user, long id) {
        if (!Boolean.TRUE.equals(transaction.execute(t -> comments.unsay(user, id)))) throw gone();
    }

    /** Counts together with reported warnings. A person who is blocked may still do it. */
    void flag(long user, long id) {
        limits.take("flag", String.valueOf(user), ReportService.FLAGS_A_DAY, Duration.ofDays(1));
        switch (Objects.requireNonNull(transaction.execute(t -> comments.flag(user, id)))) {
            case FLAGGED -> { }   // nobody sees it but the admin: AdminNews mails it
            case OWN -> throw new Refused(HttpStatus.FORBIDDEN, Refused.Reason.OWN_COMMENT, "You cannot report your own comment.");
            case NONE -> throw gone();
            case GONE -> throw Refused.signedOut();
        }
    }

    FlaggedPage flagged(long admin, long before) {
        List<FlaggedComment> found = comments.flagged(before);
        return new FlaggedPage(found.stream().limit(CommentRepository.ADMIN_PAGE).toList(), found.size() > CommentRepository.ADMIN_PAGE, admin);
    }

    void delete(long admin, long id) {
        transaction.executeWithoutResult(t -> {
            if (!comments.delete(id)) throw gone();
            log.add(admin, Action.COMMENT_DELETED, id);
        });
    }

    /**
     * Without spaces around it, and with at most one empty line in a row. Counts characters as Oracle does, so one emoji is one and not two.
     * Refused: nothing that can be seen, control characters, half characters, and signs that turn the direction of the text around them.
     * The invisible joiners stay: Sinhala needs them.
     */
    static String clean(String written) {
        String text = written.replace("\r\n", "\n").replace('\r', '\n').replace('\t', ' ').strip().replaceAll("\n\\s*\n\\s*", "\n\n");
        boolean bad = text.codePoints().anyMatch(c -> c != '\n' && Character.isISOControl(c) || Character.getType(c) == Character.SURROGATE
            || c >= 0x202A && c <= 0x202E || c >= 0x2066 && c <= 0x2069);
        boolean seen = text.codePoints().anyMatch(c -> !Character.isWhitespace(c) && !Character.isSpaceChar(c) && Character.getType(c) != Character.FORMAT);
        if (bad || !seen || text.codePointCount(0, text.length()) > LONGEST)
            throw new Refused(HttpStatus.BAD_REQUEST, Refused.Reason.BAD_COMMENT, "A comment needs 1 to 300 normal characters.");
        return text;
    }

    private static Refused gone() {
        return new Refused(HttpStatus.NOT_FOUND, Refused.Reason.NO_COMMENT, "There is no such comment.");
    }
}
