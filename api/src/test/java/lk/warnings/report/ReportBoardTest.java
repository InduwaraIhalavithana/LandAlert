package lk.warnings.report;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** What visitors get while the database is down. No database here: the repository is a fake that can fail or hang. */
@ExtendWith(OutputCaptureExtension.class)
class ReportBoardTest {
    private final ReportRepository repository = mock(ReportRepository.class);
    private final ReportBoard board = new ReportBoard(repository, JsonMapper.builder().build());
    private final Instant now = Instant.now();

    private Report ending(long id, Duration left) {
        return new Report(id, Report.Type.FLOOD, 7, 80, List.of("LK-1103"), Report.State.NEW, 0, now.minusSeconds(60), null, now.plus(left), false);
    }

    private void databaseIsDown() {
        reset(repository);
        when(repository.active()).thenThrow(new DataAccessResourceFailureException("down"));
    }

    @Test void with_the_database_down_the_last_reports_stay_and_are_called_old() {
        when(repository.active()).thenReturn(List.of(ending(1, Duration.ofHours(2))));
        board.keepUp();
        databaseIsDown();
        board.keepUp();
        board.changed();
        assertTrue(board.at(now).live());
        var later = board.at(now.plusSeconds(60));
        assertFalse(later.live());
        assertEquals(List.of(1L), later.reports().stream().map(Report::id).toList());
        assertTrue(Duration.between(now, later.asOf()).abs().toSeconds() < 10, "The time says how old the list is");
        verify(repository, times(2)).active();   // reading the list never waits for the database
    }

    /** The first reading that works can come from a change, before the regular one. */
    @Test void each_time_the_database_goes_down_is_logged_once(CapturedOutput log) {
        for (int time = 1; time <= 2; time++) {
            databaseIsDown();
            board.keepUp();
            board.keepUp();
            assertEquals(time, log.getAll().split("The reports cannot be read,", -1).length - 1);
            reset(repository);
            when(repository.active()).thenReturn(List.of());
            board.changed();
            assertEquals(time, log.getAll().split("The reports can be read again", -1).length - 1);
        }
    }

    @Test void a_report_leaves_at_its_own_end_time_also_when_the_database_is_down() {
        when(repository.active()).thenReturn(List.of(ending(1, Duration.ofHours(3)), ending(2, Duration.ofHours(6))));
        board.keepUp();
        databaseIsDown();
        assertEquals(2, board.at(now.plus(Duration.ofHours(2))).reports().size());
        assertEquals(List.of(2L), board.at(now.plus(Duration.ofHours(3))).reports().stream().map(Report::id).toList());
        assertEquals(List.of(), board.at(now.plus(Duration.ofHours(6))).reports());
    }

    private String sent(Instant when) {
        return new String(board.answer(when).plain(), StandardCharsets.UTF_8);
    }

    /** Writing the list once for everybody must never show more than reading it would. */
    @Test void the_list_that_is_sent_is_made_once_and_again_when_something_changes() throws Exception {
        when(repository.active()).thenReturn(List.of(ending(1, Duration.ofSeconds(5)), ending(2, Duration.ofHours(6))));
        board.keepUp();
        assertSame(board.answer(now), board.answer(now.plusSeconds(4)));
        assertTrue(sent(now.plusSeconds(4)).contains("\"id\":1,"));
        assertFalse(sent(now.plusSeconds(5)).contains("\"id\":1,"), "It ended");
        assertTrue(sent(now.plusSeconds(5)).contains("\"live\":true"));
        assertTrue(sent(now.plusSeconds(60)).contains("\"live\":false"), "It is old");
        assertEquals("[]", sent(now.plus(Duration.ofHours(6))).replaceAll(".*\"reports\":(.*)}", "$1"));
        reset(repository);
        when(repository.active()).thenReturn(List.of(ending(3, Duration.ofHours(1))));
        board.changed();
        assertTrue(sent(now.plusSeconds(4)).contains("\"id\":3,"), "A change is seen at once");
        var answer = board.answer(now);
        assertArrayEquals(answer.plain(), new GZIPInputStream(new ByteArrayInputStream(answer.zipped())).readAllBytes());
    }

    @Test void when_nothing_was_ever_read_it_is_an_error_and_not_an_empty_list() {
        databaseIsDown();
        assertThrows(DataAccessException.class, () -> board.at(now));
        reset(repository);
        when(repository.active()).thenReturn(List.of());
        assertEquals(List.of(), board.at(now).reports());
        assertTrue(board.at(now).live());
    }

    @Test void a_database_that_is_stuck_holds_nobody_up() throws Exception {
        when(repository.active()).thenReturn(List.of(ending(1, Duration.ofHours(2))));
        board.keepUp();
        CountDownLatch asked = new CountDownLatch(1), answer = new CountDownLatch(1);
        reset(repository);
        when(repository.active()).thenAnswer(i -> {
            asked.countDown();
            answer.await();
            return List.of();
        });
        CompletableFuture<Void> stuck = CompletableFuture.runAsync(board::keepUp);
        try {
            assertTrue(asked.await(5, TimeUnit.SECONDS));
            assertTimeoutPreemptively(Duration.ofSeconds(1), () -> assertEquals(1, board.at(now.plusSeconds(60)).reports().size()));
            assertTimeoutPreemptively(Duration.ofSeconds(4), board::changed);
        } finally {
            answer.countDown();
        }
        stuck.get(5, TimeUnit.SECONDS);
        assertEquals(List.of(), board.at(now).reports());
    }

    /** Reading the list as the database does it: what is saved when the reading starts. The first reading then waits for {@code go}. */
    private void readsSlowly(List<Report> saved, CountDownLatch asked, CountDownLatch go, boolean secondFails) {
        AtomicInteger readings = new AtomicInteger();
        when(repository.active()).thenAnswer(i -> {
            int reading = readings.incrementAndGet();
            List<Report> found = List.copyOf(saved);
            if (reading == 1) {
                asked.countDown();
                go.await();
            }
            if (reading == 2 && secondFails) throw new DataAccessResourceFailureException("down");
            return found;
        });
    }

    /** Several people save something while the list is being read; returns when all of them are waiting. */
    private List<Thread> changesDuringAReading(int people, List<Report> saved, CountDownLatch asked) throws Exception {
        List<Thread> waiting = new ArrayList<>();
        waiting.add(new Thread(board::keepUp));
        waiting.get(0).start();
        assertTrue(asked.await(5, TimeUnit.SECONDS));
        for (int i = 0; i < people; i++) {
            long id = 100 + i;
            saved.add(ending(id, Duration.ofHours(2)));
            Thread person = new Thread(() -> {
                board.changed();
                if (board.at(now).reports().stream().noneMatch(r -> r.id() == id)) missing.incrementAndGet();
            });
            person.start();
            waiting.add(person);
        }
        for (Thread t : waiting.subList(1, waiting.size()))
            for (int i = 0; i < 1000 && t.getState() != Thread.State.TIMED_WAITING; i++) Thread.sleep(1);
        assertTrue(waiting.stream().skip(1).allMatch(t -> t.getState() == Thread.State.TIMED_WAITING), "All of them wait");
        return waiting;
    }

    private final AtomicInteger missing = new AtomicInteger();

    /** The reading that is under way started before their change was saved, so it is not enough. One new reading is, for all of them. */
    @Test void changes_at_the_same_time_share_one_reading_and_each_person_sees_the_own_change() throws Exception {
        List<Report> saved = new CopyOnWriteArrayList<>();
        CountDownLatch asked = new CountDownLatch(1), go = new CountDownLatch(1);
        readsSlowly(saved, asked, go, false);
        List<Thread> all = changesDuringAReading(20, saved, asked);
        go.countDown();
        for (Thread t : all) t.join(5000);
        assertEquals(0, missing.get(), "People who do not see what they just saved");
        verify(repository, times(2)).active();
    }

    @Test void a_shared_reading_that_fails_is_done_again_by_the_next_person() throws Exception {
        List<Report> saved = new CopyOnWriteArrayList<>();
        CountDownLatch asked = new CountDownLatch(1), go = new CountDownLatch(1);
        readsSlowly(saved, asked, go, true);
        List<Thread> all = changesDuringAReading(5, saved, asked);
        go.countDown();
        for (Thread t : all) t.join(5000);
        assertEquals(5, board.at(now).reports().size());
        verify(repository, times(3)).active();
    }

    /** While the list is being made, others change something and ask for it. One new list is enough for all of them, but the one being made is not. */
    @Test void visitors_who_wait_share_one_new_list_and_it_is_never_older_than_what_they_came_for() throws Exception {
        CountDownLatch making = new CountDownLatch(1), go = new CountDownLatch(1);
        AtomicInteger made = new AtomicInteger();
        List<String> slow = new AbstractList<>() {
            @Override public int size() {
                return 1;
            }

            @Override public String get(int i) {
                making.countDown();
                try {
                    go.await();
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                if (made.incrementAndGet() > 1) board.changed();   // as in real use: somebody votes while each list is being made
                return "LK-1103";
            }
        };
        List<Report> saved = new CopyOnWriteArrayList<>();
        saved.add(new Report(1, Report.Type.FLOOD, 7, 80, slow, Report.State.NEW, 0, now.minusSeconds(60), null, now.plusSeconds(7200), false));
        when(repository.active()).thenAnswer(i -> List.copyOf(saved));
        board.keepUp();
        List<Thread> visitors = new ArrayList<>();
        visitors.add(new Thread(() -> board.answer(now)));
        visitors.get(0).start();
        assertTrue(making.await(5, TimeUnit.SECONDS));
        Set<ReportBoard.Answer> lists = ConcurrentHashMap.newKeySet();
        for (int i = 0; i < 20; i++) {
            long id = 100 + i;
            saved.add(ending(id, Duration.ofHours(2)));
            board.changed();
            Thread visitor = new Thread(() -> {
                var got = board.answer(now);
                lists.add(got);
                if (!new String(got.plain(), StandardCharsets.UTF_8).contains("\"id\":" + id + ",")) missing.incrementAndGet();
            });
            visitor.start();
            for (int wait = 0; wait < 1000 && visitor.getState() != Thread.State.BLOCKED; wait++) Thread.sleep(1);
            assertEquals(Thread.State.BLOCKED, visitor.getState(), "It waits");
            visitors.add(visitor);
        }
        go.countDown();
        for (Thread t : visitors) t.join(5000);
        assertEquals(0, missing.get(), "Visitors who got a list without the newest change");
        assertEquals(1, lists.size(), "New lists made for 20 visitors");
    }
}
