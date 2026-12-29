package lk.warnings.report;

import lk.warnings.mail.Mailer;
import lk.warnings.report.FollowRepository.Follower;
import lk.warnings.report.FollowRepository.News;
import lk.warnings.web.Refused;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Sends the emails of "Notify me". It compares the state of each warning with what each person was told last, so voting and hiding know nothing
 * about it and never wait for mail. When a warning changes several times between two looks, only the newest state is sent.
 */
@Component
class FollowNews {
    private static final Logger LOG = LoggerFactory.getLogger(FollowNews.class);

    private final FollowRepository follows;
    private final Mailer mailer;
    private final String site;
    private final AtomicBoolean busy = new AtomicBoolean();

    FollowNews(FollowRepository follows, Mailer mailer, @Value("${app.site-address}") String site) {
        this.follows = follows;
        this.mailer = mailer;
        this.site = site.strip().replaceAll("/+$", "");
    }

    /** In the background, but never twice at once: codes for signing up need the other of the two threads for mail. */
    @Scheduled(initialDelayString = "${app.follow-news-every}", fixedDelayString = "${app.follow-news-every}")
    void look() {
        if (!busy.compareAndSet(false, true)) return;
        try {
            mailer.later(() -> {
                try {
                    send();
                } finally {
                    busy.set(false);
                }
            });
        } catch (Refused e) {   // too many mails are waiting, which is in the log: next time
            busy.set(false);
        }
    }

    /**
     * One email to each person. A second copy of the API can do the same at the same moment: each one is claimed first. If this stops between
     * sending and saving, the person gets that email twice, which is better than never.
     */
    void send() {
        var due = follows.due();
        if (due.isEmpty()) return;
        try {
            mailer.mustBeUp();
            for (Follower f : due) {
                if (!follows.claim(f)) continue;
                Optional<News> news = follows.news(f);
                if (news.isPresent()) tell(f, news.get());
            }
        } catch (Refused e) {
            // The mail server is down, which is in the log. Nobody's tries are used up, and everyone who is left stays due.
        }
    }

    private void tell(Follower f, News n) {
        FollowText text = FollowText.in(n.language());
        try {
            mailer.sendOnce(n.email(), text.subject(n), text.body(n, Instant.now(), site + "/warnings/" + f.report()));
        } catch (MailException e) {
            mailer.mustBeUp();   // stops everything when it is not this one address
            LOG.warn("An email about warning {} was refused: {}", f.report(), e.getClass().getSimpleName());
            follows.failed(f, n.change());
            return;
        }
        follows.told(f, n.change());
    }
}
