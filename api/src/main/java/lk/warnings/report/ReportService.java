package lk.warnings.report;

import lk.warnings.account.AccountDeleted;
import lk.warnings.division.AreaFinder;
import lk.warnings.limit.Limits;
import lk.warnings.report.ReportBoard.ReportList;
import lk.warnings.report.ReportRepository.Flagged;
import lk.warnings.report.ReportRepository.MyVote;
import lk.warnings.report.ReportRepository.Posted;
import lk.warnings.report.ReportRepository.Voted;
import lk.warnings.web.Refused;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Posting, voting on, deleting and reading community warnings. The user's id always comes from the session, never from the request. */
@Service
class ReportService {
    record Spot(double latitude, double longitude) {}

    /** How far a person may be from what they report. */
    static final int NEARBY_METRES = 2000;
    static final int TRIES_AN_HOUR = 30, POSTS_A_DAY = 3, VOTES_AN_HOUR = 60, FLAGS_A_DAY = 20;
    static final Duration BETWEEN_POSTS = Duration.ofMinutes(10);

    private final ReportRepository reports;
    private final ReportBoard board;
    private final AreaFinder areas;
    private final Limits limits;
    private final TransactionTemplate transaction;

    ReportService(ReportRepository reports, ReportBoard board, AreaFinder areas, Limits limits, TransactionTemplate transaction) {
        this.reports = reports;
        this.board = board;
        this.areas = areas;
        this.limits = limits;
        this.transaction = transaction;
    }

    ReportList all() {
        return board.at(Instant.now());
    }

    List<Long> of(long user) {
        return reports.of(user);
    }

    /** {@code me} is only compared with the pin and then forgotten. Never store, log or answer it. */
    long post(long user, Report.Type type, Spot pin, Spot me, List<Long> different) {
        limits.take("report-try", String.valueOf(user), TRIES_AN_HOUR, Duration.ofHours(1));
        List<String> found = areas.at(pin.latitude(), pin.longitude());
        if (found.isEmpty()) throw new Refused(HttpStatus.BAD_REQUEST, Refused.Reason.OUTSIDE, "This spot is not in Sri Lanka.");
        mustBeNear(pin, me);
        long id = Objects.requireNonNull(transaction.execute(t -> {
            Posted posted = reports.post(user, type, round(pin.latitude()), round(pin.longitude()), found, different);
            if (!posted.near().isEmpty()) throw sameNearby(posted.near());
            if (posted.blocked()) throw blocked();
            if (posted.id() == null) throw Refused.signedOut();
            // Last, so that only a post that is really made counts.
            limits.takeWithCaller("report-pause", String.valueOf(user), 1, BETWEEN_POSTS);
            limits.takeWithCaller("report-day", String.valueOf(user), POSTS_A_DAY, Duration.ofDays(1));
            return posted.id();
        }));
        board.changed();
        return id;
    }

    List<MyVote> votesOf(long user) {
        return reports.votesOf(user);
    }

    /** Also the "yes" to "Is it this one?". {@code me} is only compared, as in post. */
    MyVote vote(long user, long id, Report.Vote vote, Spot me) {
        limits.take("vote-try", String.valueOf(user), VOTES_AN_HOUR, Duration.ofHours(1));
        mustBeNear(reports.spot(id).orElseThrow(ReportService::ended), me);
        Voted voted = Objects.requireNonNull(transaction.execute(t -> reports.vote(user, id, vote)));
        switch (voted) {
            case COUNTED, SAVED -> board.changed();
            case OWN -> throw own();
            case BLOCKED -> throw blocked();
            case CLEARED -> throw new Refused(HttpStatus.CONFLICT, Refused.Reason.REPORT_CLEARED, "This warning is already marked as over.");
            case NONE -> throw ended();
            case GONE -> throw Refused.signedOut();
        }
        return new MyVote(id, vote, voted == Voted.COUNTED);
    }

    List<Long> flagsOf(long user) {
        return reports.flagsOf(user);
    }

    /** From anywhere, because it only asks the admin to look. A person who is blocked may still do it. */
    void flag(long user, long id) {
        limits.take("flag", String.valueOf(user), FLAGS_A_DAY, Duration.ofDays(1));
        Flagged flagged = Objects.requireNonNull(transaction.execute(t -> reports.flag(user, id)));
        switch (flagged) {
            case FLAGGED -> { }   // nobody sees it but the admin: AdminNews mails it
            case OWN -> throw own();
            case NONE -> throw ended();
            case GONE -> throw Refused.signedOut();
        }
    }

    void withdraw(long user, long id) {
        switch (Objects.requireNonNull(transaction.execute(t -> reports.withdraw(user, id)))) {
            case DELETED -> board.changed();
            case CONFIRMED -> throw new Refused(HttpStatus.CONFLICT, Refused.Reason.REPORT_STAYS, "Someone has confirmed this warning, so it stays.");
            case NONE -> throw ended();
        }
    }

    /** Part of the deletion's own transaction: either both happen or neither. */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void forget(AccountDeleted account) {
        reports.forget(account.id());
    }

    /** Not before it is saved, or the board would read the old reports again. */
    @TransactionalEventListener
    public void forgotten(AccountDeleted account) {
        board.changed();
    }

    @Scheduled(cron = "0 20 * * * *")
    void removeOld() {
        reports.removeOld();
    }

    /** Written so that a distance which is not a number is refused too. */
    private static void mustBeNear(Spot pin, Spot me) {
        if (!(metres(pin, me) <= NEARBY_METRES))
            throw new Refused(HttpStatus.FORBIDDEN, Refused.Reason.TOO_FAR, "You can only do this for something near you.");
    }

    private static Refused own() {
        return new Refused(HttpStatus.FORBIDDEN, Refused.Reason.OWN_REPORT, "You cannot confirm, dispute or flag your own warning.");
    }

    private static Refused blocked() {
        return new Refused(HttpStatus.FORBIDDEN, Refused.Reason.BLOCKED, "You cannot post or vote, because three of your warnings were hidden as fake.");
    }

    static Refused ended() {
        return new Refused(HttpStatus.NOT_FOUND, Refused.Reason.NO_REPORT, "There is no such warning.");
    }

    /** The same sum as metres() in report_rules. Done here, so that where a person is never reaches the database. */
    static double metres(Spot a, Spot b) {
        double degree = 111_195, up = (b.latitude() - a.latitude()) * degree;
        double across = (b.longitude() - a.longitude()) * degree * Math.cos(Math.toRadians((a.latitude() + b.latitude()) / 2));
        return Math.hypot(up, across);
    }

    private static BigDecimal round(double degrees) {
        return BigDecimal.valueOf(degrees).setScale(4, RoundingMode.HALF_UP);
    }

    private static Refused sameNearby(List<Long> near) {
        Refused e = new Refused(HttpStatus.CONFLICT, Refused.Reason.SAME_NEARBY, "The same is already marked close by. Is it this one?");
        e.getBody().setProperty("near", near);
        return e;
    }
}
