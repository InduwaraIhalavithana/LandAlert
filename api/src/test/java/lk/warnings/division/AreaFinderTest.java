package lk.warnings.division;

import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Envelope;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** Needs no database. */
class AreaFinderTest {
    private static final AreaFinder AREAS = finder();

    private static AreaFinder finder() {
        try {
            return new AreaFinder();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** For these the source states another size than its own shape has. These are the sizes of the shapes, in square kilometres. */
    private static final Map<String, Double> SIZES = Map.of("LK-5109", 30.83, "LK-5115", 1.88, "LK-5136", 44.10,
        "LK-5221", 11.26, "LK-5224", 6.45, "LK-6218", 247.49);

    /** A repair that threw away part of a shape would show here. */
    @Test void every_shape_is_valid_and_has_the_size_the_source_gives() throws Exception {
        var lines = Files.readAllLines(Path.of("../fixtures/divisions/dsds.tsv"));
        assertEquals(340, AREAS.shapes().size());
        List<String> wrong = new ArrayList<>();
        for (String line : lines.subList(1, lines.size())) {
            String[] c = line.split("\t", -1);
            var shape = AREAS.shapes().get(c[0]).getGeometry();
            assertTrue(shape.isValid(), c[0]);
            double km2 = shape.getArea() * 111.2 * 111.2 * Math.cos(Math.toRadians(Double.parseDouble(c[3])));
            double source = SIZES.getOrDefault(c[0], Double.parseDouble(c[2]));
            if (Math.abs(km2 - source) > source * 0.03) wrong.add(c[0] + " " + c[1] + ": " + km2 + ", source " + source);
        }
        assertEquals(List.of(), wrong);
    }

    @Test void known_places_are_in_the_right_division() {
        assertEquals(List.of("LK-1103"), AREAS.at(6.9344, 79.8428));   // Colombo Fort station
        assertEquals(List.of("LK-1109"), AREAS.at(6.9036, 79.9547));   // Battaramulla, Kaduwela
        assertEquals(List.of("LK-1124"), AREAS.at(6.8868, 79.9187));   // Parliament, Kotte
    }

    @Test void a_pin_where_kalmunai_and_kalmunai_north_overlap_is_in_both() {
        var both = AREAS.shapes().get("LK-5221").getGeometry().intersection(AREAS.shapes().get("LK-5224").getGeometry());
        var pin = both.getInteriorPoint().getCoordinate();
        assertEquals(List.of("LK-5221", "LK-5224"), AREAS.at(pin.y, pin.x));
    }

    /** Why FR-37 asks for the exact pin: after rounding, some pins land in the neighbour. */
    @Test void rounding_first_would_give_some_pins_the_wrong_area() {
        Random random = new Random(1);
        int tried = 0, moved = 0;
        while (tried < 2000) {
            double latitude = 6 + random.nextDouble() * 3, longitude = 79.8 + random.nextDouble() * 1.8;
            var exact = AREAS.at(latitude, longitude);
            if (exact.isEmpty()) continue;
            tried++;
            if (!exact.equals(AREAS.at(Math.round(latitude * 100) / 100.0, Math.round(longitude * 100) / 100.0))) moved++;
        }
        assertTrue(moved > 20, "moved " + moved);
    }

    @Test void a_beach_belongs_to_the_nearest_division_and_the_sea_and_india_to_none() {
        Envelope all = new Envelope();
        AREAS.shapes().values().forEach(s -> all.expandToInclude(s.getGeometry().getEnvelopeInternal()));
        // The southernmost point of the island, then a little south of it.
        double south = all.getMinY();
        var tip = AREAS.shapes().values().stream().flatMap(s -> java.util.Arrays.stream(s.getGeometry().getCoordinates()))
            .filter(c -> c.y == south).findFirst().orElseThrow();
        assertEquals(AREAS.at(tip.y, tip.x), AREAS.at(tip.y - 0.005, tip.x));
        assertFalse(AREAS.at(tip.y - 0.005, tip.x).isEmpty());
        assertEquals(List.of(), AREAS.at(tip.y - 0.02, tip.x));
        assertEquals(List.of(), AREAS.at(9.2876, 79.3129));   // Rameswaram, India
        assertEquals(List.of(), AREAS.at(0, 0));
    }

    /** Shapes from the source do not fit exactly. Outside Kalmunai a pin should hardly ever be in two divisions. */
    @Test void overlaps_are_rare() {
        Random random = new Random(2);
        int tried = 0;
        Map<List<String>, Integer> doubles = new HashMap<>();
        while (tried < 5000) {
            var codes = AREAS.at(5.9 + random.nextDouble() * 3.95, 79.6 + random.nextDouble() * 2.3);
            if (codes.isEmpty()) continue;
            tried++;
            if (codes.size() > 1 && !codes.equals(List.of("LK-5221", "LK-5224"))) doubles.merge(codes, 1, Integer::sum);
        }
        assertTrue(doubles.values().stream().mapToInt(i -> i).sum() < 25, doubles.toString());
    }
}
