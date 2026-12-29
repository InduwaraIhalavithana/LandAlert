package lk.warnings.report;

import lk.warnings.limit.Limits;
import lk.warnings.web.Refused;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;

/** "Notify me". The emails themselves are sent by {@link FollowNews}. */
@Service
class FollowService {
    static final int AN_HOUR = 60;

    private final FollowRepository follows;
    private final Limits limits;

    FollowService(FollowRepository follows, Limits limits) {
        this.follows = follows;
        this.limits = limits;
    }

    List<Long> of(long user) {
        return follows.of(user);
    }

    /** Also for a person who is blocked: it changes nothing for anyone else. */
    void follow(long user, long report, String language) {
        limits.take("follow", String.valueOf(user), AN_HOUR, Duration.ofHours(1));
        switch (follows.follow(user, report, language)) {
            case FOLLOWED -> { }
            case CLEARED -> throw ReportService.cleared();
            case NONE -> throw ReportService.ended();
            case GONE -> throw Refused.signedOut();
        }
    }

    /** Never refused: whoever wants no more emails gets none. */
    void unfollow(long user, long report) {
        follows.unfollow(user, report);
    }
}
