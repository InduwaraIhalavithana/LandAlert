package warnings;

import org.junit.jupiter.api.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class ProofTest {
    static final Path F = Path.of("..", "fixtures");
    static final Instant NOW = Instant.parse("2026-12-24T08:00:00Z");   // 13:30 in Sri Lanka
    static final List<String> LANGS = List.of("en", "si", "ta");
    static Divisions d;

    @BeforeAll static void load() throws Exception { d = Divisions.load(F.resolve("divisions")); }

    static Cap.Alert cap(String lang, String name) throws Exception {
        return Cap.read(Files.readAllBytes(F.resolve("weather/simulated/" + lang + "/" + name + ".xml")));
    }

    // Divisions

    @Test void every_division_has_a_code_three_names_and_a_valid_shape_in_the_right_place() {
        assertEquals(340, d.byCode.size());
        assertEquals(d.byCode.keySet(), d.shapes.keySet());
        for (var v : d.byCode.values()) {
            assertFalse(v.en().isBlank(), v.code());
            assertNotNull(v.si(), v.code());
            assertNotNull(v.ta(), v.code());
            assertTrue(Divisions.DISTRICTS.containsKey(v.district()), v.code());
            assertEquals(List.of(v.code()), d.match(v.en(), null).codes(), "English name must be unique");
            var shape = d.shapes.get(v.code());
            assertTrue(shape.isValid(), "Broken shape " + v.code());
            var p = shape.getInteriorPoint();
            var found = d.at(p.getY(), p.getX());
            if (v.en().startsWith("Kalmunai")) assertTrue(found.contains(v.code()), v.en());   // the two overlap at the source
            else assertEquals(List.of(v.code()), found, v.en());
        }
    }

    /** The two Kalmunai shapes are wrong at the source and share their names, so always warn both. Mundel is only 12% off. */
    @Test void repaired_shapes_have_the_right_size_except_three_known_ones() {
        Set<String> wrong = new TreeSet<>();
        for (var v : d.byCode.values()) {
            var g = d.shapes.get(v.code());
            double km2 = g.getArea() * 111.32 * 110.6 * Math.cos(Math.toRadians(g.getCentroid().getY()));
            if (Math.abs(km2 - v.areaKm2()) / v.areaKm2() > 0.06) wrong.add(v.en());
        }
        assertEquals(Set.of("Kalmunai", "Kalmunai North", "Mundel"), wrong);
    }

    @Test void a_point_outside_sri_lanka_is_in_no_division() { assertEquals(List.of(), d.at(13.08, 80.27)); }

    @Test void the_four_different_spellings_from_a_real_alert_are_matched() {
        Map.of("Kuruwita", "LK-9106", "Nivitigala", "LK-9136", "Pitabeddara", "LK-3203", "Avissawella", "LK-1115")
            .forEach((name, code) -> assertEquals(List.of(code), d.match(name, null).codes(), name));
    }

    @Test void a_name_used_by_two_divisions_is_flagged_and_not_guessed() {
        assertEquals(Divisions.Status.AMBIGUOUS, d.match("කල්මුනේ", null).status());
        assertEquals(List.of("LK-5221", "LK-5224"), d.match("கல்முனை", null).codes());
        assertEquals(Divisions.Status.AMBIGUOUS, d.match("Kotmale", null).status());
    }

    @Test void only_known_names_are_shared() {
        assertEquals(Set.of("කල්මුනේ", "கல்முனை", "kotmale"), d.sharedNames().keySet());
    }

    @Test void an_unknown_name_is_reported() { assertEquals(Divisions.Status.UNKNOWN, d.match("Atlantis", null).status()); }

    // Landslides

    @Test void all_past_days_parse_with_no_unknown_code() throws Exception {
        var days = Landslides.readJson(F.resolve("landslides/all.json"), d);
        assertEquals(621, days.size());
        for (var day : days) assertEquals(List.of(), day.problems(), day.date().toString());
    }

    @Test void the_official_pdf_for_26_october_matches_what_was_read_by_eye() throws Exception {
        var r = Landslides.readPdf(F.resolve("landslides/pdf/2026-10-26_1800.pdf"), d);
        assertEquals("LEWM-26-10-2026-1800-33", r.messageId());
        assertEquals(List.of(), r.problems());
        assertEquals(Set.of("Bulathsinhala", "Dodangoda", "Ambagamuwa Korale", "Norwood", "Kuruvita", "Elapatha", "Ayagama",
            "Opanayake", "Pelmadulla", "Ratnapura"), level3(r.levels()));
        assertEquals(1, r.levels().get("LK-2312"), "Nuwara Eliya is yellow");
        assertEquals(LocalDateTime.of(2026, 10, 26, 18, 0), r.from());
    }

    /** Why the volunteer's copy cannot be our main source. If this ever fails, the copy got better: look again. */
    @Test void the_copy_misses_evacuation_areas_that_are_in_the_official_pdf() throws Exception {
        var copy = Landslides.readJson(F.resolve("landslides/all.json"), d);
        var october = copy.stream().filter(x -> x.date().equals(LocalDate.of(2026, 10, 26))).findFirst().orElseThrow();
        assertEquals(Set.of(), level3(october.levels()));
        var missed = level3(Landslides.readPdf(F.resolve("landslides/pdf-copied-days/2025-11-29.pdf"), d).levels());
        missed.removeAll(level3(copy.stream().filter(x -> x.date().equals(LocalDate.of(2025, 11, 29))).findFirst().orElseThrow().levels()));
        assertEquals(Set.of("Kothmale West", "Mathurata", "Nildandahinna", "Thalawakele", "Norwood"), missed);
    }

    @Test void every_saved_pdf_reads_is_valid_for_24_hours_and_reports_what_it_cannot_place() throws Exception {
        List<String> problems = new ArrayList<>();
        int n = 0;
        for (String dir : List.of("pdf", "pdf-copied-days")) try (var files = Files.list(F.resolve("landslides/" + dir))) {
            for (Path p : files.sorted().toList()) {
                var r = Landslides.readPdf(p, d);
                assertEquals(Duration.ofHours(24), Duration.between(r.from(), r.to()), p.toString());
                assertFalse(r.levels().isEmpty(), p.toString());
                problems.addAll(r.problems());
                n++;
            }
        }
        assertEquals(75, n);
        // Kotmale: old name. Baduraliya: a town. "Ko" and "Bibila in": typing mistakes in the report itself.
        assertEquals(Set.of("AMBIGUOUS L1 Nuwara Eliya: Kotmale", "UNKNOWN L2 Kalutara: Baduraliya", "UNKNOWN L2 Nuwara Eliya: Ko",
            "UNKNOWN L2 Moneragala: Bibila in"), new TreeSet<>(problems));
    }

    static Set<String> level3(Map<String, Integer> levels) {
        Set<String> out = new TreeSet<>();
        levels.forEach((c, l) -> { if (l == 3) out.add(d.byCode.get(c).en()); });
        return out;
    }

    // Weather

    @Test void todays_real_feed_is_empty_and_that_is_not_an_error() throws Exception {
        for (String l : LANGS)
            assertEquals(List.of(), Cap.readRss(Files.readAllBytes(F.resolve("weather/real/empty-2026-12-24-" + l + ".rss.xml"))));
    }

    @Test void a_simulated_warning_reads_in_three_languages_and_is_one_warning() throws Exception {
        Set<String> ids = new HashSet<>(), events = new HashSet<>(), feedIds = new HashSet<>();
        for (String l : LANGS) {
            var a = cap(l, "new");
            assertEquals(l, a.language());
            assertFalse(a.instruction().isBlank());
            ids.add(a.identifier());
            events.add(a.event());
            feedIds.add(Cap.readRss(Files.readAllBytes(F.resolve("weather/simulated/" + l + "/rss.xml"))).get(0).feedId());
        }
        assertEquals(1, ids.size());
        assertEquals(1, feedIds.size());
        assertEquals(Set.of("Lightning", "අකුණු", "மின்னல்"), events);
    }

    @Test void each_kind_of_warning_is_recognised() throws Exception {
        for (String l : LANGS) {
            assertEquals(Cap.State.ACTIVE, cap(l, "new").state(NOW));
            assertEquals(Cap.State.ACTIVE, cap(l, "updated").state(NOW));
            assertEquals(List.of("SIMULATED-new"), cap(l, "updated").replaces());
            assertEquals(Cap.State.CANCELS_OTHERS, cap(l, "cancelled").state(NOW));
            assertEquals(List.of("SIMULATED-updated"), cap(l, "cancelled").replaces());
            assertEquals(Cap.State.EXPIRED, cap(l, "expired").state(NOW));
            assertEquals(Cap.State.NOT_REAL, cap(l, "test-message").state(NOW));
            assertEquals(Cap.State.NOT_YET, cap(l, "starts-tomorrow").state(NOW));
        }
    }

    @Test void weather_divisions_are_matched_and_typing_mistakes_are_reported() throws Exception {
        var good = cap("en", "new");
        assertEquals(List.of("Ratnapura", "Colombo"), good.districts());
        assertEquals(List.of("LK-9106", "LK-9136", "LK-1115", "LK-9112"),
            good.divisions().stream().flatMap(n -> d.match(n, null).codes().stream()).toList());
        var bad = cap("en", "unknown-name").divisions().stream().map(n -> d.match(n, null)).toList();
        assertEquals(List.of("DEHIATTAKANDIYD", "PADAW IYA"),
            bad.stream().filter(m -> m.status() == Divisions.Status.UNKNOWN).map(Divisions.Match::input).toList());
    }

    @Test void an_xml_file_that_tries_to_read_our_disk_is_refused() {
        String x = "<!DOCTYPE a [<!ENTITY e SYSTEM \"file:///c:/windows/win.ini\">]><alert xmlns=\"urn:oasis:names:tc:emergency:cap:1.1\">&e;</alert>";
        for (String bad : List.of(x, x.replace("SYSTEM \"file:///c:/windows/win.ini\"", "\"harmless\""))) {
            var e = assertThrows(org.xml.sax.SAXParseException.class, () -> Cap.read(bad.getBytes(StandardCharsets.UTF_8)));
            assertTrue(e.getMessage().contains("DOCTYPE"), e.getMessage());
        }
    }

    @Test void a_web_page_instead_of_a_feed_is_an_error_not_an_empty_list() {
        assertThrows(IllegalArgumentException.class, () -> Cap.readRss("<html><body/></html>".getBytes(StandardCharsets.UTF_8)));
    }
}
