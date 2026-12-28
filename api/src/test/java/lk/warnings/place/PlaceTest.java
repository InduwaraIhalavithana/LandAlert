package lk.warnings.place;

import lk.warnings.OracleTest;
import lk.warnings.Visitor;
import lk.warnings.division.AreaFinder;
import lk.warnings.web.Refused;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import static lk.warnings.Visitor.PASSWORD;
import static lk.warnings.Visitor.newEmail;
import static lk.warnings.Visitor.together;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(OutputCaptureExtension.class)
class PlaceTest extends OracleTest {
    private static final String PLACES = "/api/v1/me/places";
    /** Colombo Fort station. */
    private static final double LATITUDE = 6.934437, LONGITUDE = 79.842813;

    private record Spot(double latitude, double longitude) {}

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired AreaFinder areas;
    @Autowired PlaceService places;
    @Autowired PlaceRepository repository;
    @Autowired RequestMappingHandlerMapping requestMappingHandlerMapping;

    // ---- small steps ----

    private Visitor person() throws Exception {
        return Visitor.signedUp(mvc, MAIL, newEmail());
    }

    private static ResultActions add(Visitor v, String name) throws Exception {
        return add(v, name, new Spot(LATITUDE, LONGITUDE));
    }

    private static ResultActions add(Visitor v, String name, Spot spot) throws Exception {
        return v.send(post(PLACES), "name", name, "latitude", spot.latitude(), "longitude", spot.longitude(), "reach", "3");
    }

    private static JsonNode json(ResultActions answer) throws Exception {
        return Visitor.JSON.readTree(answer.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static long saved(Visitor v, String name) throws Exception {
        return json(add(v, name).andExpect(status().isCreated())).get("id").asLong();
    }

    /** All that is stored about a place, its owner and areas included. */
    private String stored(long id) {
        return jdbc.sql("SELECT * FROM place WHERE id = ?").param(id).query().listOfRows()
            + " " + jdbc.sql("SELECT division_code FROM place_area WHERE place_id = ? ORDER BY 1").param(id).query(String.class).list();
    }

    private int count(String table) {
        return jdbc.sql("SELECT COUNT(*) FROM " + table).query(Integer.class).single();
    }

    private Spot spotWhere(java.util.function.Predicate<Spot> wanted, double south, double north, double west, double east) {
        Random random = new Random(3);
        for (int i = 0; i < 100_000; i++) {
            Spot s = new Spot(south + random.nextDouble() * (north - south), west + random.nextDouble() * (east - west));
            if (wanted.test(s)) return s;
        }
        throw new AssertionError("No such spot");
    }

    private static double rounded(double degrees) {
        return Math.round(degrees * 100) / 100.0;
    }

    // ---- types that send no alert ----

    @Test void types_are_on_at_first_and_can_be_turned_off_for_one_place() throws Exception {
        Visitor v = person();
        long home = saved(v, "Home"), work = saved(v, "Workplace");
        v.send(get(PLACES)).andExpect(jsonPath("$[0].off", hasSize(0))).andExpect(jsonPath("$[1].off", hasSize(0)));
        v.send(put(PLACES + "/" + home), "name", "Home", "reach", "3", "off", List.of("POWER", "ACCIDENT", "POWER")).andExpect(status().isOk())
            .andExpect(jsonPath("$.off", contains("ACCIDENT", "POWER")));
        // Without the list nothing changes, and an empty one turns all on.
        v.send(put(PLACES + "/" + home), "name", "House", "reach", "5").andExpect(status().isOk()).andExpect(jsonPath("$.off", contains("ACCIDENT", "POWER")));
        v.send(get(PLACES)).andExpect(jsonPath("$[1].off", hasSize(0)));
        v.send(put(PLACES + "/" + home), "name", "House", "reach", "5", "off", List.of()).andExpect(jsonPath("$.off", hasSize(0)));
        v.send(put(PLACES + "/" + work), "name", "Workplace", "reach", "5", "off", List.of("EARTHQUAKE")).andExpect(status().isBadRequest());
    }

    @Test void nobody_can_turn_types_off_for_another_person() throws Exception {
        long id = saved(person(), "Home");
        person().send(put(PLACES + "/" + id), "name", "Home", "reach", "3", "off", List.of("FLOOD")).andExpect(status().isNotFound());
        assertEquals(0, jdbc.sql("SELECT COUNT(*) FROM place_type_off WHERE place_id = ?").param(id).query(Integer.class).single());
    }

    @Test void the_types_are_the_ones_in_the_database() {
        assertEquals(new java.util.TreeSet<>(List.of(Place.TYPE.split("\\|"))), new java.util.TreeSet<>(owner().sql("SELECT code FROM report_type").query(String.class).list()));
    }

    // ---- nobody sees or changes another person's places ----

    @Test void my_list_holds_only_my_places() throws Exception {
        Visitor owner = person(), other = person();
        saved(owner, "Home");
        saved(other, "Workplace");
        owner.send(get(PLACES)).andExpect(status().isOk()).andExpect(jsonPath("$[*].name", contains("Home")));
        other.send(get(PLACES)).andExpect(status().isOk()).andExpect(jsonPath("$[*].name", contains("Workplace")));
        person().send(get(PLACES)).andExpect(status().isOk()).andExpect(content().json("[]"));
    }

    @Test void another_person_cannot_change_my_place() throws Exception {
        Visitor owner = person(), other = person();
        long id = saved(owner, "Home");
        String before = stored(id);
        other.send(put(PLACES + "/" + id), "name", "Taken over", "reach", "AREA").andExpect(status().isNotFound())
            .andExpect(jsonPath("$.reason").value("NO_PLACE"));
        assertEquals(before, stored(id));
    }

    @Test void another_person_cannot_delete_my_place() throws Exception {
        Visitor owner = person(), other = person();
        long id = saved(owner, "Home");
        String before = stored(id);
        other.send(delete(PLACES + "/" + id)).andExpect(status().isNotFound()).andExpect(jsonPath("$.reason").value("NO_PLACE"));
        assertEquals(before, stored(id));
        owner.send(delete(PLACES + "/" + id)).andExpect(status().isNoContent());
        assertEquals("[] []", stored(id));
        owner.send(delete(PLACES + "/" + id)).andExpect(status().isNotFound());
    }

    /** Each query by itself, because the service has a second check that would hide a missing first one. */
    @Test void every_query_asks_whose_place_it_is() throws Exception {
        long id = saved(person(), "Home"), other = saved(person(), "Workplace");
        long stranger = jdbc.sql("SELECT user_id FROM place WHERE id = ?").param(other).query(Long.class).single();
        String before = stored(id);
        assertFalse(repository.change(stranger, id, "Taken over", "5"));
        assertEquals(before, stored(id));
        assertTrue(repository.find(stranger, id).isEmpty());
        assertFalse(repository.delete(stranger, id));
        assertEquals(before, stored(id));
    }

    @Test void saying_that_i_am_someone_else_changes_nothing() throws Exception {
        String victim = newEmail();
        Visitor owner = Visitor.signedUp(mvc, MAIL, victim), other = person();
        long ownerId = jdbc.sql("SELECT id FROM app_user WHERE email = ?").param(victim).query(Long.class).single();
        long mine = saved(owner, "Home"), theirs = saved(other, "Workplace");
        String before = stored(mine);
        long added = json(other.send(post(PLACES + "?userId=" + ownerId + "&user_id=" + ownerId).header("X-User-Id", ownerId), "name", "Extra",
            "latitude", LATITUDE, "longitude", LONGITUDE, "reach", "3", "userId", ownerId, "user_id", ownerId, "user", ownerId, "id", mine,
            "areas", List.of("LK-9999")).andExpect(status().isCreated()).andExpect(jsonPath("$.areas", contains("LK-1103")))).get("id").asLong();
        other.send(put(PLACES + "/" + theirs), "name", "Office", "reach", "5", "id", mine, "userId", ownerId, "areas", List.of("LK-9999"),
            "latitude", 9.0, "longitude", 80.5).andExpect(status().isOk());
        assertEquals(before, stored(mine));
        owner.send(get(PLACES)).andExpect(jsonPath("$", hasSize(1)));
        for (long id : List.of(added, theirs))
            assertNotEquals(ownerId, jdbc.sql("SELECT user_id FROM place WHERE id = ?").param(id).query(Long.class).single());
        other.send(get(PLACES)).andExpect(jsonPath("$", hasSize(2))).andExpect(jsonPath("$[0].name").value("Office"))
            .andExpect(jsonPath("$[0].latitude").value(6.93)).andExpect(jsonPath("$[0].areas", contains("LK-1103")));
    }

    /** Goes through every private address with an id in it, so one that is added later cannot be forgotten. */
    @Test void every_address_with_an_id_answers_the_same_for_another_persons_place_and_for_none() throws Exception {
        Visitor owner = person(), other = person();
        long id = saved(owner, "Home"), none = 999_999_999L;
        String before = stored(id);
        int tried = 0;
        for (var mapping : requestMappingHandlerMapping.getHandlerMethods().entrySet())
            for (String path : mapping.getKey().getPatternValues()) for (var method : mapping.getKey().getMethodsCondition().getMethods()) {
                if (!path.startsWith("/api/v1/me/") || !path.contains("{")) continue;
                if (List.of("/api/v1/me/votes/{report}", "/api/v1/me/flags/{report}").contains(path)) continue;   // meant for what other people posted; see VoteTest and ReviewTest
                List<String> answers = new ArrayList<>();
                for (long asked : List.of(id, none)) {
                    var answer = other.send(request(HttpMethod.valueOf(method.name()), path.replaceAll("\\{[^}]+}", String.valueOf(asked))),
                        "name", "Taken over", "reach", "10").andExpect(status().isNotFound());
                    answers.add(answer.andReturn().getResponse().getContentAsString().replace(String.valueOf(asked), "ID"));
                }
                assertEquals(answers.get(1), answers.get(0), method + " " + path);
                tried++;
            }
        assertTrue(tried >= 2, "Tried only " + tried);
        assertEquals(before, stored(id));
    }

    @Test void places_need_a_sign_in_and_our_own_token() throws Exception {
        Visitor owner = person();
        long id = saved(owner, "Home");
        String before = stored(id);
        Visitor guest = new Visitor(mvc);
        guest.send(get(PLACES)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.reason").value("SIGNED_OUT"));
        for (var write : List.of(post(PLACES), put(PLACES + "/" + id), delete(PLACES + "/" + id))) {
            owner.cookies.remove("XSRF-TOKEN");   // each refusal brings a new one
            owner.send(write, "name", "x", "latitude", LATITUDE, "longitude", LONGITUDE, "reach", "3").andExpect(status().isForbidden());
        }
        assertEquals(before, stored(id));
        owner.send(delete("/api/v1/session")).andExpect(status().isNoContent());
        owner.send(get(PLACES)).andExpect(status().isUnauthorized());
    }

    // ---- saving, changing, deleting ----

    @Test void a_place_is_saved_changed_and_deleted() throws Exception {
        Visitor v = person();
        long id = json(add(v, "  Home ").andExpect(status().isCreated()).andExpect(jsonPath("$.name").value("Home"))
            .andExpect(jsonPath("$.reach").value("3")).andExpect(jsonPath("$.areas", contains("LK-1103")))).get("id").asLong();
        for (String reach : List.of("5", "10", "AREA", "3"))
            v.send(put(PLACES + "/" + id), "name", "Home", "reach", reach).andExpect(status().isOk()).andExpect(jsonPath("$.reach").value(reach));
        v.send(put(PLACES + "/" + id), "name", "home", "reach", "AREA").andExpect(status().isOk());
        v.send(get(PLACES)).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].name").value("home"))
            .andExpect(jsonPath("$[0].reach").value("AREA")).andExpect(jsonPath("$[0].latitude").value(6.93)).andExpect(jsonPath("$[0].longitude").value(79.84));
        v.send(delete(PLACES + "/" + id)).andExpect(status().isNoContent());
        v.send(get(PLACES)).andExpect(content().json("[]"));
    }

    @Test void a_name_is_used_once_per_person_also_after_a_double_click() throws Exception {
        Visitor v = person();
        List<Integer> answers = together(6, () -> add(copy(v), "Home").andReturn().getResponse().getStatus());
        assertEquals(List.of(201, 409, 409, 409, 409, 409), answers.stream().sorted().toList());
        add(v, "HOME").andExpect(status().isConflict()).andExpect(jsonPath("$.reason").value("NAME_TAKEN"));
        long work = saved(v, "Workplace");
        v.send(put(PLACES + "/" + work), "name", "home", "reach", "3").andExpect(status().isConflict()).andExpect(jsonPath("$.reason").value("NAME_TAKEN"));
        saved(person(), "Home");   // another person may use it too
    }

    @Test void twelve_at_once_leave_exactly_five() throws Exception {
        Visitor v = person();
        AtomicInteger next = new AtomicInteger();
        List<Integer> answers = together(12, () -> add(copy(v), "Place " + next.incrementAndGet()).andReturn().getResponse().getStatus());
        assertEquals(List.of(201, 201, 201, 201, 201, 409, 409, 409, 409, 409, 409, 409), answers.stream().sorted().toList());
        JsonNode mine = json(v.send(get(PLACES)).andExpect(jsonPath("$", hasSize(5))));
        add(v, "One more").andExpect(status().isConflict()).andExpect(jsonPath("$.reason").value("PLACES_FULL"));
        v.send(delete(PLACES + "/" + mine.get(0).get("id").asLong())).andExpect(status().isNoContent());
        add(v, "One more").andExpect(status().isCreated());
    }

    /** The same signed-in browser, for sending several requests at the same moment. */
    private Visitor copy(Visitor v) throws Exception {
        Visitor same = new Visitor(mvc);
        same.cookies.putAll(v.cookies);
        return same;
    }

    // ---- the area comes from the exact spot, and only the rounded one is kept ----

    @Test void a_place_near_a_border_gets_the_area_of_its_exact_spot_and_keeps_it() throws Exception {
        Spot spot = spotWhere(s -> {
            var exact = areas.at(s.latitude(), s.longitude());
            var after = areas.at(rounded(s.latitude()), rounded(s.longitude()));
            return exact.size() == 1 && after.size() == 1 && !exact.equals(after);
        }, 6.0, 9.0, 79.8, 81.6);
        String right = areas.at(spot.latitude(), spot.longitude()).get(0);
        Visitor v = person();
        long id = json(add(v, "Home", spot).andExpect(status().isCreated()).andExpect(jsonPath("$.areas", contains(right)))).get("id").asLong();
        v.send(put(PLACES + "/" + id), "name", "Old home", "reach", "AREA", "latitude", rounded(spot.latitude()), "longitude", rounded(spot.longitude()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.areas", contains(right)));
        v.send(get(PLACES)).andExpect(jsonPath("$[0].areas", contains(right)));
    }

    @Test void a_place_where_kalmunai_and_kalmunai_north_overlap_has_both_areas() throws Exception {
        List<String> both = List.of("LK-5221", "LK-5224");
        Spot spot = spotWhere(s -> areas.at(s.latitude(), s.longitude()).equals(both), 7.3, 7.5, 81.7, 81.9);
        Visitor v = person();
        long id = json(add(v, "Home", spot).andExpect(status().isCreated()).andExpect(jsonPath("$.areas", contains("LK-5221", "LK-5224")))).get("id").asLong();
        v.send(get(PLACES)).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].areas", contains("LK-5221", "LK-5224")));
        v.send(delete(PLACES + "/" + id)).andExpect(status().isNoContent());
        assertEquals("[] []", stored(id));
    }

    @Test void the_exact_spot_is_not_stored_answered_or_logged(CapturedOutput log) throws Exception {
        Visitor v = person();
        var made = add(v, "Home").andExpect(status().isCreated());
        long id = json(made).get("id").asLong();
        // Also when it goes wrong, because errors are what usually gets logged.
        add(v, "Home").andExpect(status().isConflict());
        v.send(post(PLACES), "latitude", LATITUDE, "longitude", LONGITUDE, "reach", "3").andExpect(status().isBadRequest());
        v.send(post(PLACES), "name", "x", "latitude", LATITUDE + "north", "longitude", LONGITUDE, "reach", "3").andExpect(status().isBadRequest());
        String list = v.send(get(PLACES)).andReturn().getResponse().getContentAsString();
        String row = stored(id);
        assertTrue(row.contains("6.93") && row.contains("79.84"), row);
        // Four decimals, because the time of a log line can end in 6.934.
        for (String text : List.of(made.andReturn().getResponse().getContentAsString(), list, row, log.getAll()))
            assertFalse(text.contains("6.9344") || text.contains("79.8428"), "The exact spot is in: " + text.substring(0, Math.min(300, text.length())));
        // Even a mistake in our own code cannot store it: the columns have no room for it.
        assertEquals(List.of(2, 2), jdbc.sql("""
            SELECT data_scale FROM all_tab_columns WHERE table_name = 'PLACE' AND column_name IN ('LATITUDE', 'LONGITUDE')""").query(Integer.class).list());
    }

    // ---- input ----

    @Test void a_spot_outside_sri_lanka_is_refused() throws Exception {
        Visitor v = person();
        for (Object[] spot : new Object[][] {{9.2876, 79.3129}, {0, 0}, {79.8428, 6.9344}, {-6.9344, 79.8428}, {1e300, 1e300}, {"NaN", "NaN"}, {"Infinity", 80.0}})
            v.send(post(PLACES), "name", "Home", "latitude", spot[0], "longitude", spot[1], "reach", "3").andExpect(status().isBadRequest());
        add(v, "Home", new Spot(9.2876, 79.3129)).andExpect(jsonPath("$.reason").value("OUTSIDE"));
        v.send(get(PLACES)).andExpect(content().json("[]"));
    }

    @Test void names_in_every_language_and_code_as_text_are_kept_as_typed_and_bad_ones_refused() throws Exception {
        Visitor v = person();
        long id = saved(v, "Home");
        for (String name : List.of("නිවස", "ශ්‍රී පාද මාවත", "பெற்றோர் வீடு", "🏠", "👨‍👩‍👧 home", "O'Brien's", "<script>alert(1)</script>", "'; DROP TABLE place; --",
            "x' OR '1'='1", "ම".repeat(40), "A"))
            v.send(put(PLACES + "/" + id), "name", name, "reach", "3").andExpect(status().isOk()).andExpect(jsonPath("$.name").value(name));
        String before = stored(id);
        for (String name : List.of("", "   ", "\u00a0\u2003", "\u200d", "x".repeat(41), "x".repeat(5000), "a\nb", "a\u0000b", "a\u202eb")) {
            v.send(put(PLACES + "/" + id), "name", name, "reach", "3").andExpect(status().isBadRequest());
            v.send(post(PLACES), "name", name, "latitude", LATITUDE, "longitude", LONGITUDE, "reach", "3").andExpect(status().isBadRequest());
        }
        // Half an emoji, written as an escape because Java cannot send it as text.
        v.send(put(PLACES + "/" + id).contentType("application/json").content("{\"name\":\"a\\ud83d\",\"reach\":\"3\"}")).andExpect(status().isBadRequest());
        assertEquals(before, stored(id));
        v.send(get(PLACES)).andExpect(jsonPath("$", hasSize(1)));
    }

    @Test void broken_requests_get_a_short_4xx(CapturedOutput log) throws Exception {
        Visitor v = person();
        long id = saved(v, "Home");
        String before = stored(id);
        for (String reach : List.of("", "4", "0", "-3", "3.0", "area", "3|5", "1e1"))
            v.send(put(PLACES + "/" + id), "name", "Home", "reach", reach).andExpect(status().isBadRequest());
        // A missing reach must never quietly mean the whole area.
        v.send(put(PLACES + "/" + id), "name", "Home").andExpect(status().isBadRequest());
        v.send(post(PLACES), "name", "Work", "latitude", LATITUDE, "longitude", LONGITUDE).andExpect(status().isBadRequest());
        v.send(post(PLACES), "name", "Work", "latitude", LATITUDE, "reach", "3").andExpect(status().isBadRequest());
        for (String body : List.of("", "{", "null", "[]", "{\"name\":{\"a\":1}}", "{\"name\":\"x\",\"latitude\":[],\"longitude\":{},\"reach\":\"3\"}")) {
            var answer = v.send(post(PLACES).contentType("application/json").content(body)).andExpect(status().isBadRequest()).andReturn().getResponse();
            assertTrue(answer.getContentAsString().length() < 300 && !answer.getContentAsString().contains("Exception"), answer.getContentAsString());
        }
        for (String wrong : List.of("x", "1 OR 1=1", "1'--", "99999999999999999999", "1.5"))
            v.send(delete(PLACES + "/{id}", wrong)).andExpect(status().isBadRequest());
        v.send(delete(PLACES + "/-1")).andExpect(status().isNotFound());
        v.send(delete(PLACES + "/" + Long.MAX_VALUE)).andExpect(status().isNotFound());
        v.send(delete(PLACES)).andExpect(status().isMethodNotAllowed());
        assertEquals(before, stored(id));
        assertFalse(log.getAll().contains("Request failed") || log.getAll().contains("ORA-"), "Something was treated as our own fault");
    }

    // ---- the account and the database ----

    @Test void deleting_the_account_deletes_its_places_and_nobody_elses() throws Exception {
        String email = newEmail();
        Visitor leaving = Visitor.signedUp(mvc, MAIL, email), staying = person();
        long user = jdbc.sql("SELECT id FROM app_user WHERE email = ?").param(email).query(Long.class).single();
        long gone = saved(leaving, "Home"), kept = saved(staying, "Home");
        saved(leaving, "Workplace");
        String before = stored(kept);
        int places = count("place"), rows = count("place_area");
        leaving.send(post("/api/v1/me/delete"), "password", PASSWORD).andExpect(status().isNoContent());
        assertEquals("[] []", stored(gone));
        assertEquals(before, stored(kept));
        assertEquals(places - 2, count("place"));
        assertEquals(rows - 2, count("place_area"));
        leaving.send(get(PLACES)).andExpect(status().isUnauthorized());
        // A request that was already past the sign-in check when the account went.
        var late = assertThrows(Refused.class, () -> this.places.add(user, "Home", LATITUDE, LONGITUDE, "3"));
        assertEquals(401, late.getStatusCode().value());
    }

    @Test void a_place_is_never_saved_without_all_its_areas() throws Exception {
        long user = jdbc.sql("SELECT user_id FROM place WHERE id = ?").param(saved(person(), "Home")).query(Long.class).single();
        int before = count("place"), rows = count("place_area");
        Object service = AopTestUtils.getTargetObject(places);
        AreaFinder broken = mock(AreaFinder.class);
        when(broken.at(LATITUDE, LONGITUDE)).thenReturn(List.of("LK-1103", "LK-9999"));   // the second one cannot be saved
        ReflectionTestUtils.setField(service, "areas", broken);
        try {
            assertThrows(DataAccessException.class, () -> places.add(user, "Half", LATITUDE, LONGITUDE, "3"));
        } finally {
            ReflectionTestUtils.setField(service, "areas", areas);
        }
        assertEquals(before, count("place"));
        assertEquals(rows, count("place_area"));
    }

    @Test void the_database_itself_refuses_what_must_never_happen() throws Exception {
        long id = saved(person(), "Home");
        String before = stored(id);
        for (String sql : List.of("UPDATE place SET user_id = user_id", "UPDATE place SET latitude = 7", "UPDATE place_area SET division_code = 'LK-1103'",
            "DELETE FROM place_area", "DROP TABLE place", "UPDATE place SET reach_km = 4", "UPDATE place SET name = NULL",
            "INSERT INTO place (user_id, name, latitude, longitude) VALUES (-1, 'x', 7, 80)",
            "INSERT INTO place_area (place_id, division_code) VALUES (-1, 'LK-1103')",
            "INSERT INTO place (user_id, name, latitude, longitude) SELECT user_id, UPPER(name), 7, 80 FROM place"))
            assertThrows(DataAccessException.class, () -> jdbc.sql(sql).update(), sql);
        assertEquals(before, stored(id));
    }
}
