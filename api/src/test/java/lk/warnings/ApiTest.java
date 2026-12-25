package lk.warnings;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ApiTest extends OracleTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;

    @Test void lists_every_division_with_names_in_three_languages() throws Exception {
        mvc.perform(get("/api/v1/divisions")).andExpect(status().isOk())
            .andExpect(header().exists("X-Request-Id"))
            .andExpect(header().string("Cache-Control", "max-age=3600, private"))
            .andExpect(jsonPath("$", hasSize(340)))
            .andExpect(jsonPath("$[0].code").value("LK-1103"))
            .andExpect(jsonPath("$[0].districtCode").value("LK-11"))
            .andExpect(jsonPath("$[0].nameEn").value("Colombo"))
            .andExpect(jsonPath("$[0].nameSi").value("කොළඹ"))
            .andExpect(jsonPath("$[0].nameTa").value("கொழும்பு"));
    }

    /** Reads the source files again, so a wrong, swapped or damaged name in a migration is caught. */
    @Test void the_database_holds_exactly_the_names_in_the_source_file_with_its_corrections() throws Exception {
        List<String> lines = Files.readAllLines(Path.of("../fixtures/divisions/dsds.tsv"));
        assertEquals(341, lines.size());
        Map<String, String> corrected = new HashMap<>();
        for (String line : Files.readAllLines(Path.of("../fixtures/divisions/name-corrections.csv")).stream().skip(1).toList()) {
            String[] c = line.split(",", 4);
            assertNull(corrected.put(c[0] + c[1], c[2]), line);
        }
        assertEquals(34, corrected.size());
        for (String line : lines.subList(1, lines.size())) {
            String[] c = line.split("\t", -1);
            List<String> others = List.of(c[5].split(","));
            var row = jdbc.sql("SELECT name_en, name_si, name_ta FROM division WHERE code = ?").param(c[0]).query().singleRow();
            String si = (String) row.get("NAME_SI"), ta = (String) row.get("NAME_TA");
            assertEquals(c[1], row.get("NAME_EN"));
            String rightSi = corrected.remove(c[0] + "si"), rightTa = corrected.remove(c[0] + "ta");
            assertTrue(rightSi == null ? others.contains(si) : rightSi.equals(si) && !others.contains(si), c[0]);
            assertTrue(rightTa == null ? others.contains(ta) : rightTa.equals(ta) && !others.contains(ta), c[0]);
            assertTrue(si.codePoints().anyMatch(p -> Character.UnicodeScript.of(p) == Character.UnicodeScript.SINHALA), c[0]);
            assertTrue(ta.codePoints().anyMatch(p -> Character.UnicodeScript.of(p) == Character.UnicodeScript.TAMIL), c[0]);
        }
        assertEquals(Map.of(), corrected, "Corrections for a code that does not exist");
        for (String column : List.of("name_si", "name_ta"))
            assertEquals(340, jdbc.sql("SELECT COUNT(DISTINCT " + column + ") FROM division").query(Integer.class).single(), column);
    }

    @Test void the_old_name_kotmale_points_to_both_new_divisions() {
        assertEquals(List.of("LK-2302", "LK-2303"),
            jdbc.sql("SELECT division_code FROM division_alias WHERE alias = 'Kotmale' ORDER BY 1").query(String.class).list());
    }

    @Test void the_api_account_cannot_change_or_drop_the_divisions() {
        for (String sql : List.of("DROP TABLE division", "DELETE FROM division", "UPDATE division SET name_en = 'x'", "CREATE TABLE mine (id NUMBER)")) {
            var e = assertThrows(DataAccessException.class, () -> jdbc.sql(sql).update(), sql);
            String why = String.valueOf(e.getMostSpecificCause().getMessage());
            assertTrue(why.contains("ORA-01031") || why.contains("ORA-41900") || why.contains("ORA-00942"), sql + ": " + why);
        }
        assertEquals(340, jdbc.sql("SELECT COUNT(*) FROM division").query(Integer.class).single());
    }

    @Test void a_guest_can_ask_which_area_a_spot_is_in() throws Exception {
        Visitor guest = new Visitor(mvc);
        // In Ratmalana, 350 m from Moratuwa. The second is where Kalmunai North and Kalmunai overlap.
        guest.send(post("/api/v1/divisions/here"), "latitude", 6.81472, "longitude", 79.88535).andExpect(status().isOk()).andExpect(content().json("[\"LK-1131\"]"));
        guest.send(post("/api/v1/divisions/here"), "latitude", 7.42044, "longitude", 81.81017).andExpect(content().json("[\"LK-5221\",\"LK-5224\"]"));
        guest.send(post("/api/v1/divisions/here"), "latitude", 13.08, "longitude", 80.27).andExpect(status().isBadRequest()).andExpect(jsonPath("$.reason").value("OUTSIDE"));
        guest.send(post("/api/v1/divisions/here"), "latitude", "NaN", "longitude", 80.27).andExpect(status().isBadRequest());
        guest.send(post("/api/v1/divisions/here"), "latitude", 6.8).andExpect(status().isBadRequest());
        // Never in an address.
        mvc.perform(get("/api/v1/divisions/here?latitude=6.8&longitude=79.9")).andExpect(status().isMethodNotAllowed());
    }

    @Test void health_covers_the_database_and_hides_the_details() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP")).andExpect(jsonPath("$.components").doesNotExist());
        mvc.perform(get("/actuator/env")).andExpect(status().isNotFound());
    }

    @Test void wrong_addresses_and_methods_get_one_error_format() throws Exception {
        mvc.perform(get("/api/v1/nothing")).andExpect(status().isNotFound()).andExpect(jsonPath("$.status").value(404));
        new Visitor(mvc).send(post("/api/v1/divisions")).andExpect(status().isMethodNotAllowed()).andExpect(jsonPath("$.status").value(405));
    }

    /** The web app's types are made from openapi.json. To update it on purpose: ./mvnw test -Dopenapi.write=true */
    @Test void the_saved_api_description_is_up_to_date() throws Exception {
        String now = mvc.perform(get("/api/openapi")).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8) + "\n";
        Path saved = Path.of("openapi.json");
        if (Boolean.getBoolean("openapi.write")) Files.writeString(saved, now);
        assertEquals(Files.readString(saved).replace("\r\n", "\n"), now, "Run: mvnw test -Dopenapi.write=true, then npm run types in web/");
    }
}
