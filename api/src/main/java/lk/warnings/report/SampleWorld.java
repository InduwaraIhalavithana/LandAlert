package lk.warnings.report;

import lk.warnings.division.AreaFinder;
import lk.warnings.report.Report.Type;
import lk.warnings.report.ReportService.Spot;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.IntStream;

/**
 * Made-up people and what happened to their warnings, the same each time. Only the plan: SampleData plays it through the real rules.
 * Everybody posts and votes in their own district, never more often than the site allows.
 */
class SampleWorld {
    /** The people to sign in as for a demo. NEW joined three hours ago, and the admin has blocked BLOCKED. */
    static final String MAIN = "nimal@example.com", NEW = "newcomer@example.com", BLOCKED = "blocked@example.com";
    static final int PEOPLE = 300;

    /** FLAG_COMMENT: reports the last comment before it. */
    enum What { SEEN, NOT_TRUE, CLEARED, FLAG, HIDE, COMMENT, FLAG_COMMENT }

    record Person(String email, int hoursOld) {}

    /** {@code minute}: so long after the post. {@code who} is empty for what the admin does, and {@code text} for all but a comment. */
    record Event(int minute, What what, Person who, String text) {
        Event(int minute, What what, Person who) {
            this(minute, what, who, null);
        }
    }

    /** {@code age}: posted so many minutes before now. */
    record Story(Type type, Spot spot, Person poster, int age, List<Event> events) {}

    private record Town(Spot spot, String district) {}

    private static final Set<String> HILLS = Set.of("LK-13", "LK-21", "LK-22", "LK-23", "LK-81", "LK-91", "LK-92");
    private static final String[] NAMES = {"kasun", "nadeesha", "tharindu", "sanduni", "chamara", "dilini", "ruwan", "ishara", "suresh", "priya",
        "kavitha", "arun", "meena", "rizwan", "fathima", "nuwan", "hasini", "lakmal", "anoma", "siva"};
    static final int DAY = 24 * 60;
    /** What people write, in the language they would write it in. The first of each three comes from who posted the warning. */
    private static final Map<Type, List<String>> TEXTS = Map.of(
        Type.FLOOD, List.of("The water is up to the first step now", "ජලය තවමත් වැඩි වෙනවා", "வீதியில் முழங்கால் அளவு தண்ணீர்"),
        Type.LANDSLIDE, List.of("පස් තවමත් කඩා වැටෙනවා", "The lower road is covered too", "மேல் பக்கமும் மண் சரிகிறது"),
        Type.ROAD, List.of("Buses are turning back here", "යතුරුපැදි පමණක් යන්න පුළුවන්", "மாற்று வீதி திறந்துள்ளது"),
        Type.ACCIDENT, List.of("පොලිසිය දැන් මෙතන", "One lane is open", "வாகனங்கள் மெதுவாகச் செல்கின்றன"),
        Type.TREE, List.of("மின்கம்பி மீது மரம் விழுந்துள்ளது", "People are cutting it now", "පාරෙන් භාගයක් වැහිලා"),
        Type.BUILDING, List.of("The wall fell on the pavement", "වහලයේ කොටසක් ගැලවිලා", "அருகில் நிற்க வேண்டாம்"),
        Type.POWER, List.of("මුළු පාරටම විදුලිය නැහැ", "It went off after the thunder", "இங்கும் மின்சாரம் இல்லை"));

    final List<Person> people = new ArrayList<>();
    final List<Story> stories = new ArrayList<>();
    private final Random random = new Random(117);
    private final AreaFinder areas;
    private final List<Town> towns = new ArrayList<>();
    private final Map<String, List<Person>> byDistrict = new TreeMap<>();

    SampleWorld(AreaFinder areas) {
        this.areas = areas;
        for (String line : lines()) {
            String[] c = line.split(",");
            Spot spot = new Spot(Double.parseDouble(c[1]), Double.parseDouble(c[2]));
            towns.add(new Town(spot, areas.at(spot.latitude(), spot.longitude()).get(0).substring(0, 5)));
        }
        List<Person> named = famous();
        for (int i = named.size(); i < PEOPLE; i++) {
            Town town = towns.get(i % towns.size());
            Person p = new Person(NAMES[i % NAMES.length] + i + "@example.com", 24 * between(40, 300));
            people.add(p);
            byDistrict.computeIfAbsent(town.district(), d -> new ArrayList<>()).add(p);
        }
        special(named.get(0), named.get(1), named.get(2));
        for (int i = 0; i < 560; i++) ordinary(i);
        stories.sort(Comparator.comparingInt(Story::age).reversed());
    }

    private List<Person> famous() {
        List<Person> all = List.of(new Person(MAIN, 24 * 200), new Person(NEW, 3), new Person(BLOCKED, 24 * 90));
        people.addAll(all);
        return all;
    }

    /** What a demo needs to find, whatever the random part brings. */
    private void special(Person main, Person newcomer, Person blocked) {
        // All around the middle of Kandy.
        Spot middle = new Spot(7.29, 80.63);
        List<Person> kandy = byDistrict.get("LK-21");
        stories.add(new Story(Type.TREE, away(middle, 2950, 0), kandy.get(0), 100, votes(What.SEEN, kandy.subList(1, 5), 10, 12)));
        stories.add(new Story(Type.ROAD, away(middle, 3050, 0), kandy.get(1), 95, votes(What.SEEN, kandy.subList(2, 6), 10, 12)));
        // One confirmation is missing: the main person can give it.
        List<Event> building = new ArrayList<>(votes(What.SEEN, kandy.subList(3, 5), 10, 12));
        building.add(new Event(24, What.COMMENT, kandy.get(2), TEXTS.get(Type.BUILDING).get(0)));
        building.add(new Event(26, What.COMMENT, main, "I walked past, the other side is still standing"));
        building.add(new Event(30, What.COMMENT, kandy.get(5), "Only fools live there"));
        building.add(new Event(32, What.FLAG_COMMENT, kandy.get(4)));
        building.add(new Event(35, What.COMMENT, kandy.get(3), TEXTS.get(Type.BUILDING).get(1)));
        stories.add(new Story(Type.BUILDING, away(middle, 0, 500), kandy.get(2), 50, building));
        // Their own, which nobody has confirmed: it can be deleted. The newcomer's vote on the next one counts like any other.
        stories.add(new Story(Type.FLOOD, away(middle, -400, 300), main, 25, List.of()));
        stories.add(new Story(Type.POWER, away(middle, 200, -900), kandy.get(3), 40, List.of(new Event(15, What.SEEN, newcomer), new Event(20, What.SEEN, kandy.get(4)))));
        // In the overlap of Kalmunai and Kalmunai North, so it belongs to both.
        List<Person> ampara = byDistrict.get("LK-52");
        stories.add(new Story(Type.FLOOD, overlap(), ampara.get(0), 80, votes(What.SEEN, ampara.subList(1, 5), 5, 15)));
        for (int i = 0; i < 3; i++)
            stories.add(new Story(Type.values()[i], away(middle, 1500, 700 * i), blocked, (6 + 3 * i) * DAY, List.of(new Event(20, What.FLAG, kandy.get(i)), new Event(45, What.HIDE, null))));
    }

    private void ordinary(int i) {
        Town town = towns.get(i % towns.size());
        // Shifts by one each round, so a town gets other types than its neighbours in the list and than last time.
        Type type = Type.values()[(i + i / towns.size()) % Type.values().length];
        if (type == Type.LANDSLIDE && !HILLS.contains(town.district())) type = Type.POWER;
        int life = type == Type.ACCIDENT || type == Type.POWER ? 180 : 360;
        List<Person> people = new ArrayList<>(byDistrict.get(town.district()));
        Collections.shuffle(people, random);
        boolean over = i % 9 >= 5, flagged = i % 11 == 3;
        List<Event> events = new ArrayList<>();
        int age;
        if (i % 19 == 7) {           // hidden by the admin, kept for 30 days
            events.add(new Event(between(5, 20), What.FLAG, people.get(1)));
            events.add(new Event(between(25, 90), What.HIDE, null));
            age = between(2 * 60, 27 * DAY);
        } else if (i % 13 == 5) {    // disputed: it ends within the hour
            events.addAll(votes(What.SEEN, people.subList(1, 1 + i % 2), 3, 2));
            events.addAll(votes(What.NOT_TRUE, people.subList(3, 6 + i % 2), 8, 7));
            age = last(events) + (over ? between(65, 5 * DAY) : between(2, 40));
        } else if (i % 13 == 9) {    // cleared by three people, or by the poster when nobody confirmed it
            if (i % 2 == 0) {
                events.addAll(votes(What.SEEN, people.subList(1, 4), 5, 12));
                events.addAll(votes(What.CLEARED, people.subList(4, 7), 60, 8));
            } else {
                events.add(new Event(between(10, 90), What.CLEARED, people.get(0)));
            }
            age = last(events) + (over ? between(65, 20 * 60) : between(2, 55));
        } else {                     // a third waits for confirmations, the others have them
            int seen = i % 3 == 0 ? i % 2 : between(3, 6);
            events.addAll(votes(What.SEEN, people.subList(1, 1 + seen), between(3, 15), between(4, 20)));
            age = last(events) + (over ? life + between(5, 20 * 60) : between(2, life - 30));
        }
        talk(i, type, people, events, age);
        if (flagged && i % 19 != 7) events.add(0, new Event(2, What.FLAG, people.get(7)));
        Spot spot = spot(town.spot(), type, 2000);
        List<Person> mayPost = people.stream().filter(p -> events.stream().noneMatch(e -> p.equals(e.who()) && !p.equals(people.get(0))) && maySend(p, age)).toList();
        if (mayPost.isEmpty()) return;
        Person poster = mayPost.contains(people.get(0)) ? people.get(0) : mayPost.get(0);
        events.replaceAll(e -> people.get(0).equals(e.who()) ? new Event(e.minute(), e.what(), poster, e.text()) : e);
        stories.add(new Story(type, spot, poster, age, List.copyOf(events)));
    }

    /** Comments on every third one, after the last vote and before now. Only by the poster and by who voted, so nobody else is kept from posting. */
    private static void talk(int i, Type type, List<Person> people, List<Event> events, int age) {
        int start = last(events) + 1;
        boolean closed = events.stream().anyMatch(e -> e.what() == What.CLEARED || e.what() == What.HIDE);
        if (i % 3 != 1 || closed || age < start + 3) return;
        List<Person> voters = events.stream().map(Event::who).filter(p -> !p.equals(people.get(0))).toList();
        events.add(new Event(start, What.COMMENT, people.get(0), TEXTS.get(type).get(0)));
        for (int n = 1; n < 3 && n <= voters.size(); n++) events.add(new Event(start + n, What.COMMENT, voters.get(n - 1), TEXTS.get(type).get(n)));
    }

    /** As on the site: ten minutes between two posts, and three in a day. */
    private boolean maySend(Person p, int age) {
        List<Integer> others = stories.stream().filter(s -> s.poster().equals(p)).map(Story::age).toList();
        return others.stream().noneMatch(a -> Math.abs(a - age) <= 10) && others.stream().filter(a -> Math.abs(a - age) <= DAY).count() < 2;
    }

    /** On land, and never where the site would ask "Is it this one?". */
    private Spot spot(Spot around, Type type, int metres) {
        for (int tries = 0; tries < 500; tries++) {
            Spot s = away(around, between(-metres, metres), between(-metres, metres));
            if (areas.covers(s.latitude(), s.longitude())
                && stories.stream().noneMatch(o -> o.type() == type && metres(o.spot(), s) <= 1100)) return s;
        }
        throw new IllegalStateException("No free spot near " + around);
    }

    private Spot overlap() {
        return IntStream.range(0, 40_000).mapToObj(i -> new Spot(7.3 + i / 200 * 0.001, 81.7 + i % 200 * 0.001))
            .filter(s -> areas.at(s.latitude(), s.longitude()).size() == 2).findFirst().orElseThrow();
    }

    private static List<Event> votes(What vote, List<Person> people, int first, int gap) {
        return IntStream.range(0, people.size()).mapToObj(i -> new Event(first + i * gap, vote, people.get(i))).toList();
    }

    private static int last(List<Event> events) {
        return events.stream().mapToInt(Event::minute).max().orElse(0);
    }

    static Spot away(Spot from, double north, double east) {
        return new Spot(from.latitude() + north / 111_195, from.longitude() + east / (111_195 * Math.cos(Math.toRadians(from.latitude()))));
    }

    /** The same sum as metres() in report_rules. */
    static double metres(Spot a, Spot b) {
        double degree = 111_195, up = (b.latitude() - a.latitude()) * degree;
        double across = (b.longitude() - a.longitude()) * degree * Math.cos(Math.toRadians((a.latitude() + b.latitude()) / 2));
        return Math.hypot(up, across);
    }

    private int between(int from, int to) {
        return from + random.nextInt(to - from + 1);
    }

    private static List<String> lines() {
        try (InputStream file = SampleWorld.class.getResourceAsStream("/sample-towns.csv")) {
            return new String(file.readAllBytes(), StandardCharsets.UTF_8).lines().skip(1).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
