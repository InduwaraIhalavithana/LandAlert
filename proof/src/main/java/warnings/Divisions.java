package warnings;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.locationtech.jts.geom.*;
import org.locationtech.jts.geom.util.GeometryFixer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.*;

/** The 340 Divisional Secretariat divisions: names in three languages, map shapes, and safe name matching. */
public final class Divisions {
    public record Division(String code, String district, String en, String si, String ta, List<String> otherEnglish, double areaKm2) {}

    /** UNKNOWN and AMBIGUOUS must always reach the admin. They are never dropped and never guessed. */
    public enum Status { MATCHED, UNKNOWN, AMBIGUOUS }
    public record Match(Status status, String input, List<String> codes) {}

    public static final Map<String, String> DISTRICTS = Map.ofEntries(
        Map.entry("LK-11", "Colombo"), Map.entry("LK-12", "Gampaha"), Map.entry("LK-13", "Kalutara"),
        Map.entry("LK-21", "Kandy"), Map.entry("LK-22", "Matale"), Map.entry("LK-23", "Nuwara Eliya"),
        Map.entry("LK-31", "Galle"), Map.entry("LK-32", "Matara"), Map.entry("LK-33", "Hambantota"),
        Map.entry("LK-41", "Jaffna"), Map.entry("LK-42", "Mannar"), Map.entry("LK-43", "Vavuniya"),
        Map.entry("LK-44", "Mullaitivu"), Map.entry("LK-45", "Kilinochchi"), Map.entry("LK-51", "Batticaloa"),
        Map.entry("LK-52", "Ampara"), Map.entry("LK-53", "Trincomalee"), Map.entry("LK-61", "Kurunegala"),
        Map.entry("LK-62", "Puttalam"), Map.entry("LK-71", "Anuradhapura"), Map.entry("LK-72", "Polonnaruwa"),
        Map.entry("LK-81", "Badulla"), Map.entry("LK-82", "Moneragala"), Map.entry("LK-91", "Ratnapura"),
        Map.entry("LK-92", "Kegalle"));

    private static final GeometryFactory GF = new GeometryFactory();
    public final Map<String, Division> byCode = new TreeMap<>();
    public final Map<String, Geometry> shapes = new TreeMap<>();
    public final Map<String, String> oldCodes = new HashMap<>();
    private final Map<String, Set<String>> names = new HashMap<>();

    public static Divisions load(Path dir) throws IOException {
        Divisions d = new Divisions();
        List<String> lines = Files.readAllLines(dir.resolve("dsds.tsv"));
        List<String> head = List.of(lines.get(0).split("\t", -1));
        int id = head.indexOf("id"), name = head.indexOf("name"), other = head.indexOf("other_names"), dist = head.indexOf("district_id"), area = head.indexOf("area_sqkm");
        for (String line : lines.subList(1, lines.size())) {
            String[] c = line.split("\t", -1);
            String si = null, ta = null;
            List<String> en = new ArrayList<>();
            for (String n : c[other].split(",")) {   // sort by script: the column order is not fixed
                switch (script(n)) {
                    case SINHALA -> si = n.trim();
                    case TAMIL -> ta = n.trim();
                    default -> en.add(n.trim());
                }
            }
            Division v = new Division(c[id], c[dist], c[name], si, ta, List.copyOf(en), Double.parseDouble(c[area]));
            if (d.byCode.put(v.code, v) != null) throw new IllegalStateException("Code listed twice: " + v.code);
            d.addName(v.en, v.code);
            d.addName(si, v.code);
            d.addName(ta, v.code);
            en.forEach(n -> d.addName(n, v.code));
        }
        for (String[] a : csv(dir.resolve("aliases.csv"))) d.addName(a[1], d.require(a[0]));
        for (String[] o : csv(dir.resolve("old-codes.csv"))) {
            if (d.byCode.containsKey(o[0])) throw new IllegalStateException("Old code is in use today: " + o[0]);
            d.oldCodes.put(o[0], d.require(o[1]));
        }
        for (JsonNode f : new ObjectMapper().readTree(dir.resolve("dsds.geojson").toFile()).get("features"))
            d.shapes.put(f.at("/properties/id").asText(), geometry(f.get("geometry")));
        return d;
    }

    /** @param district only look inside this district (such as LK-23), or null for the whole country */
    public Match match(String input, String district) {
        List<String> hits = names.getOrDefault(normalise(input), Set.of()).stream()
            .filter(c -> district == null || byCode.get(c).district.equals(district)).sorted().toList();
        return new Match(hits.isEmpty() ? Status.UNKNOWN : hits.size() == 1 ? Status.MATCHED : Status.AMBIGUOUS, input, hits);
    }

    /** Today's code for a code used in the landslide data, or empty if nobody knows it. */
    public Optional<String> current(String code) {
        return byCode.containsKey(code) ? Optional.of(code) : Optional.ofNullable(oldCodes.get(code));
    }

    /** All divisions whose shape holds this point: none means outside the country (or a gap in the map). */
    public List<String> at(double lat, double lng) {
        Point p = GF.createPoint(new Coordinate(lng, lat));
        return shapes.entrySet().stream().filter(e -> e.getValue().covers(p)).map(Map.Entry::getKey).toList();
    }

    public Map<String, Set<String>> sharedNames() {
        Map<String, Set<String>> out = new TreeMap<>();
        names.forEach((n, c) -> { if (c.size() > 1) out.put(n, c); });
        return out;
    }

    static String normalise(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFC).toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{M}\\p{N}]", "");
    }

    static Character.UnicodeScript script(String s) {
        return s.codePoints().mapToObj(Character.UnicodeScript::of)
            .filter(x -> x == Character.UnicodeScript.SINHALA || x == Character.UnicodeScript.TAMIL)
            .findFirst().orElse(Character.UnicodeScript.LATIN);
    }

    private void addName(String name, String code) {
        if (name != null) names.computeIfAbsent(normalise(name), k -> new TreeSet<>()).add(code);
    }

    private String require(String code) {
        if (!byCode.containsKey(code)) throw new IllegalStateException("No such division: " + code);
        return code;
    }

    private static List<String[]> csv(Path p) throws IOException {
        return Files.readAllLines(p).stream().skip(1).filter(l -> !l.isBlank()).map(l -> l.split(",", 3)).toList();
    }

    private static Geometry geometry(JsonNode g) {
        List<Polygon> out = new ArrayList<>();
        if (g.get("type").asText().equals("Polygon")) out.add(polygon(g.get("coordinates")));
        else for (JsonNode p : g.get("coordinates")) out.add(polygon(p));
        Geometry shape = out.size() == 1 ? out.get(0) : GF.createMultiPolygon(out.toArray(Polygon[]::new));
        return shape.isValid() ? shape : GeometryFixer.fix(shape);   // 138 of the 340 cross themselves slightly
    }

    private static Polygon polygon(JsonNode rings) {
        LinearRing[] r = new LinearRing[rings.size()];
        for (int i = 0; i < r.length; i++) {
            Coordinate[] c = new Coordinate[rings.get(i).size()];
            for (int j = 0; j < c.length; j++)
                c[j] = new Coordinate(rings.get(i).get(j).get(0).asDouble(), rings.get(i).get(j).get(1).asDouble());
            r[i] = GF.createLinearRing(c);
        }
        return GF.createPolygon(r[0], Arrays.copyOfRange(r, 1, r.length));
    }
}
