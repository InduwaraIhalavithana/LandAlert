package warnings;

import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/** Compares official DMC PDFs (named yyyy-MM-dd*.pdf) with the volunteer's copy. Args: fixtures folder, PDF folder. */
public final class Compare {
    public static void main(String[] a) throws Exception {
        Divisions d = Divisions.load(Path.of(a[0], "divisions"));
        Map<LocalDate, Map<String, Integer>> json = Landslides.readJson(Path.of(a[0], "landslides", "all.json"), d).stream()
            .collect(Collectors.toMap(Landslides.Day::date, Landslides.Day::levels));
        try (var files = Files.list(Path.of(a[1]))) {
            for (Path f : files.filter(p -> p.toString().endsWith(".pdf")).sorted().toList()) {
                String n = f.getFileName().toString();
                var r = Landslides.readPdf(f, d);
                var j = json.getOrDefault(LocalDate.parse(n.substring(0, 10)), Map.of());
                List<String> diff = new ArrayList<>();
                Set<String> all = new TreeSet<>(r.levels().keySet());
                all.addAll(j.keySet());
                for (String c : all) {
                    int p = r.levels().getOrDefault(c, 0), q = j.getOrDefault(c, 0);
                    if (p != q) diff.add(d.byCode.get(c).en() + " pdf" + p + "/copy" + q);
                }
                System.out.printf("%s valid %s to %s | pdf L3=%d all=%d | copy L3=%d all=%d | diff %d %s | problems %s%n", n, r.from(), r.to(),
                    r.levels().values().stream().filter(x -> x == 3).count(), r.levels().size(),
                    j.values().stream().filter(x -> x == 3).count(), j.size(), diff.size(), diff, r.problems());
            }
        }
    }
}
