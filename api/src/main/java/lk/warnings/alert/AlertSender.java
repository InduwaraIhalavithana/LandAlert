package lk.warnings.alert;

import jakarta.annotation.PreDestroy;
import lk.warnings.alert.AlertRepository.Kind;
import lk.warnings.alert.AlertRepository.Message;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Looks every few seconds whether people have to be told something, and sends it. On threads of its own: the one of the timers also keeps
 * the public list up to date, and the others send mail. No connection to the database is held while a push service is answering.
 */
@Component
class AlertSender {
    /** What the service worker of the website (sw.js) shows. {@code again}: make a sound although it replaces an earlier one. */
    record Shown(String title, String body, String url, String tag, boolean again) {}

    private static final Logger LOG = LoggerFactory.getLogger(AlertSender.class);
    /** A small batch: one that waits for a silent push service holds up a new alert for half a minute at most. */
    static final int AT_ONCE = 4, BATCH = 12, MOST_TRIES = 20;
    private static final Duration FIRST_WAIT = Duration.ofSeconds(10), LONGEST_WAIT = Duration.ofMinutes(10), LONGEST_ASKED = Duration.ofHours(1);

    private final AlertRepository alerts;
    private final WebPush push;
    private final PushKey key;
    private final PushServices services;
    private final JsonMapper json;
    private final ExecutorService looking = Executors.newSingleThreadExecutor(r -> new Thread(r, "alerts"));
    private final ExecutorService sending = Executors.newFixedThreadPool(AT_ONCE, r -> new Thread(r, "alert-sender"));
    private final AtomicBoolean busy = new AtomicBoolean();
    private volatile boolean down;

    AlertSender(AlertRepository alerts, WebPush push, PushKey key, PushServices services, JsonMapper json) {
        this.alerts = alerts;
        this.push = push;
        this.key = key;
        this.services = services;
        this.json = json;
    }

    @Scheduled(initialDelayString = "${app.alerts-every}", fixedDelayString = "${app.alerts-every}")
    void look() {
        if (!busy.compareAndSet(false, true)) return;   // still sending
        looking.execute(() -> {
            try {
                run();
                if (down) LOG.info("Alerts can be sent again");
                down = false;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException e) {
                // Everything is still in the database, so the next look goes on with it.
                if (!down) LOG.error("Alerts could not be sent: {}", e.getClass().getSimpleName());
                down = true;
            } finally {
                busy.set(false);
            }
        });
    }

    /** Until nothing is left to do now. */
    void run() throws InterruptedException {
        while (true) {
            alerts.giveUp();
            for (long alert : alerts.open()) LOG.info("Alert {} goes to {} devices", alert, alerts.plan(alert, key.open()));
            List<Long> due = alerts.due(BATCH);
            if (due.isEmpty()) return;
            List<Callable<Void>> work = new ArrayList<>();
            for (long id : due) work.add(() -> {
                send(id);
                return null;
            });
            for (Future<Void> done : sending.invokeAll(work)) {
                try {
                    done.get();
                } catch (ExecutionException e) {
                    throw new IllegalStateException("A message was not sent", e.getCause());
                }
            }
        }
    }

    private void send(long id) throws InterruptedException {
        Message m = alerts.take(id).orElse(null);
        if (m == null) return;
        if (!services.knows(m.endpoint())) {   // the list may have become shorter since it was saved
            alerts.gone(m.device(), m.endpoint());
            return;
        }
        WebPush.Answer answer = push.send(m.endpoint(), m.browserKey(), m.secret(), json.writeValueAsString(shown(m)), Duration.ofSeconds(m.life()), "warning-" + m.report());
        int status = answer.status();
        Integer said = status == 0 ? null : (Integer) status;
        boolean mayHave = m.mayHave() || status == 0;
        if (status >= 200 && status < 300) alerts.sent(id, status);
        else if (status == 404 || status == 410) alerts.gone(m.device(), m.endpoint());
        else if ((status == 0 || status == 429 || status >= 500) && m.tries() < MOST_TRIES) alerts.again(id, said, mayHave, pause(m.tries(), answer.retryAfter()));
        else {
            // Never the address, and not whose device it is.
            LOG.warn("Message {} was not taken by the push service: {}", id, status == 0 ? "no answer" : status);
            alerts.failed(id, said, mayHave);
        }
    }

    /** Longer each time, or as long as the push service asks for. */
    static Duration pause(int tries, Duration asked) {
        Duration own = tries > 5 ? LONGEST_WAIT : FIRST_WAIT.multipliedBy((long) Math.pow(3, tries - 1.0));
        if (own.compareTo(LONGEST_WAIT) > 0) own = LONGEST_WAIT;
        Duration theirs = asked.compareTo(LONGEST_ASKED) > 0 ? LONGEST_ASKED : asked;
        return own.compareTo(theirs) > 0 ? own : theirs;
    }

    private static Shown shown(Message m) {
        AlertText.Text text = AlertText.of(m.kind(), m.type(), m.place(), m.wholeArea(), m.approved(), m.language());
        // One about the same warning takes the place of the one before, also when a message arrives twice.
        return new Shown(text.title(), text.body(), m.kind() == Kind.HIDDEN ? "/warnings" : "/warnings/" + m.report(), "warning-" + m.report(), m.kind() != Kind.WARNING);
    }

    /** Lets the messages that are on their way finish. */
    @PreDestroy
    void stop() throws InterruptedException {
        looking.shutdownNow();
        sending.shutdown();
        if (!sending.awaitTermination(15, TimeUnit.SECONDS)) sending.shutdownNow();
    }
}
