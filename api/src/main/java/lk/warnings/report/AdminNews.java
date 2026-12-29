package lk.warnings.report;

import lk.warnings.limit.Limits;
import lk.warnings.mail.Mailer;
import lk.warnings.report.ReviewRepository.News;
import lk.warnings.web.Refused;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;

/**
 * Mails the admin about flagged and disputed reports and flagged comments. It looks for them by itself, so flagging and voting never wait for mail or fail
 * with it, and what could not be sent is in the next mail. Each is counted in one mail only.
 */
@Component
class AdminNews {
    static final Duration BETWEEN_MAILS = Duration.ofMinutes(10);

    private final ReviewRepository reviews;
    private final CommentRepository comments;
    private final Limits limits;
    private final Mailer mailer;
    private final TransactionTemplate transaction;
    private final String admin;

    AdminNews(ReviewRepository reviews, CommentRepository comments, Limits limits, Mailer mailer, TransactionTemplate transaction, @Value("${app.admin-email}") String admin) {
        this.reviews = reviews;
        this.comments = comments;
        this.limits = limits;
        this.mailer = mailer;
        this.transaction = transaction;
        this.admin = admin.strip();
    }

    /** In the background, because the thread of the timers also keeps the public list up to date. */
    @Scheduled(initialDelayString = "${app.admin-news-every}", fixedDelayString = "${app.admin-news-every}")
    void look() {
        mailer.later(this::send);
    }

    /** When the mail cannot be sent, nothing is saved: not that the admin was told, and not that there was a mail. */
    void send() {
        try {
            transaction.executeWithoutResult(t -> {
                if (reviews.news().isEmpty() && comments.news().isEmpty()) return;
                // A second copy of the API waits here for the first one, and is then refused.
                limits.takeWithCaller("admin-news", "all", 1, BETWEEN_MAILS);
                List<News> news = reviews.news();
                List<Long> said = comments.news();
                mailer.sendOnce(admin, "LandAlert: warnings to look at", text(news, said.size()));
                if (!news.isEmpty()) reviews.told(news);
                if (!said.isEmpty()) comments.told(said);
            });
        } catch (Refused e) {
            if (e.getStatusCode().value() != 429) throw e;   // too soon after the last mail: they wait for the next one
        }
    }

    /** No places, no people and no comments: a mail can be read by others. */
    private static String text(List<News> news, int comments) {
        return """
            New since the last mail:

            Flagged: %d
            Disputed: %d
            Reported comments: %d

            Sign in to the admin page of LandAlert to look at them. Until you hide or delete one, everyone can see it until the warning ends.
            """.formatted(news.stream().filter(News::flagged).count(), news.stream().filter(News::disputed).count(), comments);
    }
}
