package lk.warnings;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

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
            .andExpect(jsonPath("$", hasSize(340)))
            .andExpect(jsonPath("$[0].code").value("LK-1103"))
            .andExpect(jsonPath("$[0].districtCode").value("LK-11"))
            .andExpect(jsonPath("$[0].nameEn").value("Colombo"))
            .andExpect(jsonPath("$[0].nameSi").value("කොළඹ"))
            .andExpect(jsonPath("$[0].nameTa").value("கொழும்பு"));
    }

    /** Reads the source file again, so a wrong, swapped or damaged name in the migration is caught. */
    @Test void the_database_holds_exactly_the_names_in_the_source_file() throws Exception {
        List<String> lines = Files.readAllLines(Path.of("../fixtures/divisions/dsds.tsv"));
        assertEquals(341, lines.size());
        for (String line : lines.subList(1, lines.size())) {
            String[] c = line.split("\t", -1);
            List<String> others = List.of(c[5].split(","));
            var row = jdbc.sql("SELECT name_en, name_si, name_ta FROM division WHERE code = ?").param(c[0]).query().singleRow();
            String si = (String) row.get("NAME_SI"), ta = (String) row.get("NAME_TA");
            assertEquals(c[1], row.get("NAME_EN"));
            assertTrue(others.contains(si) && others.contains(ta), c[0]);
            assertTrue(si.codePoints().anyMatch(p -> Character.UnicodeScript.of(p) == Character.UnicodeScript.SINHALA), c[0]);
            assertTrue(ta.codePoints().anyMatch(p -> Character.UnicodeScript.of(p) == Character.UnicodeScript.TAMIL), c[0]);
        }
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

    @Test void health_covers_the_database_and_hides_the_details() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP")).andExpect(jsonPath("$.components").doesNotExist());
        mvc.perform(get("/actuator/env")).andExpect(status().isNotFound());
    }

    @Test void wrong_addresses_and_methods_get_one_error_format() throws Exception {
        mvc.perform(get("/api/v1/nothing")).andExpect(status().isNotFound()).andExpect(jsonPath("$.status").value(404));
        mvc.perform(post("/api/v1/divisions")).andExpect(status().isMethodNotAllowed()).andExpect(jsonPath("$.status").value(405));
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
