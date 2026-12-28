package lk.warnings.report;

import lk.warnings.FakePush;
import lk.warnings.FakePush.Got;
import lk.warnings.Visitor;
import lk.warnings.alert.AlertSteps;
import lk.warnings.report.ReportService.Spot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Who is told what about a warning, and what happens when a push service does not take it. The push service is a made-up one. */
@ExtendWith(OutputCaptureExtension.class)
class AlertTest extends ReportSteps {
    private static final AtomicInteger NEXT = new AtomicInteger();
    private static final List<Person> TURNS = new ArrayList<>();

    /** Someone with alerts on in one browser. */
    private record Listener(Person person, String endpoint) {}

    @Autowired AlertSteps alerts;

    /** A place of 10 km would also hear of the next test's warning. */
    @AfterEach void nobody_listens_any_more() {
        PUSH.delay(0);
        owner().sql("DELETE FROM device").update();
        owner().sql("DELETE FROM report WHERE sample = 1").update();
        owner().sql("UPDATE app_user SET sample = 0 WHERE sample = 1").update();
    }

    private Listener listener(Spot home, String reach) throws Exception {
        Person p = person();
        place(p, "Home", home, reach);
        return new Listener(p, device(p, "en"));
    }

    private void place(Person p, String name, Spot spot, String reach) throws Exception {
        p.browser().send(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/me/places"), "name", name, "latitude", spot.latitude(),
            "longitude", spot.longitude(), "reach", reach).andExpect(status().isCreated());
    }

    /** Turns alerts on in a browser of this person. Gives its push address. */
    private String device(Person p, String language) throws Exception {
        String endpoint = PUSH.address() + "/" + NEXT.incrementAndGet() + "-" + System.nanoTime();
        p.browser().cookies.remove("DEVICE");
        p.browser().send(put("/api/v1/me/device"), "endpoint", endpoint, "p256dh", Visitor.BROWSER_KEY, "auth", FakePush.SECRET, "language", language)
            .andExpect(status().isNoContent());
        return endpoint;
    }

    private static JsonNode shown(Got got) {
        return Visitor.JSON.readTree(got.text());
    }

    private static List<String> titles(String endpoint) {
        return PUSH.at(endpoint).stream().map(g -> shown(g).get("title").asString()).toList();
    }

    private long report(String type, Spot pin) throws Exception {
        Person poster = voter();
        for (String limit : List.of("report-pause", "report-day", "report-try")) limits.clear(limit, String.valueOf(poster.id()));
        return posted(post(poster.browser(), type, pin));
    }

    /** Making an account takes a third of a second, so the people who post and vote take turns. Whoever listens is always new. */
    @Override Person voter() throws Exception {
        if (TURNS.size() < 20) TURNS.add(super.voter());
        else TURNS.add(TURNS.remove(0));
        return TURNS.get(TURNS.size() - 1);
    }

    private Visitor admin() throws Exception {
        Visitor admin = new Visitor(mvc);
        admin.send(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/session"), "email", ADMIN_EMAIL, "password", ADMIN_PASSWORD).andExpect(status().isOk());
        return admin;
    }

    private void hide(long id) throws Exception {
        admin().send(put("/api/v1/admin/reports/" + id + "/hidden"), "reason", "MISTAKE").andExpect(status().isNoContent());
    }

    private static ResultActions approve(Visitor admin, long id) throws Exception {
        return admin.send(put("/api/v1/admin/reports/" + id + "/alert"));
    }

    private static String alertState(Visitor admin, long id) throws Exception {
        return json(admin.send(get("/api/v1/admin/reports/" + id + "/alert")).andExpect(status().isOk())).get("state").asString();
    }

    private void clear(long id) throws Exception {
        for (int i = 0; i < 3; i++) vote(voter(), id, "CLEARED").andExpect(status().isOk());
    }

    /** As if the pause after a failed try were over. */
    private void waitIsOver() {
        owner().sql("UPDATE delivery SET next_try_at = SYSTIMESTAMP - INTERVAL '1' SECOND WHERE state = 'WAITING'").update();
    }

    private List<String> states(long report) {
        return jdbc.sql("SELECT a.kind || ' ' || d.state FROM delivery d JOIN alert a ON a.id = d.alert_id WHERE a.report_id = ? ORDER BY d.id").param(report).query(String.class).list();
    }

    // ---- who gets it ----

    @Test void three_confirmations_send_one_alert_to_each_device_near_it() throws Exception {
        Spot pin = fresh();
        Listener near = listener(pin, "3");
        String second = device(near.person(), "si"), third = device(near.person(), "ta");
        long id = report("FLOOD", pin);
        confirm(id, 2);
        alerts.run();
        assertEquals(List.of(), titles(near.endpoint()), "Two are not enough");
        confirm(id, 1);
        alerts.run();
        alerts.run();
        confirm(id, 2);
        alerts.run();
        assertEquals(List.of("COMMUNITY: Flood"), titles(near.endpoint()));
        assertEquals(List.of("ප්‍රජා අනතුරු ඇඟවීම: ගංවතුර"), titles(second));
        assertEquals(List.of("சமூக எச்சரிக்கை: வெள்ளம்"), titles(third));
        Got got = PUSH.at(near.endpoint()).get(0);
        assertTrue(shown(got).get("body").asString().startsWith("Near “Home”. "), got.text());
        assertEquals("/warnings/" + id, shown(got).get("url").asString());
        assertEquals("aes128gcm", got.header("Content-Encoding"));
        assertEquals("high", got.header("Urgency"));
        assertTrue(got.header("Authorization").matches("vapid t=[\\w-]+\\.[\\w-]+\\.[\\w-]+, k=" + alerts.key()), got.header("Authorization"));
        long life = Long.parseLong(got.header("TTL"));
        assertTrue(life > 5.9 * 3600 && life <= 6 * 3600, "It is of no use after the warning has ended: " + life);
    }

    /** The place is saved with two decimals, and that is what the website measures from too. */
    @Test void the_distance_is_exact_just_inside_and_just_outside() throws Exception {
        for (var reach : List.of("3", "5", "10")) {
            Spot home = new Spot(Math.round(fresh().latitude() * 100) / 100.0, 81.2);
            Listener person = listener(home, reach);
            int metres = Integer.parseInt(reach) * 1000;
            long outside = report("TREE", north(home, metres + 15));
            confirm(outside, 3);
            alerts.run();
            assertEquals(List.of(), titles(person.endpoint()), reach + " km, 15 m outside");
            long inside = report("FLOOD", north(home, metres - 15));
            confirm(inside, 3);
            alerts.run();
            assertEquals(List.of("COMMUNITY: Flood"), titles(person.endpoint()), reach + " km, 15 m inside");
        }
    }

    @Test void a_place_with_its_whole_area_gets_everything_in_that_area_and_nothing_else() throws Exception {
        Spot home = new Spot(8.35, 80.4);
        String area = areas.at(home.latitude(), home.longitude()).get(0);
        Spot far = null, over = null;
        for (int m = 3500; m < 60_000; m += 500) {
            Spot s = north(home, m);
            List<String> there = areas.at(s.latitude(), s.longitude());
            if (there.equals(List.of(area))) far = s;
            else if (!there.isEmpty() && !there.contains(area) && over == null) over = s;
        }
        assertNotNull(far);
        assertNotNull(over);
        Listener whole = listener(home, "AREA"), near = listener(home, "3");
        for (Spot s : List.of(far, over)) confirm(report("POWER", s), 3);
        alerts.run();
        assertEquals(List.of("COMMUNITY: Power cut"), titles(whole.endpoint()));
        assertTrue(shown(PUSH.at(whole.endpoint()).get(0)).get("body").asString().startsWith("In the area of “Home”. "));
        assertEquals(List.of(), titles(near.endpoint()));
    }

    @Test void a_type_that_is_off_for_a_place_sends_nothing_for_that_place() throws Exception {
        Spot pin = fresh();
        Listener p = listener(pin, "3");
        long home = jdbc.sql("SELECT id FROM place WHERE user_id = ?").param(p.person().id()).query(Long.class).single();
        p.person().browser().send(put("/api/v1/me/places/" + home), "name", "Home", "reach", "3", "off", List.of("POWER")).andExpect(status().isOk());
        for (String type : List.of("POWER", "FLOOD")) confirm(report(type, pin), 3);
        alerts.run();
        assertEquals(List.of("COMMUNITY: Flood"), titles(p.endpoint()));
        // Another place that still wants it is enough, and is the one that is named.
        place(p.person(), "Shop", north(pin, 1100), "3");
        confirm(report("POWER", north(pin, 1200)), 3);
        alerts.run();
        assertEquals(2, titles(p.endpoint()).size());
        assertTrue(shown(PUSH.at(p.endpoint()).get(1)).get("body").asString().startsWith("Near “Shop”. "));
    }

    @Test void two_places_give_one_alert_that_names_the_nearest() throws Exception {
        Spot pin = fresh();
        Listener p = listener(north(pin, 2500), "5");
        place(p.person(), "School", north(pin, -1200), "3");
        place(p.person(), "Area", pin, "AREA");
        place(p.person(), "Shop", north(pin, 1300), "10");
        owner().sql("DELETE FROM place WHERE name = 'Area' AND user_id = ?").param(p.person().id()).update();
        confirm(report("FLOOD", pin), 3);
        alerts.run();
        assertEquals(1, PUSH.at(p.endpoint()).size());
        assertTrue(shown(PUSH.at(p.endpoint()).get(0)).get("body").asString().matches("Near “(School|Shop)”\\. .*"));
    }

    @Test void the_poster_and_those_who_saw_it_are_not_told_but_those_who_said_not_true_are() throws Exception {
        Spot pin = fresh();
        Listener poster = listener(pin, "3"), seen = listener(pin, "3"), tooNew = listener(pin, "3"), changed = listener(pin, "3"), doubter = listener(pin, "3");
        for (Listener l : List.of(seen, changed, doubter)) aged(l.person(), 25);
        long id = posted(post(poster.person().browser(), "FLOOD", pin));
        vote(seen.person(), id, "SEEN").andExpect(status().isOk());
        vote(tooNew.person(), id, "SEEN").andExpect(status().isOk());
        vote(changed.person(), id, "SEEN").andExpect(status().isOk());
        vote(changed.person(), id, "NOT_TRUE").andExpect(status().isOk());
        vote(doubter.person(), id, "NOT_TRUE").andExpect(status().isOk());
        confirm(id, 2);
        alerts.run();
        for (Listener l : List.of(poster, seen, tooNew)) assertEquals(0, PUSH.at(l.endpoint()).size());
        for (Listener l : List.of(changed, doubter)) assertEquals(1, PUSH.at(l.endpoint()).size());
        // Nothing first, nothing afterwards.
        clear(id);
        alerts.run();
        for (Listener l : List.of(poster, seen, tooNew)) assertEquals(0, PUSH.at(l.endpoint()).size());
        for (Listener l : List.of(changed, doubter)) assertEquals(2, PUSH.at(l.endpoint()).size());
    }

    @Test void nobody_is_told_about_a_sample_or_after_turning_alerts_off() throws Exception {
        Spot pin = fresh();
        Listener p = listener(pin, "3"), off = listener(pin, "3");
        off.person().browser().send(delete("/api/v1/me/device")).andExpect(status().isNoContent());
        Person sample = person();
        owner().sql("UPDATE app_user SET sample = 1 WHERE id = ?").param(sample.id()).update();
        long id = posted(post(sample.browser(), "FLOOD", pin));
        confirm(id, 3);
        assertEquals(0, jdbc.sql("SELECT COUNT(*) FROM alert WHERE report_id = ?").param(id).query(Integer.class).single());
        // A real warning that sample people confirm is a real warning.
        long real = report("TREE", pin);
        for (int i = 0; i < 3; i++) {
            Person v = voter();
            owner().sql("UPDATE app_user SET sample = 1 WHERE id = ?").param(v.id()).update();
            vote(v, real, "SEEN").andExpect(status().isOk());
        }
        alerts.run();
        assertEquals(List.of("COMMUNITY: Fallen tree or power line"), titles(p.endpoint()));
        assertEquals(List.of(), titles(off.endpoint()));
    }

    /** FR: within a minute. With a push service that takes a tenth of a second for each. */
    @Test void two_hundred_devices_are_told_well_within_a_minute() throws Exception {
        Spot pin = fresh();
        Listener p = listener(pin, "3");
        owner().sql("""
            INSERT INTO device (user_id, endpoint, browser_key, secret, push_key, token_hash, language)
            SELECT d.user_id, d.endpoint || '-' || n.n, d.browser_key, d.secret, d.push_key, 'many' || n.n, 'en' FROM device d
            CROSS JOIN (SELECT LEVEL AS n FROM dual CONNECT BY LEVEL <= 199) n WHERE d.user_id = ?""").param(p.person().id()).update();
        long id = report("FLOOD", pin);
        confirm(id, 3);
        PUSH.delay(100);
        long start = System.nanoTime();
        alerts.run();
        long seconds = (System.nanoTime() - start) / 1_000_000_000;
        assertEquals(200, jdbc.sql("SELECT COUNT(*) FROM delivery d JOIN alert a ON a.id = d.alert_id WHERE a.report_id = ? AND d.state = 'SENT'").param(id).query(Integer.class).single());
        assertTrue(seconds < 30, seconds + " seconds");
        System.out.println("200 devices took " + seconds + " s");
    }

    // ---- what comes after it ----

    @Test void those_who_were_told_hear_that_it_is_over() throws Exception {
        for (var type : List.of(List.of("POWER", "COMMUNITY: Power is back"), List.of("ACCIDENT", "COMMUNITY: Road is clear"), List.of("FLOOD", "COMMUNITY: Flood, cleared"))) {
            Spot pin = fresh();
            Listener told = listener(pin, "3");
            long id = report(type.get(0), pin);
            confirm(id, 3);
            alerts.run();
            Listener late = listener(pin, "3");
            clear(id);
            alerts.run();
            alerts.run();
            assertEquals(2, titles(told.endpoint()).size());
            assertEquals(type.get(1), titles(told.endpoint()).get(1));
            JsonNode shown = shown(PUSH.at(told.endpoint()).get(1));
            assertEquals("warning-" + id, shown.get("tag").asString(), "It must take the place of the first one");
            assertTrue(shown.get("again").asBoolean());
            assertEquals(List.of(), titles(late.endpoint()));
        }
    }

    @Test void those_who_were_told_get_a_correction_when_it_is_hidden() throws Exception {
        Spot pin = fresh();
        Listener told = listener(pin, "3");
        long id = report("FLOOD", pin), quiet = report("TREE", pin);
        confirm(id, 3);
        alerts.run();
        hide(id);
        hide(quiet);
        alerts.run();
        assertEquals(List.of("COMMUNITY: Flood", "COMMUNITY: Correction, Flood"), titles(told.endpoint()));
        // Nobody is told about the one that never went out.
        assertEquals(0, jdbc.sql("SELECT COUNT(*) FROM alert WHERE report_id = ?").param(quiet).query(Integer.class).single());
    }

    @Test void hidden_or_cleared_before_it_went_out_nobody_hears_of_it() throws Exception {
        Spot pin = fresh();
        Listener p = listener(pin, "3");
        long hidden = report("FLOOD", pin), cleared = report("TREE", pin), planned = report("ROAD", pin);
        for (long id : List.of(hidden, cleared, planned)) confirm(id, 3);
        long alert = jdbc.sql("SELECT id FROM alert WHERE report_id = ?").param(planned).query(Long.class).single();
        assertEquals(1, alerts.plan(alert));
        hide(hidden);
        clear(cleared);
        hide(planned);
        alerts.run();
        assertEquals(List.of(), titles(p.endpoint()));
        assertEquals(List.of("WARNING DROPPED"), states(planned));
    }

    @Test void a_disputed_one_waits_and_goes_out_when_the_dispute_is_over() throws Exception {
        Spot pin = fresh();
        Listener p = listener(pin, "3");
        long id = report("FLOOD", pin);
        confirm(id, 3);
        for (int i = 0; i < 4; i++) vote(voter(), id, "NOT_TRUE").andExpect(status().isOk());
        alerts.run();
        assertEquals(List.of(), titles(p.endpoint()));
        confirm(id, 1);
        alerts.run();
        assertEquals(List.of("COMMUNITY: Flood"), titles(p.endpoint()));
    }

    /** NOT_TRUE changed to CLEARED: the dispute ends, there are three confirmations, and three say that it is over. All with one vote. */
    @Test void one_vote_that_confirms_and_clears_sends_nothing() throws Exception {
        Spot pin = fresh();
        Listener p = listener(pin, "3");
        long id = report("FLOOD", pin);
        Person last = voter();
        vote(last, id, "NOT_TRUE").andExpect(status().isOk());
        for (int i = 0; i < 3; i++) vote(voter(), id, "NOT_TRUE").andExpect(status().isOk());
        confirm(id, 3);
        for (int i = 0; i < 2; i++) vote(voter(), id, "CLEARED").andExpect(status().isOk());
        vote(last, id, "CLEARED").andExpect(status().isOk());
        assertEquals("CLEARED", seen(id).get("state").asString());
        assertEquals(1, jdbc.sql("SELECT COUNT(confirmed_at) FROM report WHERE id = ?").param(id).query(Integer.class).single());
        assertEquals(0, jdbc.sql("SELECT COUNT(*) FROM alert WHERE report_id = ?").param(id).query(Integer.class).single());
        alerts.run();
        assertEquals(List.of(), titles(p.endpoint()));
    }

    // ---- when the push service does not take it ----

    @Test void a_failed_one_is_tried_again_and_arrives_once() throws Exception {
        Spot pin = fresh();
        Listener p = listener(pin, "3");
        PUSH.answer(p.endpoint(), 503, 429);
        long id = report("FLOOD", pin);
        confirm(id, 3);
        alerts.run();
        alerts.run();
        assertEquals(1, PUSH.at(p.endpoint()).size(), "It must wait before the next try");
        waitIsOver();
        alerts.run();
        assertEquals(2, PUSH.at(p.endpoint()).size());
        double wait = jdbc.sql("SELECT (CAST(SYS_EXTRACT_UTC(d.next_try_at) AS DATE) - CAST(SYS_EXTRACT_UTC(SYSTIMESTAMP) AS DATE)) * 86400 FROM delivery d JOIN alert a ON a.id = d.alert_id WHERE a.report_id = ?")
            .param(id).query(Double.class).single();
        assertTrue(wait > 100 && wait <= 121, "It asked for 120 seconds: " + wait);
        waitIsOver();
        alerts.run();
        waitIsOver();
        alerts.run();
        assertEquals(3, PUSH.at(p.endpoint()).size());
        assertEquals(List.of("WARNING SENT"), states(id));
    }

    @Test void nothing_is_tried_after_the_warning_has_ended() throws Exception {
        Spot pin = fresh();
        Listener p = listener(pin, "3");
        PUSH.answer(p.endpoint(), 503);
        long id = report("FLOOD", pin);
        confirm(id, 3);
        alerts.run();
        ended(id, 1);
        waitIsOver();
        alerts.run();
        assertEquals(1, PUSH.at(p.endpoint()).size());
        assertEquals(List.of("WARNING FAILED"), states(id));
    }

    @Test void a_browser_that_no_longer_exists_is_removed() throws Exception {
        for (int gone : List.of(404, 410)) {
            Spot pin = fresh();
            Listener p = listener(pin, "3");
            PUSH.answer(p.endpoint(), gone);
            confirm(report("FLOOD", pin), 3);
            alerts.run();
            assertEquals(0, jdbc.sql("SELECT COUNT(*) FROM device WHERE user_id = ?").param(p.person().id()).query(Integer.class).single());
        }
    }

    @Test void a_refused_one_is_not_tried_again_and_a_redirect_is_not_followed() throws Exception {
        for (int no : List.of(400, 403, 413, 307)) {
            Spot pin = fresh();
            Listener p = listener(pin, "3");
            PUSH.answer(p.endpoint(), no);
            long id = report("FLOOD", pin);
            confirm(id, 3);
            alerts.run();
            waitIsOver();
            alerts.run();
            assertEquals(1, PUSH.at(p.endpoint()).size());
            assertEquals(List.of("WARNING FAILED"), states(id));
            // It was refused, so there is nothing to correct.
            hide(id);
            alerts.run();
            assertEquals(1, PUSH.at(p.endpoint()).size());
        }
        assertEquals(List.of(), PUSH.at(PUSH.address() + "/redirected"));
    }

    @Test void whoever_may_have_got_it_also_gets_the_correction() throws Exception {
        Spot pin = fresh();
        Listener p = listener(pin, "3");
        PUSH.answer(p.endpoint(), FakePush.NO_ANSWER, 503);
        long id = report("FLOOD", pin);
        confirm(id, 3);
        alerts.run();
        waitIsOver();
        alerts.run();
        assertEquals(2, PUSH.at(p.endpoint()).size());
        hide(id);
        alerts.run();
        assertEquals(List.of("COMMUNITY: Flood", "COMMUNITY: Flood", "COMMUNITY: Correction, Flood"), titles(p.endpoint()));
        assertEquals(List.of("WARNING DROPPED", "HIDDEN SENT"), states(id));
    }

    @Test void a_warning_hidden_while_it_is_being_sent_is_corrected_for_everyone() throws Exception {
        Spot pin = fresh();
        Listener p = listener(pin, "3");
        long id = report("FLOOD", pin);
        confirm(id, 3);
        PUSH.delay(2500);
        Thread sending = new Thread(() -> {
            try {
                alerts.run();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        sending.start();
        for (int i = 0; i < 100 && PUSH.at(p.endpoint()).isEmpty(); i++) Thread.sleep(20);
        // Meanwhile the site works, also with more people than there are senders.
        long start = System.nanoTime();
        hide(id);
        mvc.perform(get(ALL)).andExpect(status().isOk());
        assertTrue(System.nanoTime() - start < 2_000_000_000L, "It waited for the push service");
        sending.join();
        PUSH.delay(0);
        alerts.run();
        assertEquals(List.of("COMMUNITY: Flood", "COMMUNITY: Correction, Flood"), titles(p.endpoint()));
    }

    @Test void two_copies_of_the_api_send_it_once() throws Exception {
        Spot pin = fresh();
        List<Listener> all = List.of(listener(pin, "3"), listener(pin, "3"), listener(pin, "3"), listener(pin, "3"), listener(pin, "3"), listener(pin, "3"));
        for (String type : List.of("FLOOD", "TREE", "ROAD")) confirm(report(type, pin), 3);
        PUSH.delay(30);
        Visitor.together(6, () -> {
            alerts.run();
            return null;
        });
        for (Listener l : all) assertEquals(3, titles(l.endpoint()).stream().distinct().count());
        for (Listener l : all) assertEquals(3, PUSH.at(l.endpoint()).size());
    }

    /** As if the API had stopped between sending and saving. */
    @Test void a_message_whose_sender_disappeared_is_sent_again_after_a_minute() throws Exception {
        Spot pin = fresh();
        Listener p = listener(pin, "3");
        long id = report("FLOOD", pin);
        confirm(id, 3);
        alerts.plan(jdbc.sql("SELECT id FROM alert WHERE report_id = ?").param(id).query(Long.class).single());
        alerts.ask();
        alerts.run();
        assertEquals(0, PUSH.at(p.endpoint()).size());
        assertEquals(1, owner().sql("UPDATE delivery SET busy_until = SYSTIMESTAMP WHERE state = 'WAITING' AND busy_until IS NOT NULL AND alert_id IN (SELECT id FROM alert WHERE report_id = ?)").param(id).update());
        alerts.run();
        assertEquals(1, PUSH.at(p.endpoint()).size());
    }

    @Test void neither_the_address_nor_the_text_is_in_the_log(CapturedOutput output) throws Exception {
        Spot pin = fresh();
        Listener p = listener(pin, "3");
        PUSH.answer(p.endpoint(), 400);
        confirm(report("FLOOD", pin), 3);
        alerts.run();
        assertTrue(output.getAll().contains("was not taken by the push service: 400"));
        assertFalse(output.getAll().contains(p.endpoint().substring(PUSH.address().length())));
        assertFalse(output.getAll().contains("COMMUNITY"));
    }

    @Test void the_timer_only_starts_the_work() throws Exception {
        Spot pin = fresh();
        Listener p = listener(pin, "3");
        confirm(report("FLOOD", pin), 3);
        PUSH.delay(1500);
        long start = System.nanoTime();
        for (int i = 0; i < 3; i++) alerts.look();
        assertTrue(System.nanoTime() - start < 500_000_000L, "The timer's thread waited");
        for (int i = 0; i < 100 && PUSH.at(p.endpoint()).isEmpty(); i++) Thread.sleep(50);
        assertEquals(1, PUSH.at(p.endpoint()).size());
        Thread.sleep(2000);   // so that it is done before the next test
    }

    // ---- what the admin does ----

    @Test void the_admin_can_send_it_before_it_is_confirmed_and_only_once() throws Exception {
        Spot pin = fresh();
        Listener p = listener(pin, "3"), poster = listener(pin, "3");
        long id = posted(post(poster.person().browser(), "FLOOD", pin));
        Visitor admin = admin();
        assertEquals("POSSIBLE", alertState(admin, id));
        approve(admin, id).andExpect(status().isNoContent());
        approve(admin, id).andExpect(status().isNoContent());
        assertEquals("SENT", alertState(admin, id));
        alerts.run();
        assertEquals("NEW", seen(id).get("state").asString(), "The map must not say that people confirmed it");
        assertTrue(shown(PUSH.at(p.endpoint()).get(0)).get("body").asString().startsWith("Near “Home”. Checked by the site admin. "));
        assertEquals(1, jdbc.sql("SELECT COUNT(*) FROM admin_log WHERE action = 'PUSH_APPROVED' AND about = ?").param(id).query(Integer.class).single());
        // The poster can neither delete it nor end it alone any more: others count on it.
        poster.person().browser().send(delete(MINE + "/" + id)).andExpect(status().isConflict());
        vote(poster.person(), id, "CLEARED").andExpect(status().isOk());
        assertEquals("NEW", seen(id).get("state").asString());
        // Confirmed later: nobody hears of it twice.
        confirm(id, 3);
        alerts.run();
        assertEquals(1, PUSH.at(p.endpoint()).size());
        assertEquals("CONFIRMED", seen(id).get("state").asString());
        clear(id);
        alerts.run();
        assertEquals(List.of("COMMUNITY: Flood", "COMMUNITY: Flood, cleared"), titles(p.endpoint()));
        assertEquals(0, PUSH.at(poster.endpoint()).size());
    }

    @Test void an_approved_warning_outlives_the_account_of_its_poster() throws Exception {
        Spot pin = fresh();
        Listener p = listener(pin, "3");
        Person poster = person();
        long sent = posted(post(poster.browser(), "FLOOD", pin));
        pauseIsOver(poster);
        long quiet = posted(post(poster.browser(), "TREE", pin));
        approve(admin(), sent).andExpect(status().isNoContent());
        alerts.run();
        transaction.executeWithoutResult(t -> repository.forget(poster.id()));
        assertEquals(0, rows(quiet));
        assertTrue(rows(sent) > 0);
        hide(sent);
        alerts.run();
        assertEquals("COMMUNITY: Correction, Flood", titles(p.endpoint()).get(1));
    }

    @Test void what_cannot_be_approved_is_refused_and_not_logged() throws Exception {
        Spot pin = fresh();
        Visitor admin = admin();
        long confirmed = report("FLOOD", pin), disputed = report("TREE", pin), cleared = report("ROAD", pin), sample = report("POWER", pin), hidden = report("BUILDING", pin), over = report("ACCIDENT", pin);
        confirm(confirmed, 3);
        for (int i = 0; i < 3; i++) vote(voter(), disputed, "NOT_TRUE").andExpect(status().isOk());
        clear(cleared);
        owner().sql("UPDATE report SET sample = 1 WHERE id = ?").param(sample).update();
        hide(hidden);
        ended(over, 1);
        for (long id : List.of(confirmed, disputed, cleared, sample)) approve(admin, id).andExpect(status().isConflict()).andExpect(jsonPath("$.reason").value("NO_ALERT"));
        for (long id : List.of(hidden, over, 999_999_999L)) approve(admin, id).andExpect(status().isNotFound()).andExpect(jsonPath("$.reason").value("NO_REPORT"));
        assertEquals("SENT", alertState(admin, confirmed));
        for (long id : List.of(disputed, cleared, sample, hidden, over, 999_999_999L)) assertEquals("NOT_POSSIBLE", alertState(admin, id));
        assertEquals(0, jdbc.sql("SELECT COUNT(*) FROM admin_log WHERE action = 'PUSH_APPROVED' AND about IN (:ids)").param("ids", List.of(confirmed, disputed, cleared, sample, hidden, over))
            .query(Integer.class).single());
        Person someone = person();
        someone.browser().send(put("/api/v1/admin/reports/" + confirmed + "/alert")).andExpect(status().isForbidden());
        someone.browser().send(get("/api/v1/admin/reports/" + confirmed + "/alert")).andExpect(status().isForbidden());
        someone.browser().send(get("/api/v1/admin/failed-sends")).andExpect(status().isForbidden());
    }

    @Test void the_admin_approving_and_the_third_confirmation_at_once_send_one() throws Exception {
        for (int i = 0; i < 4; i++) {
            Spot pin = fresh();
            Listener p = listener(pin, "3");
            long id = report("FLOOD", pin);
            confirm(id, 2);
            Person third = voter();
            Visitor admin = admin();
            AtomicInteger turn = new AtomicInteger();
            Visitor.together(2, () -> {
                if (turn.getAndIncrement() == 0) approve(admin, id);
                else vote(third, id, "SEEN").andExpect(status().isOk());
                return null;
            });
            alerts.run();
            assertEquals(1, PUSH.at(p.endpoint()).size());
        }
    }

    @Test void the_admin_sees_what_failed_and_not_whose_it_was() throws Exception {
        Spot pin = fresh();
        Listener p = listener(pin, "3"), silent = listener(pin, "3");
        long id = report("FLOOD", pin);
        PUSH.answer(p.endpoint(), 403);
        PUSH.answer(silent.endpoint(), FakePush.NO_ANSWER);
        confirm(id, 3);
        alerts.run();
        owner().sql("UPDATE delivery SET tries = 19 WHERE state = 'WAITING'").update();
        PUSH.answer(silent.endpoint(), FakePush.NO_ANSWER);
        waitIsOver();
        alerts.run();
        Visitor admin = admin();
        JsonNode page = json(admin.send(get("/api/v1/admin/failed-sends")).andExpect(status().isOk()));
        JsonNode last = page.get("sends").get(0), before = page.get("sends").get(1);
        assertEquals(java.util.Set.of(id), java.util.Set.of(last.get("report").asLong()));
        assertEquals(id, before.get("report").asLong());
        JsonNode refused = last.get("answer").isNull() ? before : last, quiet = last.get("answer").isNull() ? last : before;
        assertEquals(403, refused.get("answer").asInt());
        assertEquals(1, refused.get("tries").asInt());
        assertEquals(20, quiet.get("tries").asInt());
        assertEquals("WARNING", refused.get("kind").asString());
        assertEquals("FLOOD", refused.get("type").asString());
        for (String never : List.of(p.endpoint().substring(PUSH.address().length()), "Home", "@example.com")) assertFalse(page.toString().contains(never));
        JsonNode next = json(admin.send(get("/api/v1/admin/failed-sends").param("before", before.get("id").asString())).andExpect(status().isOk()));
        assertFalse(next.toString().contains("\"report\":" + id + ","));
    }
}
