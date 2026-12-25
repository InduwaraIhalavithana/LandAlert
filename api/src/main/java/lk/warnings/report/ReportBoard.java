package lk.warnings.report;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.zip.GZIPOutputStream;

/**
 * The active reports, kept in memory and read again every few seconds. So reading never waits for the database, however many people
 * look at once, and it goes on with the last known reports when the database is down or stuck.
 */
@Component
class ReportBoard {
    /** {@code live} is false when the reports could not be read for a while: the page must then say how old they are. */
    record ReportList(Instant asOf, boolean live, List<Report> reports) {}

    /** The list as it is sent, plain and zipped. Good from {@code from} until {@code until}, when a report ends or the list becomes old. */
    record Answer(Known known, Instant from, Instant until, byte[] plain, byte[] zipped) {}

    record Known(Instant asOf, List<Report> reports) {}

    private static final Logger LOG = LoggerFactory.getLogger(ReportBoard.class);
    static final Duration OLD = Duration.ofSeconds(20);

    private final ReportRepository repository;
    private final JsonMapper json;
    private final ReentrantLock reading = new ReentrantLock();
    private volatile Known known;
    private volatile Answer answer;
    private volatile boolean down;

    ReportBoard(ReportRepository repository, JsonMapper json) {
        this.repository = repository;
        this.json = json;
    }

    /** A report leaves at its own end time, also when the database cannot say so. Nothing known yet is an error, never an empty list. */
    ReportList at(Instant now) {
        return list(last(), now);
    }

    private Known last() {
        if (known == null) read();
        Known k = known;
        if (k == null) throw new DataAccessResourceFailureException("The reports were never read");
        return k;
    }

    private static ReportList list(Known k, Instant now) {
        return new ReportList(k.asOf(), k.asOf().plus(OLD).isAfter(now), k.reports().stream().filter(r -> r.endsAt().isAfter(now)).toList());
    }

    /** The same for everyone, so it is written and zipped once and not for each visitor. That was the slowest part with thousands of reports. */
    Answer answer(Instant now) {
        Known k = last();
        Answer a = answer;
        if (fits(a, k, now)) return a;
        synchronized (this) {
            if (fits(answer, k, now)) return answer;
            ReportList list = list(k, now);
            Instant until = list.live() ? k.asOf().plus(OLD) : Instant.MAX;
            for (Report r : list.reports()) if (r.endsAt().isBefore(until)) until = r.endsAt();
            byte[] plain = json.writeValueAsBytes(list);
            answer = new Answer(k, now, until, plain, zipped(plain));
            return answer;
        }
    }

    private static boolean fits(Answer a, Known k, Instant now) {
        return a != null && a.known() == k && !now.isBefore(a.from()) && now.isBefore(a.until());
    }

    private static byte[] zipped(byte[] plain) {
        var out = new ByteArrayOutputStream();
        try (var zip = new GZIPOutputStream(out)) {
            zip.write(plain);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    /** Right after a change was saved, so the person sees it at once. When this fails, the next regular reading brings it. */
    void changed() {
        try {
            read();
        } catch (DataAccessException e) {
            LOG.warn("The reports could not be read after a change");
        }
    }

    @Scheduled(fixedDelay = 5000)
    void keepUp() {
        try {
            read();
        } catch (DataAccessException e) {
            if (!down) LOG.error("The reports cannot be read, so visitors get the last known ones: {}", e.getClass().getSimpleName());
            down = true;
        }
    }

    /** One at a time, so an older answer never replaces a newer one. Does not queue behind a database that is stuck. */
    private void read() {
        try {
            if (!reading.tryLock(2, TimeUnit.SECONDS)) return;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        try {
            Instant start = Instant.now();
            known = new Known(start, List.copyOf(repository.active()));
            // Here and not in keepUp: a change can be the first to get through, and the next failure must be logged again.
            if (down) LOG.info("The reports can be read again");
            down = false;
        } finally {
            reading.unlock();
        }
    }
}
