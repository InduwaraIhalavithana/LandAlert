package lk.warnings.alert;

import lk.warnings.alert.AlertRepository.Kind;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class AlertTextTest {
    private static final Map<String, String> TYPES = Map.of("FLOOD", "typeFlood", "LANDSLIDE", "typeLandslide", "ROAD", "typeRoad", "ACCIDENT", "typeAccident",
        "TREE", "typeTree", "BUILDING", "typeBuilding", "POWER", "typePower");

    /** The alert and the page it opens must not call the same thing by two names. */
    @ParameterizedTest @ValueSource(strings = {"en", "si", "ta"})
    void uses_the_words_of_the_website(String language) throws Exception {
        String site = Files.readString(Path.of("../web/src/app/i18n/" + language + ".ts"));
        for (var type : TYPES.entrySet()) {
            String name = word(site, type.getValue());
            assertTrue(AlertText.of(Kind.WARNING, type.getKey(), "X", false, false, language).title().endsWith(": " + name), name);
            String over = AlertText.of(Kind.CLEARED, type.getKey(), "X", false, false, language).title();
            String state = word(site, type.getKey().equals("POWER") ? "powerBack" : type.getKey().matches("ROAD|ACCIDENT") ? "roadClear" : "stateCleared");
            assertTrue(over.toLowerCase(java.util.Locale.ROOT).endsWith(state.toLowerCase(java.util.Locale.ROOT)), over);
        }
        for (Kind kind : Kind.values()) if (kind != Kind.WARNING)
            assertTrue(AlertText.of(kind, "FLOOD", "X", false, false, language).body().endsWith(word(site, "noWarningsText")), "Never sounds as if it were safe");
    }

    private static String word(String site, String key) {
        Matcher m = Pattern.compile("^  " + key + ":\\s+'([^']+)'", Pattern.MULTILINE).matcher(site);
        assertTrue(m.find(), key);
        return m.group(1);
    }

    @ParameterizedTest @ValueSource(strings = {"en", "si", "ta"})
    void starts_with_the_community_names_the_place_and_fits_in_one_message(String language) {
        String start = Map.of("en", "COMMUNITY", "si", "ප්‍රජා", "ta", "சமூக").get(language), place = "ක්‍".repeat(13);
        for (Kind kind : Kind.values()) for (String type : TYPES.keySet()) for (boolean area : new boolean[] {true, false}) {
            var text = AlertText.of(kind, type, place, area, area, language);
            assertTrue(text.title().startsWith(start));
            assertTrue(text.body().contains("“" + place + "”"));
            assertFalse((text.title() + text.body()).contains("{"), text.toString());
            assertTrue((text.title() + text.body()).getBytes(StandardCharsets.UTF_8).length < 2500);
            var without = AlertText.of(kind, type, null, area, !area, language);
            assertFalse((without.title() + without.body()).contains("null"));
        }
        assertNotEquals(AlertText.of(Kind.WARNING, "FLOOD", place, true, false, language), AlertText.of(Kind.WARNING, "FLOOD", place, false, false, language));
    }
}
