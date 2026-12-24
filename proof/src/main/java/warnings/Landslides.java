package warnings;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import technology.tabula.ObjectExtractor;
import technology.tabula.RectangularTextContainer;
import technology.tabula.Table;
import technology.tabula.extractors.SpreadsheetExtractionAlgorithm;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Landslide levels, from the volunteer's JSON copy or straight from an official DMC PDF. */
public final class Landslides {
    /** levels: division code to its highest level. problems: anything we could not place. */
    public record Day(LocalDate date, Map<String, Integer> levels, List<String> problems) {}
    public record Report(String messageId, LocalDateTime from, LocalDateTime to, Map<String, Integer> levels, List<String> problems) {}

    public static List<Day> readJson(Path file, Divisions divisions) throws IOException {
        JsonNode root = new ObjectMapper().readTree(file.toFile());
        List<Day> out = new ArrayList<>();
        for (JsonNode day : root.isArray() ? root : List.of(root)) {
            Map<String, Integer> levels = new TreeMap<>();
            List<String> problems = new ArrayList<>();
            day.get("level_to_district_to_dsds").fields().forEachRemaining(level ->
                level.getValue().forEach(codes -> codes.forEach(code ->
                    divisions.current(code.asText()).ifPresentOrElse(
                        c -> levels.merge(c, Integer.parseInt(level.getKey()), Math::max),
                        () -> problems.add("unknown code " + code.asText())))));
            out.add(new Day(LocalDate.parse(day.get("date_id").asText()), levels, problems));
        }
        return out;
    }

    private static final Pattern VALID = Pattern.compile(
        "Validity\\s+Period\\s*:?\\s*From\\s+(\\d\\d:\\d\\d)\\s*hrs\\.?\\s*on\\s*(\\d\\d\\.\\d\\d\\.\\d{4})\\s*To\\s+(\\d\\d:\\d\\d)\\s*hrs\\.?\\s*on\\s*(\\d\\d\\.\\d\\d\\.\\d{4})");
    private static final Pattern ID = Pattern.compile("Message\\s+ID\\s*:?\\s*(\\S+)");
    private static final DateTimeFormatter AT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    public static Report readPdf(Path file, Divisions divisions) throws IOException {
        try (PDDocument pdf = PDDocument.load(file.toFile())) {
            String text = new PDFTextStripper().getText(pdf);
            Matcher v = VALID.matcher(text);
            if (!v.find()) throw new IOException("No validity period in " + file.getFileName());
            Matcher id = ID.matcher(text);
            Map<String, Integer> levels = new TreeMap<>();
            List<String> problems = new ArrayList<>();
            String district = null;
            double[] column = null;   // centre of the District, Level 1, 2 and 3 headings, kept for the following pages
            int rows = 0;
            var pages = new ObjectExtractor(pdf).extract();
            while (pages.hasNext()) {
                for (Table table : new SpreadsheetExtractionAlgorithm().extract(pages.next())) {
                    double[] heading = new double[4];
                    for (List<RectangularTextContainer> row : table.getRows()) {
                        String all = clean(row.stream().map(RectangularTextContainer::getText).collect(Collectors.joining(" ")));
                        if (AFTER_TABLE.matcher(all).find()) { column = null; break; }
                        if (headings(row, heading)) {   // the headings may sit on different rows
                            column = Arrays.stream(heading).allMatch(h -> h > 0) ? heading : null;
                            continue;
                        }
                        if (column == null) continue;
                        for (RectangularTextContainer cell : row) {
                            String text1 = clean(cell.getText());
                            if (text1.isEmpty()) continue;
                            double x = cell.getLeft() + cell.getWidth() / 2;
                            int level = 0;
                            for (int i = 1; i <= 3; i++) if (Math.abs(x - column[i]) < Math.abs(x - column[level])) level = i;
                            if (level == 0) {
                                String code = districtCode(text1);
                                if (code != null) district = code;
                                else if (!text1.equalsIgnoreCase("District")) { problems.add("UNKNOWN district " + text1); district = null; }
                                continue;
                            }
                            for (String name : names(text1)) {
                                List<String> codes = district == null ? List.of() : codes(name, district, divisions);
                                if (codes.isEmpty()) problems.add(divisions.match(name, district).status() + " L" + level + " " + (district == null ? "no district" : Divisions.DISTRICTS.get(district)) + ": " + name);
                                for (String c : codes) { levels.merge(c, level, Math::max); rows++; }
                            }
                        }
                    }
                }
            }
            if (rows == 0) problems.add("no table found");
            return new Report(id.find() ? id.group(1) : null, LocalDateTime.parse(v.group(2) + " " + v.group(1), AT),
                LocalDateTime.parse(v.group(4) + " " + v.group(3), AT), levels, problems);
        }
    }

    private static final Pattern AFTER_TABLE = Pattern.compile("(?i)shifted one level|newly added with|Special Note|Areas and places which|Previous Message|Issued by");

    private static boolean headings(List<RectangularTextContainer> row, double[] out) {
        boolean found = false;
        for (RectangularTextContainer c : row) {
            Matcher m = Pattern.compile("(?i)^(?:(District)$|Level\\s*([123]))").matcher(clean(c.getText()));
            if (m.find()) { out[m.group(1) != null ? 0 : Integer.parseInt(m.group(2))] = c.getLeft() + c.getWidth() / 2; found = true; }
        }
        return found;
    }

    static List<String> names(String cell) {
        String s = clean(cell).replaceAll("(?i)(Divisional|Secretariat|Division\\(s\\)|\\(DSD\\)|(and )?surrounding areas).*", "");
        return Arrays.stream(s.split("(?i),|&|\\band\\b")).map(String::trim)
            .filter(x -> x.matches(".*\\p{L}.*") && !x.matches("(?i)\\((Yellow|Amber|Red)\\)")).toList();
    }

    /** One name, or several run together because the report left out a comma. Every part must be a known name. */
    static List<String> codes(String text, String district, Divisions divisions) {
        Divisions.Match m = divisions.match(text, district);
        if (m.status() == Divisions.Status.MATCHED) return m.codes();
        for (int i = text.indexOf(' '); i > 0; i = text.indexOf(' ', i + 1)) {
            Divisions.Match left = divisions.match(text.substring(0, i), district);
            if (left.status() != Divisions.Status.MATCHED) continue;
            List<String> right = codes(text.substring(i + 1), district, divisions);
            if (!right.isEmpty()) return Stream.concat(left.codes().stream(), right.stream()).toList();
        }
        return List.of();
    }

    private static String clean(String s) { return s.replaceAll("[\\s\\u2193]+", " ").trim(); }

    private static String districtCode(String name) {
        String n = Divisions.normalise(name).replace("rathnapura", "ratnapura").replace("monaragala", "moneragala").replace("kaluthara", "kalutara");
        return Divisions.DISTRICTS.entrySet().stream().filter(e -> Divisions.normalise(e.getValue()).equals(n)).map(Map.Entry::getKey).findFirst().orElse(null);
    }
}
