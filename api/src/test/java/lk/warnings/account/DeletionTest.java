package lk.warnings.account;

import lk.warnings.OracleTest;
import lk.warnings.Visitor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Goes through every table, so one that is added later cannot be forgotten when an account is deleted. */
class DeletionTest extends OracleTest {
    /** How to find one person's rows. A new table that holds anything about people belongs here. */
    private static final Map<String, String> PERSONAL = Map.ofEntries(
        Map.entry("APP_USER", "id = :id"),
        Map.entry("DELIVERY", "device_id = :device"),
        Map.entry("DEVICE", "user_id = :id"),
        Map.entry("EMAIL_CODE", "email = :email"),
        Map.entry("PLACE", "user_id = :id"),
        Map.entry("PLACE_AREA", "place_id = :place"),
        Map.entry("PLACE_TYPE_OFF", "place_id = :place"),
        Map.entry("REPORT", "user_id = :id"),
        Map.entry("REPORT_AREA", "report_id = :report"),
        Map.entry("REPORT_FLAG", "user_id = :id"),
        Map.entry("REPORT_VOTE", "user_id = :id"),
        Map.entry("SPRING_SESSION", "principal_name = TO_CHAR(:id)"),
        Map.entry("SPRING_SESSION_ATTRIBUTES", "session_primary_id IN (:sessions)"),
        Map.entry("STRIKE", "user_id = :id"));
    /** RATE_LIMIT holds only hashes, which are removed when their time is over. ADMIN_LOG is about the admin, who cannot be deleted, and has
     *  the bare number of an unblocked account, which leads nowhere once that is gone. */
    private static final Set<String> NOT_PERSONAL = Set.of("ALERT", "DIVISION", "DIVISION_ALIAS", "REPORT_TYPE", "RATE_LIMIT", "ADMIN_LOG");

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;

    @Test void a_deleted_account_leaves_nothing_in_any_table() throws Exception {
        Set<String> tables = new HashSet<>(owner().sql("SELECT table_name FROM user_tables WHERE table_name <> 'flyway_schema_history'").query(String.class).list());
        Set<String> known = new HashSet<>(PERSONAL.keySet());
        known.addAll(NOT_PERSONAL);
        assertEquals(known, tables, "Decide for a new table whether it holds anything about people");

        String email = Visitor.newEmail();
        Visitor v = Visitor.signedUp(mvc, MAIL, email);
        v.send(post("/api/v1/me/places"), "name", "Home", "latitude", 6.9344, "longitude", 79.8428, "reach", "3").andExpect(status().isCreated());
        v.send(post("/api/v1/me/reports"), "type", "FLOOD", "latitude", 6.05, "longitude", 80.55, "myLatitude", 6.05, "myLongitude", 80.55)
            .andExpect(status().isCreated());
        Visitor.signedUp(mvc, MAIL, Visitor.newEmail()).send(post("/api/v1/me/reports"), "type", "TREE", "latitude", 6.05, "longitude", 80.55,
            "myLatitude", 6.05, "myLongitude", 80.55).andExpect(status().isCreated());
        long other = jdbc.sql("SELECT MAX(id) FROM report").query(Long.class).single();
        v.send(put("/api/v1/me/votes/" + other), "vote", "SEEN", "myLatitude", 6.05, "myLongitude", 80.55).andExpect(status().isOk());
        v.send(put("/api/v1/me/flags/" + other)).andExpect(status().isNoContent());
        v.send(post("/api/v1/password/code"), "email", email, "language", "en").andExpect(status().isAccepted());
        Visitor.mail(MAIL, email, 1);
        // On a second device: signing out the one that asks would hide that the other stays signed in.
        new Visitor(mvc).send(post("/api/v1/session"), "email", email, "password", Visitor.PASSWORD).andExpect(status().isOk());
        long id = jdbc.sql("SELECT id FROM app_user WHERE email = ?").param(email).query(Long.class).single();
        owner().sql("INSERT INTO strike (user_id, type_code, posted_at) VALUES (?, 'FLOOD', SYSTIMESTAMP)").param(id).update();
        v.send(put("/api/v1/me/device"), "endpoint", "https://fcm.googleapis.com/fcm/send/" + id, "p256dh", Visitor.BROWSER_KEY, "auth", "A".repeat(22),
            "language", "en").andExpect(status().isNoContent());
        jdbc.sql("INSERT INTO place_type_off (place_id, type_code) SELECT id, 'POWER' FROM place WHERE user_id = ?").param(id).update();
        long device = jdbc.sql("SELECT id FROM device WHERE user_id = ?").param(id).query(Long.class).single();
        owner().sql("INSERT INTO alert (report_id, kind) VALUES (?, 'WARNING')").param(other).update();
        jdbc.sql("INSERT INTO delivery (alert_id, device_id, place_id) SELECT a.id, ?, p.id FROM alert a, place p WHERE a.report_id = ? AND p.user_id = ?").params(device, other, id).update();
        Map<String, Object> person = Map.of("device", device, "id", id, "email", email,
            "place", jdbc.sql("SELECT id FROM place WHERE user_id = ?").param(id).query(Long.class).single(),
            "report", jdbc.sql("SELECT id FROM report WHERE user_id = ?").param(id).query(Long.class).single(),
            "sessions", jdbc.sql("SELECT primary_id FROM spring_session WHERE principal_name = ?").param(String.valueOf(id)).query(String.class).list());

        for (var table : PERSONAL.entrySet()) assertTrue(rows(table, person) > 0, table.getKey() + " has no row, so this test would prove nothing");
        assertEquals(Set.of("APP_USER.EMAIL", "EMAIL_CODE.EMAIL"), holding(email));

        v.send(post("/api/v1/me/delete"), "password", Visitor.PASSWORD).andExpect(status().isNoContent());
        for (var table : PERSONAL.entrySet()) assertEquals(0, rows(table, person), "Left in " + table.getKey());
        assertEquals(Set.of(), holding(email));
    }

    private int rows(Map.Entry<String, String> table, Map<String, Object> person) {
        return jdbc.sql("SELECT COUNT(*) FROM " + table.getKey() + " WHERE " + table.getValue()).params(person).query(Integer.class).single();
    }

    /** Every text column of every table in which this text is found. */
    private Set<String> holding(String text) {
        List<String> columns = owner().sql("""
            SELECT table_name || '.' || column_name FROM user_tab_columns WHERE table_name <> 'flyway_schema_history'
            AND data_type IN ('VARCHAR2', 'CHAR', 'CLOB')""")
            .query(String.class).list();
        assertTrue(columns.size() > 10, "Found only " + columns);
        Set<String> found = new HashSet<>();
        for (String column : columns) {
            String[] c = column.split("\\.");
            if (owner().sql("SELECT COUNT(*) FROM " + c[0] + " WHERE INSTR(" + c[1] + ", ?) > 0").param(text).query(Integer.class).single() > 0) found.add(column);
        }
        return found;
    }
}
