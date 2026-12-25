package lk.warnings.division;

import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.LinearRing;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.geom.prep.PreparedGeometry;
import org.locationtech.jts.geom.prep.PreparedGeometryFactory;
import org.locationtech.jts.geom.util.GeometryFixer;
import org.springframework.stereotype.Component;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.GZIPInputStream;

/** Tells which division an exact spot is in. The shapes stay in memory; scripts/make_shapes.py makes the file. */
@Component
public class AreaFinder {
    /** About 1 km. A spot on a beach, or in a thin gap between two shapes, belongs to the nearest division. */
    private static final double NEAR = 0.009;

    private final GeometryFactory factory = new GeometryFactory();
    private final Map<String, PreparedGeometry> shapes = new TreeMap<>();

    public AreaFinder() throws IOException {
        try (InputStream file = AreaFinder.class.getResourceAsStream("/divisions.bin.gz");
             DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(file)))) {
            int divisions = in.readInt();
            for (int i = 0; i < divisions; i++) {
                String code = new String(in.readNBytes(7), StandardCharsets.US_ASCII);
                Polygon[] polygons = new Polygon[in.readInt()];
                for (int p = 0; p < polygons.length; p++) polygons[p] = polygon(in);
                // Some shapes cross themselves, and the two Kalmunai ones list separate pieces of land as holes. This repairs both.
                shapes.put(code, PreparedGeometryFactory.prepare(GeometryFixer.fix(factory.createMultiPolygon(polygons))));
            }
        }
    }

    /** The codes of the divisions at this spot: nearly always one, two where shapes overlap, none outside Sri Lanka. */
    public List<String> at(double latitude, double longitude) {
        Point spot = factory.createPoint(new Coordinate(longitude, latitude));
        List<String> inside = shapes.entrySet().stream().filter(s -> s.getValue().covers(spot)).map(Map.Entry::getKey).toList();
        if (!inside.isEmpty()) return inside;
        Envelope around = new Envelope(spot.getCoordinate());
        around.expandBy(NEAR);
        return shapes.entrySet().stream().filter(s -> s.getValue().getGeometry().getEnvelopeInternal().intersects(around))
            .map(s -> Map.entry(s.getKey(), s.getValue().getGeometry().distance(spot)))
            .filter(s -> s.getValue() <= NEAR).min(Comparator.comparingDouble(Map.Entry::getValue))
            .map(s -> List.of(s.getKey())).orElse(List.of());
    }

    /** On land, not only near it. */
    public boolean covers(double latitude, double longitude) {
        Point spot = factory.createPoint(new Coordinate(longitude, latitude));
        return shapes.values().stream().anyMatch(s -> s.covers(spot));
    }

    Map<String, PreparedGeometry> shapes() {
        return shapes;
    }

    private Polygon polygon(DataInputStream in) throws IOException {
        LinearRing[] rings = new LinearRing[in.readInt()];
        for (int r = 0; r < rings.length; r++) {
            Coordinate[] points = new Coordinate[in.readInt()];
            int x = 0, y = 0;
            for (int i = 0; i < points.length; i++) {
                x += in.readInt();
                y += in.readInt();
                points[i] = new Coordinate(x / 1e6, y / 1e6);
            }
            rings[r] = factory.createLinearRing(points);
        }
        return factory.createPolygon(rings[0], Arrays.copyOfRange(rings, 1, rings.length));
    }
}
