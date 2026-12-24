package lk.warnings.account;

import jakarta.servlet.http.Cookie;
import lk.warnings.OracleTest;
import lk.warnings.Visitor;
import lk.warnings.web.Refused;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static lk.warnings.Visitor.PASSWORD;
import static lk.warnings.Visitor.newEmail;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(OutputCaptureExtension.class)
class AccountTest extends OracleTest {
    private static final String OTHER = "green ladder moon " + System.nanoTime();

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired JavaMailSenderImpl mailServer;
    @Autowired AccountService accounts;
    @Autowired Codes codes;

    // ---- small steps ----

    private String code(Visitor v, String path, String email) throws Exception {
        int seen = Visitor.mails(MAIL, email);
        v.send(post(path), "email", email, "language", "en").andExpect(status().isAccepted());
        return Visitor.codeIn(Visitor.mail(MAIL, email, seen));
    }

    private Visitor signedUp(String email) throws Exception {
        Visitor v = new Visitor(mvc);
        signUp(v, email, code(v, "/api/v1/account/code", email)).andExpect(status().isCreated()).andExpect(jsonPath("$.email").value(email));
        return v;
    }

    private static ResultActions signUp(Visitor v, String email, String code) throws Exception {
        return v.send(post("/api/v1/account"), "email", email, "code", code, "password", PASSWORD);
    }

    private static ResultActions reset(Visitor v, String email, String code, String password) throws Exception {
        return v.send(put("/api/v1/password"), "email", email, "code", code, "password", password);
    }

    private static ResultActions signIn(Visitor v, String email, String password) throws Exception {
        return v.send(post("/api/v1/session"), "email", email, "password", password);
    }

    private static void isSignedIn(Visitor v, String email) throws Exception {
        ResultActions r = v.send(get("/api/v1/session")).andExpect(status().isOk());
        if (email == null) r.andExpect(jsonPath("$.email").doesNotExist());
        else r.andExpect(jsonPath("$.email").value(email));
    }

    private static String wrong(String code) {
        return code.equals("000000") ? "000001" : "000000";
    }

    private int count(String table, String column, Object value) {
        return jdbc.sql("SELECT COUNT(*) FROM " + table + " WHERE " + column + " = ?").param(value).query(Integer.class).single();
    }

    private static <T> List<T> together(int times, Callable<T> work) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(times);
        try {
            var all = new ArrayList<T>();
            for (var f : pool.invokeAll(Collections.nCopies(times, work))) all.add(f.get());
            return all;
        } finally {
            pool.shutdown();
        }
    }

    // ---- the journey ----

    @Test void from_sign_up_to_deletion_and_nothing_personal_is_left(CapturedOutput log) throws Exception {
        String email = newEmail();
        Visitor phone = signedUp(email);
        isSignedIn(phone, email);
        long id = jdbc.sql("SELECT id FROM app_user WHERE email = ?").param(email).query(Long.class).single();
        assertEquals(1, count("spring_session", "principal_name", String.valueOf(id)));

        phone.send(delete("/api/v1/session")).andExpect(status().isNoContent());
        isSignedIn(phone, null);
        assertEquals(0, count("spring_session", "principal_name", String.valueOf(id)));

        signIn(phone, email, PASSWORD + "x").andExpect(status().isUnauthorized()).andExpect(jsonPath("$.reason").value("WRONG_PASSWORD"));
        signIn(phone, email.toUpperCase(Locale.ROOT), PASSWORD).andExpect(status().isOk());
        Visitor laptop = new Visitor(mvc);
        signIn(laptop, email, PASSWORD).andExpect(status().isOk());
        code(laptop, "/api/v1/password/code", email);

        phone.send(post("/api/v1/me/delete"), "password", "not the password").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.reason").value("WRONG_PASSWORD"));
        isSignedIn(laptop, email);
        phone.send(post("/api/v1/me/delete"), "password", PASSWORD).andExpect(status().isNoContent());
        assertEquals(0, count("spring_session", "principal_name", String.valueOf(id)));
        isSignedIn(phone, null);
        isSignedIn(laptop, null);
        signIn(phone, email, PASSWORD).andExpect(status().isUnauthorized());
        assertEquals(0, count("app_user", "email", email));
        assertEquals(0, count("email_code", "email", email));

        assertFalse(log.getAll().contains(email), "An email address is in the log");
        assertFalse(log.getAll().contains(PASSWORD), "A password is in the log");
        assertTrue(log.getAll().contains("Account " + id + " was deleted"));
    }

    @Test void a_reset_ends_every_old_session_and_the_old_password() throws Exception {
        String email = newEmail();
        Visitor thief = signedUp(email), owner = new Visitor(mvc);
        String code = code(owner, "/api/v1/password/code", email);
        reset(owner, email, code, OTHER).andExpect(status().isNoContent());
        isSignedIn(thief, null);
        thief.send(post("/api/v1/me/delete"), "password", OTHER).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.reason").value("SIGNED_OUT"));
        signIn(owner, email, PASSWORD).andExpect(status().isUnauthorized());
        signIn(owner, email, OTHER).andExpect(status().isOk());
        reset(owner, email, code, PASSWORD).andExpect(status().isBadRequest()).andExpect(jsonPath("$.reason").value("WRONG_CODE"));
    }

    /** A sign-in that finishes just after the reset: its session row is not deleted, but it carries the old password version. */
    @Test void a_session_from_before_a_reset_is_refused_even_if_its_row_survived() throws Exception {
        String email = newEmail();
        Visitor v = signedUp(email);
        jdbc.sql("UPDATE app_user SET password_version = password_version + 1 WHERE email = ?").param(email).update();
        isSignedIn(v, null);
    }

    // ---- codes ----

    @Test void a_code_works_once_for_its_own_purpose_and_address_until_it_is_replaced_or_too_old() throws Exception {
        String email = newEmail();
        Visitor v = new Visitor(mvc);
        String old = code(v, "/api/v1/account/code", email), code = code(v, "/api/v1/account/code", email);
        if (!old.equals(code)) signUp(v, email, old).andExpect(status().isBadRequest()).andExpect(jsonPath("$.reason").value("WRONG_CODE"));
        signUp(v, newEmail(), code).andExpect(status().isBadRequest());
        reset(v, email, code, PASSWORD).andExpect(status().isBadRequest());
        jdbc.sql("UPDATE email_code SET expires_at = SYSTIMESTAMP - INTERVAL '1' SECOND WHERE email = ?").param(email).update();
        signUp(v, email, code).andExpect(status().isBadRequest());
        jdbc.sql("UPDATE email_code SET expires_at = SYSTIMESTAMP + INTERVAL '1' MINUTE WHERE email = ?").param(email).update();
        signUp(v, email, code).andExpect(status().isCreated());
        signUp(v, email, code).andExpect(status().isBadRequest());
        assertEquals(1, count("app_user", "email", email));
    }

    @Test void five_wrong_guesses_use_up_a_code_also_when_they_come_together() throws Exception {
        String email = newEmail();
        Visitor v = new Visitor(mvc);
        String code = code(v, "/api/v1/account/code", email);
        List<Integer> answers = together(12, () -> signUp(new Visitor(mvc), email, wrong(code)).andReturn().getResponse().getStatus());
        assertEquals(Collections.nCopies(12, 400), answers);
        assertEquals(5, jdbc.sql("SELECT tries FROM email_code WHERE email = ?").param(email).query(Integer.class).single(), "Guesses six to twelve were compared too");
        signUp(v, email, code).andExpect(status().isBadRequest()).andExpect(jsonPath("$.reason").value("WRONG_CODE"));
    }

    @Test void a_double_click_on_sign_up_makes_one_account() throws Exception {
        String email = newEmail(), code = code(new Visitor(mvc), "/api/v1/account/code", email);
        List<Integer> answers = together(2, () -> signUp(new Visitor(mvc), email, code).andReturn().getResponse().getStatus());
        assertEquals(List.of(201, 400), answers.stream().sorted().toList());
    }

    @Test void codes_and_passwords_are_stored_hashed_and_old_codes_are_removed() throws Exception {
        String email = newEmail(), code = code(new Visitor(mvc), "/api/v1/account/code", email);
        String stored = jdbc.sql("SELECT code_hash FROM email_code WHERE email = ?").param(email).query(String.class).single();
        assertTrue(stored.startsWith("{bcrypt}") && !stored.contains(code), stored);
        jdbc.sql("UPDATE email_code SET expires_at = SYSTIMESTAMP - INTERVAL '1' SECOND WHERE email = ?").param(email).update();
        codes.removeOld();
        assertEquals(0, count("email_code", "email", email));
        String known = newEmail();
        signedUp(known);
        assertTrue(jdbc.sql("SELECT password_hash FROM app_user WHERE email = ?").param(known).query(String.class).single().startsWith("{bcrypt}"));
    }

    // ---- nobody learns who has an account ----

    @Test void every_address_gets_the_same_answer_and_only_the_mail_differs() throws Exception {
        String known = newEmail(), unknown = newEmail();
        signedUp(known);
        Visitor v = new Visitor(mvc);
        for (String path : List.of("/api/v1/account/code", "/api/v1/password/code"))
            for (String email : List.of(known, unknown, ADMIN_EMAIL, ADMIN_EMAIL.toUpperCase(Locale.ROOT)))
                v.send(post(path), "email", email, "language", "en").andExpect(status().isAccepted()).andExpect(content().string(""));
        assertEquals("Your LandAlert password code", Visitor.mail(MAIL, known, 2).get("Subject").asString());
        assertEquals("You already have a LandAlert account", Visitor.subjects(MAIL, known).get(1));
        Visitor.mail(MAIL, unknown, 0);
        // The queue has been worked through: these were asked for before the mails above arrived.
        assertEquals(1, Visitor.mails(MAIL, unknown), "A reset for an unknown address must not send anything");
        assertEquals(0, Visitor.mails(MAIL, ADMIN_EMAIL));
        assertEquals(0, count("email_code", "email", ADMIN_EMAIL));

        String a = signIn(v, known, "not the password").andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        String b = signIn(v, unknown, "not the password").andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        assertEquals(a, b);
    }

    @Test void mails_come_in_the_language_asked_for() throws Exception {
        Visitor v = new Visitor(mvc);
        for (var want : List.of(List.of("si", "ඔබේ කේතය: "), List.of("ta", "உங்கள் குறியீடு: "), List.of("en", "Your code is "))) {
            String email = newEmail();
            v.send(post("/api/v1/account/code"), "email", email, "language", want.get(0)).andExpect(status().isAccepted());
            var mail = Visitor.mail(MAIL, email, 0);
            assertTrue(mail.get("Text").asString().startsWith(want.get(1) + Visitor.codeIn(mail)), mail.get("Text").asString());
            assertTrue(mail.get("Text").asString().contains("15") && !mail.get("Text").asString().contains("{"));
        }
        for (MailText text : MailText.values()) for (String language : List.of("en", "si", "ta")) assertNotNull(text.in(language), text + language);
    }

    // ---- limits ----

    @Test void after_ten_passwords_even_the_right_one_waits_and_a_reset_opens_it_again() throws Exception {
        String email = newEmail();
        signedUp(email);
        Visitor v = new Visitor(mvc);
        for (int i = 0; i < AccountService.PASSWORD_TRIES; i++) signIn(new Visitor(mvc), email, "guess number " + i).andExpect(status().isUnauthorized());
        var refused = signIn(v, email, PASSWORD).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.reason").value("TOO_MANY")).andReturn();
        int wait = Integer.parseInt(refused.getResponse().getHeader("Retry-After"));
        assertTrue(wait > 800 && wait <= 900, "Retry-After " + wait);
        reset(v, email, code(v, "/api/v1/password/code", email), OTHER).andExpect(status().isNoContent());
        signIn(v, email, OTHER).andExpect(status().isOk());
    }

    @Test void one_address_gets_five_mails_an_hour_and_one_visitor_a_hundred() throws Exception {
        String email = newEmail();
        List<Integer> answers = together(8, () -> new Visitor(mvc).send(post("/api/v1/account/code"), "email", email, "language", "en")
            .andReturn().getResponse().getStatus());
        assertEquals(List.of(202, 202, 202, 202, 202, 429, 429, 429), answers.stream().sorted().toList());

        Visitor busy = new Visitor(mvc);
        for (int i = 0; i < AccountService.PER_ADDRESS; i++) {
            try {
                accounts.signIn("nobody" + i + "@example.com", "x", busy.address);
            } catch (Refused e) {
                assertEquals(401, e.getStatusCode().value());
            }
        }
        signIn(busy, newEmail(), "x").andExpect(status().isTooManyRequests());
        signIn(new Visitor(mvc), newEmail(), "x").andExpect(status().isUnauthorized());
    }

    // ---- input ----

    @Test void bad_input_is_refused_before_anything_happens() throws Exception {
        Visitor v = new Visitor(mvc);
        for (String email : List.of("", "a", "a@b", "a b@example.com", "a@example.com\r\nBcc: b@example.com", "x".repeat(65) + "@example.com",
            "a@" + "example.".repeat(40) + "com"))
            v.send(post("/api/v1/account/code"), "email", email, "language", "en").andExpect(status().isBadRequest());
        v.send(post("/api/v1/account/code"), "email", newEmail(), "language", "fr").andExpect(status().isBadRequest());
        v.send(post("/api/v1/account/code"), "language", "en").andExpect(status().isBadRequest());
        signUp(v, newEmail(), "12345a").andExpect(status().isBadRequest());

        String email = newEmail(), code = code(v, "/api/v1/account/code", email);
        for (String weak : List.of("short", "Password123", "aaaaaaaaaaaa", "ab".repeat(37), "ම".repeat(25), email))
            v.send(post("/api/v1/account"), "email", email, "code", code, "password", weak).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("WEAK_PASSWORD"));
        v.send(post("/api/v1/account"), "email", email, "code", code, "password", "මගේ රහස් වචනය").andExpect(status().isCreated());
        signIn(v, email, "මගේ රහස් වචනය").andExpect(status().isOk());
        signIn(v, email, "x".repeat(150)).andExpect(status().isUnauthorized());   // longer than bcrypt reads
    }

    // ---- sessions and cookies ----

    @Test void the_session_cookie_is_protected_new_at_each_sign_in_and_guests_have_none() throws Exception {
        String email = newEmail();
        Visitor v = signedUp(email);
        Cookie first = v.cookies.get("SESSION");
        assertTrue(first.isHttpOnly());
        assertEquals("Lax", first.getAttribute("SameSite"));
        assertEquals(14 * 24 * 3600, first.getMaxAge());
        signIn(v, email, PASSWORD).andExpect(status().isOk());
        assertNotEquals(first.getValue(), v.cookies.get("SESSION").getValue());
        Visitor old = new Visitor(mvc);
        old.cookies.put("SESSION", first);
        isSignedIn(old, null);

        int before = jdbc.sql("SELECT COUNT(*) FROM spring_session").query(Integer.class).single();
        Visitor guest = new Visitor(mvc);
        guest.send(get("/api/v1/divisions")).andExpect(status().isOk());
        guest.send(post("/api/v1/me/delete"), "password", "x").andExpect(status().isUnauthorized());
        assertFalse(guest.cookies.containsKey("SESSION"));
        assertEquals(before, jdbc.sql("SELECT COUNT(*) FROM spring_session").query(Integer.class).single());
    }

    @Test void a_write_without_the_token_from_our_own_page_is_refused() throws Exception {
        String email = newEmail();
        Visitor v = signedUp(email);
        v.cookies.remove("XSRF-TOKEN");
        v.send(post("/api/v1/me/delete"), "password", PASSWORD).andExpect(status().isForbidden()).andExpect(jsonPath("$.reason").value("BAD_TOKEN"));
        v.cookies.remove("XSRF-TOKEN");   // the refusal brought a new one
        v.send(post("/api/v1/session"), "email", email, "password", PASSWORD).andExpect(status().isForbidden());
        assertEquals(1, count("app_user", "email", email));
    }

    // ---- mail down, database rights ----

    @Test void with_mail_down_the_site_says_so_to_everyone_and_stays_healthy() throws Exception {
        String known = newEmail();
        signedUp(known);
        Visitor v = new Visitor(mvc);
        int port = mailServer.getPort();
        mailServer.setPort(1);
        try {
            for (String email : List.of(known, newEmail(), ADMIN_EMAIL))
                v.send(post("/api/v1/password/code"), "email", email, "language", "en").andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.reason").value("MAIL_DOWN"));
            mvc.perform(get("/actuator/health")).andExpect(status().isOk());
            signIn(v, known, PASSWORD).andExpect(status().isOk());
        } finally {
            mailServer.setPort(port);
        }
        code(v, "/api/v1/password/code", known);
    }

    @Test void the_api_account_cannot_change_an_email_address_or_drop_the_accounts() {
        for (String sql : List.of("UPDATE app_user SET email = 'x@example.com'", "DROP TABLE app_user", "TRUNCATE TABLE spring_session"))
            assertThrows(DataAccessException.class, () -> jdbc.sql(sql).update(), sql);
    }
}
