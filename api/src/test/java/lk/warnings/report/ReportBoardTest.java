package lk.warnings.report;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** What visitors get while the database is down. No database here: the repository is a fake that can fail or hang. */
@ExtendWith(OutputCaptureExtension.class)
class ReportBoardTest {
    private final ReportRepository repository = mock(ReportRepository.class);
    private final ReportBoard board = new ReportBoard(repository);
    private final Instant now = Instant.now();

    private Report ending(long id, Duration left) {
        return new Report(id, Report.Type.FLOOD, 7, 80, List.of("LK-1103"), Report.State.NEW, 0, now.minusSeconds(60), null, now.plus(left));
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
}
