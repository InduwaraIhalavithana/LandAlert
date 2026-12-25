package lk.warnings.division;

import org.junit.jupiter.api.Test;
import org.locationtech.jts.algorithm.construct.MaximumInscribedCircle;
import org.locationtech.jts.geom.Geometry;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * web/public/spots.json has one spot per division, for people who choose an area from the list instead of the map. Needs no database.
 * To write the file again after the shapes change: ./mvnw test -Dtest=SpotsTest -Dspots.write=true
 */
class SpotsTest {
    private static final Path FILE = Path.of("../web/public/spots.json");

    @Test void every_division_has_a_spot_that_the_server_finds_in_that_division_only() throws Exception {
        AreaFinder areas = new AreaFinder();
        if (Boolean.getBoolean("spots.write")) write(areas);
        var spots = Pattern.compile("\"(LK-\\d+)\":\\[([\\d.]+),([\\d.]+)]").matcher(Files.readString(FILE)).results().toList();
        assertEquals(areas.shapes().keySet(), spots.stream().map(s -> s.group(1)).collect(Collectors.toSet()));
        for (var s : spots) assertEquals(List.of(s.group(1)), areas.at(Double.parseDouble(s.group(2)), Double.parseDouble(s.group(3))));
    }

    /** The spot furthest from every border, away from the neighbours that overlap. */
    private static void write(AreaFinder areas) throws Exception {
        Files.writeString(FILE, areas.shapes().entrySet().stream().map(own -> {
            Geometry rest = own.getValue().getGeometry();
            for (var other : areas.shapes().entrySet())
                if (!other.getKey().equals(own.getKey()) && other.getValue().getGeometry().getEnvelopeInternal().intersects(rest.getEnvelopeInternal()))
                    rest = rest.difference(other.getValue().getGeometry());
            var spot = new MaximumInscribedCircle(rest, 0.0005).getCenter().getCoordinate();
            return String.format(Locale.ROOT, "\"%s\":[%.4f,%.4f]", own.getKey(), spot.y, spot.x);
        }).collect(Collectors.joining(",", "{", "}\n")));
    }
}
