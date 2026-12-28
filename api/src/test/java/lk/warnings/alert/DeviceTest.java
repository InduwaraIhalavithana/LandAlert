package lk.warnings.alert;

import jakarta.servlet.http.Cookie;
import lk.warnings.OracleTest;
import lk.warnings.Visitor;
import lk.warnings.limit.Limits;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static lk.warnings.Visitor.BROWSER_KEY;
import static lk.warnings.Visitor.PASSWORD;
import static lk.warnings.Visitor.newEmail;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Turning alerts on and off in a browser, and what signing out, a new password and another person do to that. */
@ExtendWith(OutputCaptureExtension.class)
class DeviceTest extends OracleTest {
    private static final String DEVICE = "/api/v1/me/device", SECRET = "BTBZMqHH6r4Tts7J_aSIgg";
    private static final AtomicInteger NEXT = new AtomicInteger();

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired Limits limits;
    @Autowired PushKey key;

    private static String address() {
        return "https://fcm.googleapis.com/fcm/send/" + NEXT.incrementAndGet() + "-" + System.nanoTime();
    }

    private static ResultActions turnOn(Visitor v, String endpoint) throws Exception {
        return v.send(put(DEVICE), "endpoint", endpoint, "p256dh", BROWSER_KEY, "auth", SECRET, "language", "si");
    }

    private static void isOn(Visitor v, String endpoint) throws Exception {
        v.send(get(DEVICE)).andExpect(status().isOk()).andExpect(jsonPath("$.endpoint").value(endpoint));
    }

    private static void isOff(Visitor v) throws Exception {
        v.send(get(DEVICE)).andExpect(status().isOk()).andExpect(jsonPath("$.endpoint").doesNotExist()).andExpect(jsonPath("$.language").doesNotExist());
    }

    private int rows(String endpoint) {
        return jdbc.sql("SELECT COUNT(*) FROM device WHERE endpoint = ?").param(endpoint).query(Integer.class).single();
    }

    private long idOf(String email) {
        return jdbc.sql("SELECT id FROM app_user WHERE email = ?").param(email).query(Long.class).single();
    }

    private static Visitor signIn(Visitor v, String email) throws Exception {
        v.send(post("/api/v1/session"), "email", email, "password", PASSWORD).andExpect(status().isOk());
        return v;
    }

    @Test void alerts_are_turned_on_and_off_in_one_browser() throws Exception {
        String email = newEmail(), first = address(), second = address();
        Visitor phone = Visitor.signedUp(mvc, MAIL, email), pc = signIn(new Visitor(mvc), email);
        isOff(phone);
        phone.send(get(DEVICE)).andExpect(jsonPath("$.key").value(key.open()));
        turnOn(phone, first).andExpect(status().isNoContent());
        turnOn(pc, second).andExpect(status().isNoContent());
        isOn(phone, first);
        phone.send(get(DEVICE)).andExpect(jsonPath("$.language").value("si"));
        pc.send(delete(DEVICE)).andExpect(status().isNoContent());
        isOff(pc);
        assertEquals(0, rows(second));
        isOn(phone, first);
    }

    @Test void the_cookie_is_hidden_from_scripts_and_only_its_hash_is_stored() throws Exception {
        Visitor v = Visitor.signedUp(mvc, MAIL, newEmail());
        String endpoint = address();
        String header = turnOn(v, endpoint).andReturn().getResponse().getHeaders("Set-Cookie").stream().filter(h -> h.startsWith("DEVICE=")).findFirst().orElseThrow();
        for (String part : List.of("HttpOnly", "SameSite=Lax", "Path=/api/v1", "Max-Age=34560000")) assertTrue(header.contains(part), header);
        String token = v.cookies.get("DEVICE").getValue();
        String stored = jdbc.sql("SELECT token_hash FROM device WHERE endpoint = ?").param(endpoint).query(String.class).single();
        assertNotEquals(token, stored);
        assertEquals(DeviceCookie.hash(token), stored);
        // It opens nothing without the session.
        Visitor thief = new Visitor(mvc);
        thief.cookies.put("DEVICE", new Cookie("DEVICE", token));
        thief.send(get(DEVICE)).andExpect(status().isUnauthorized());
        Visitor other = Visitor.signedUp(mvc, MAIL, newEmail());
        other.cookies.put("DEVICE", new Cookie("DEVICE", token));
        isOff(other);
        other.send(delete(DEVICE)).andExpect(status().isNoContent());
        assertEquals(1, rows(endpoint), "Someone else turned it off");
    }

    @Test void signing_out_stops_this_browser_only() throws Exception {
        String email = newEmail(), here = address(), there = address();
        Visitor phone = Visitor.signedUp(mvc, MAIL, email), pc = signIn(new Visitor(mvc), email);
        turnOn(phone, here).andExpect(status().isNoContent());
        turnOn(pc, there).andExpect(status().isNoContent());
        phone.send(delete("/api/v1/session")).andExpect(status().isNoContent());
        assertEquals(0, rows(here));
        assertFalse(phone.cookies.containsKey("DEVICE"));
        assertEquals(1, rows(there));
    }

    @Test void a_session_that_runs_out_stops_nothing_and_signing_out_later_still_does() throws Exception {
        String email = newEmail(), endpoint = address();
        Visitor v = Visitor.signedUp(mvc, MAIL, email);
        turnOn(v, endpoint).andExpect(status().isNoContent());
        owner().sql("DELETE FROM spring_session WHERE principal_name = ?").param(String.valueOf(idOf(email))).update();
        v.send(get(DEVICE)).andExpect(status().isUnauthorized());
        assertEquals(1, rows(endpoint));
        signIn(v, email);
        isOn(v, endpoint);
        v.send(delete("/api/v1/session")).andExpect(status().isNoContent());
        assertEquals(0, rows(endpoint));
    }

    @Test void another_person_in_the_same_browser_never_gets_the_alerts_of_the_one_before() throws Exception {
        String first = newEmail(), second = newEmail(), third = newEmail(), endpoint = address();
        Visitor browser = Visitor.signedUp(mvc, MAIL, first);
        Visitor.signedUp(mvc, MAIL, second);
        Visitor.signedUp(mvc, MAIL, third);
        turnOn(browser, endpoint).andExpect(status().isNoContent());
        browser.cookies.remove("SESSION");   // it ran out
        signIn(browser, second);
        assertEquals(0, rows(endpoint));
        turnOn(browser, endpoint).andExpect(status().isNoContent());
        // Without the cookie the address still moves, because it belongs to the browser.
        Visitor cleared = signIn(new Visitor(mvc), third);
        turnOn(cleared, endpoint).andExpect(status().isNoContent());
        assertEquals(List.of(idOf(third)), jdbc.sql("SELECT user_id FROM device WHERE endpoint = ?").param(endpoint).query(Long.class).list());
        isOff(browser);
    }

    @Test void a_new_password_stops_every_device() throws Exception {
        String email = newEmail(), one = address(), two = address(), other = address();
        Visitor v = Visitor.signedUp(mvc, MAIL, email);
        turnOn(v, one).andExpect(status().isNoContent());
        turnOn(signIn(new Visitor(mvc), email), two).andExpect(status().isNoContent());
        turnOn(Visitor.signedUp(mvc, MAIL, newEmail()), other).andExpect(status().isNoContent());
        Visitor guest = new Visitor(mvc);
        guest.send(post("/api/v1/password/code"), "email", email, "language", "en").andExpect(status().isAccepted());
        guest.send(put("/api/v1/password"), "email", email, "code", Visitor.codeIn(Visitor.mail(MAIL, email, 1)), "password", "green " + PASSWORD)
            .andExpect(status().isNoContent());
        assertEquals(0, rows(one) + rows(two));
        assertEquals(1, rows(other));
    }

    @Test void the_same_browser_stays_one_device_with_a_new_address_a_new_language_or_without_its_cookie() throws Exception {
        String email = newEmail(), first = address(), second = address();
        Visitor v = Visitor.signedUp(mvc, MAIL, email);
        turnOn(v, first).andExpect(status().isNoContent());
        long id = jdbc.sql("SELECT id FROM device WHERE endpoint = ?").param(first).query(Long.class).single();
        turnOn(v, second).andExpect(status().isNoContent());
        assertEquals(0, rows(first));
        v.cookies.remove("DEVICE");
        v.send(put(DEVICE), "endpoint", second, "p256dh", BROWSER_KEY, "auth", SECRET, "language", "ta").andExpect(status().isNoContent());
        v.send(get(DEVICE)).andExpect(jsonPath("$.language").value("ta"));
        assertEquals(List.of(id), jdbc.sql("SELECT id FROM device WHERE user_id = ?").param(idOf(email)).query(Long.class).list());
        // In two rows at once: this cookie with one address, and another address of the same person.
        Visitor pc = signIn(new Visitor(mvc), email);
        turnOn(pc, first).andExpect(status().isNoContent());
        turnOn(pc, second).andExpect(status().isNoContent());
        assertEquals(List.of(id), jdbc.sql("SELECT id FROM device WHERE user_id = ?").param(idOf(email)).query(Long.class).list());
    }

    @Test void only_known_push_services_are_accepted() throws Exception {
        Visitor v = Visitor.signedUp(mvc, MAIL, newEmail());
        for (String bad : List.of("http://fcm.googleapis.com/x", "https://localhost/x", "https://127.0.0.1/x", "https://169.254.169.254/latest", "https://oracle:1521/x",
            "https://fcm.googleapis.com.evil.example/x", "https://evilfcm.googleapis.com/x", "https://fcm.googleapis.com:8443/x", "https://fcm.googleapis.com@evil.example/x",
            "https://evil.example/fcm.googleapis.com", "https://evil.example#.push.apple.com", "https://notify.windows.com.evil.example/", "file:///etc/passwd", "x", "https://fcm.googleapis.com/a b",
            "https://evil.example\\.push.apple.com/x"))
            turnOn(v, bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.reason").value("BAD_DEVICE"));
        for (String good : List.of("https://updates.push.services.mozilla.com/wpush/v2/", "https://web.push.apple.com/", "https://wns2-sg2p.notify.windows.com/w/?token="))
            turnOn(v, good + System.nanoTime()).andExpect(status().isNoContent());
    }

    @Test void a_broken_key_is_refused() throws Exception {
        Visitor v = Visitor.signedUp(mvc, MAIL, newEmail());
        v.send(put(DEVICE), "endpoint", address(), "p256dh", "A".repeat(87), "auth", SECRET, "language", "en").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.reason").value("BAD_DEVICE"));
        v.send(put(DEVICE), "endpoint", address(), "p256dh", "short", "auth", SECRET, "language", "en").andExpect(status().isBadRequest());
        v.send(put(DEVICE), "endpoint", address(), "p256dh", BROWSER_KEY, "auth", "'; --", "language", "en").andExpect(status().isBadRequest());
        v.send(put(DEVICE), "endpoint", address(), "p256dh", BROWSER_KEY, "auth", SECRET, "language", "fr").andExpect(status().isBadRequest());
        v.send(put(DEVICE), "endpoint", "https://fcm.googleapis.com/" + "x".repeat(1000), "p256dh", BROWSER_KEY, "auth", SECRET, "language", "en").andExpect(status().isBadRequest());
        v.send(put(DEVICE), "endpoint", address()).andExpect(status().isBadRequest());
        isOff(v);
    }

    @Test void a_person_keeps_ten_devices_and_the_changes_are_limited() throws Exception {
        String email = newEmail(), last = address();
        Visitor v = Visitor.signedUp(mvc, MAIL, email);
        for (int i = 0; i < DeviceService.CHANGES_AN_HOUR; i++) {
            v.cookies.remove("DEVICE");
            turnOn(v, i == DeviceService.CHANGES_AN_HOUR - 1 ? last : address()).andExpect(status().isNoContent());
        }
        assertEquals(DeviceService.MAX_DEVICES, jdbc.sql("SELECT COUNT(*) FROM device WHERE user_id = ?").param(idOf(email)).query(Integer.class).single());
        isOn(v, last);
        turnOn(v, address()).andExpect(status().isTooManyRequests());
        limits.clear("device", String.valueOf(idOf(email)));
        turnOn(v, last).andExpect(status().isNoContent());
    }

    @Test void a_device_from_an_older_push_key_counts_as_off() throws Exception {
        Visitor v = Visitor.signedUp(mvc, MAIL, newEmail());
        String endpoint = address();
        turnOn(v, endpoint).andExpect(status().isNoContent());
        owner().sql("UPDATE device SET push_key = ? WHERE endpoint = ?").params(BROWSER_KEY, endpoint).update();
        isOff(v);
        turnOn(v, endpoint).andExpect(status().isNoContent());
        isOn(v, endpoint);
    }

    @Test void the_address_is_never_in_the_log(CapturedOutput output) throws Exception {
        Visitor v = Visitor.signedUp(mvc, MAIL, newEmail());
        String endpoint = address();
        turnOn(v, endpoint).andExpect(status().isNoContent());
        turnOn(v, endpoint.replace("fcm.", "secret.")).andExpect(status().isBadRequest());
        assertFalse(output.getAll().contains(endpoint.substring(endpoint.lastIndexOf('/'))));
        assertFalse(output.getAll().contains(v.cookies.get("DEVICE").getValue()));
    }

    @Test void the_database_refuses_a_device_twice_or_moved_to_another_person() throws Exception {
        Visitor v = Visitor.signedUp(mvc, MAIL, newEmail());
        String endpoint = address();
        turnOn(v, endpoint).andExpect(status().isNoContent());
        assertThrows(DataAccessException.class, () -> jdbc.sql("""
            INSERT INTO device (user_id, endpoint, browser_key, secret, push_key, token_hash, language)
            SELECT user_id, endpoint, browser_key, secret, push_key, 'other', language FROM device WHERE endpoint = ?""").param(endpoint).update());
        assertThrows(DataAccessException.class, () -> jdbc.sql("UPDATE device SET user_id = user_id WHERE endpoint = ?").param(endpoint).update());
    }
}
