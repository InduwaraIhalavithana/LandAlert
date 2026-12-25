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
    /** The people to sign in as for a demo. NEW joined three hours ago, and BLOCKED has three strikes. */
    static final String MAIN = "nimal@example.com", NEW = "newcomer@example.com", BLOCKED = "blocked@example.com";
    static final int PEOPLE = 300;

    enum What { SEEN, NOT_TRUE, CLEARED, FLAG, FAKE, MISTAKE }

    /** An exact spot; what is saved is rounded, as for everyone. {@code reach} empty: the whole area. */
    record Home(String name, Spot spot, Integer reach) {}

    record Person(String email, int hoursOld, List<Home> places) {}

    /** {@code minute}: so long after the post. {@code who} is empty for what the admin does. */
    record Event(int minute, What what, Person who) {}

    /** {@code age}: posted so many minutes before now. */
    record Story(Type type, Spot spot, Person poster, int age, List<Event> events) {}

    private record Town(Spot spot, String district) {}

    private static final Set<String> TAMIL = Set.of("LK-41", "LK-42", "LK-43", "LK-44", "LK-45", "LK-51"),
        HILLS = Set.of("LK-13", "LK-21", "LK-22", "LK-23", "LK-81", "LK-91", "LK-92");
    private static final List<List<String>> PLACE_NAMES = List.of(
        List.of("Home", "Workplace", "Parents' house", "School", "Shop"),
        List.of("නිවස", "සේවා ස්ථානය", "දෙමාපියන්ගේ නිවස", "පාසල", "කඩේ"),
        List.of("வீடு", "பணியிடம்", "பெற்றோர் வீடு", "பாடசாலை", "கடை"));
    private static final String[] NAMES = {"kasun", "nadeesha", "tharindu", "sanduni", "chamara", "dilini", "ruwan", "ishara", "suresh", "priya",
        "kavitha", "arun", "meena", "rizwan", "fathima", "nuwan", "hasini", "lakmal", "anoma", "siva"};
    static final int DAY = 24 * 60;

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
            Person p = new Person(NAMES[i % NAMES.length] + i + "@example.com", 24 * between(40, 300), homes(town));
            people.add(p);
            byDistrict.computeIfAbsent(town.district(), d -> new ArrayList<>()).add(p);
        }
        special(named.get(0), named.get(1), named.get(2));
        for (int i = 0; i < 560; i++) ordinary(i);
        stories.sort(Comparator.comparingInt(Story::age).reversed());
    }

    private List<Person> famous() {
        Spot kandy = new Spot(7.2906, 80.6337);
        List<Home> homes = List.of(new Home("Home", kandy, 3), new Home("Workplace", new Spot(7.2830, 80.6830), 5), new Home("Parents' house", new Spot(7.4675, 80.6234), null));
        List<Person> all = List.of(new Person(MAIN, 24 * 200, homes), new Person(NEW, 3, List.of(new Home("Home", kandy, 5))),
            new Person(BLOCKED, 24 * 90, List.of(new Home("Home", kandy, 10))));
        people.addAll(all);
        return all;
    }

    /** What a demo needs to find, whatever the random part brings. */
    private void special(Person main, Person newcomer, Person blocked) {
        // Distances to a place are measured from what is saved of it, which is rounded.
        Spot home = new Spot(7.29, 80.63);
        List<Person> kandy = byDistrict.get("LK-21");
        stories.add(new Story(Type.TREE, away(home, 2950, 0), kandy.get(0), 100, votes(What.SEEN, kandy.subList(1, 5), 10, 12)));
        stories.add(new Story(Type.ROAD, away(home, 3050, 0), kandy.get(1), 95, votes(What.SEEN, kandy.subList(2, 6), 10, 12)));
        // One confirmation is missing: the main person can give it.
        stories.add(new Story(Type.BUILDING, away(home, 0, 500), kandy.get(2), 50, votes(What.SEEN, kandy.subList(3, 5), 10, 12)));
        // Their own, which nobody has confirmed: it can be deleted. The newcomer's vote on the next one does not count.
        stories.add(new Story(Type.FLOOD, away(home, -400, 300), main, 25, List.of()));
        stories.add(new Story(Type.POWER, away(home, 200, -900), kandy.get(3), 40, List.of(new Event(15, What.SEEN, newcomer), new Event(20, What.SEEN, kandy.get(4)))));
        // In the overlap of Kalmunai and Kalmunai North, so it belongs to both.
        List<Person> ampara = byDistrict.get("LK-52");
        stories.add(new Story(Type.FLOOD, overlap(), ampara.get(0), 80, votes(What.SEEN, ampara.subList(1, 5), 5, 15)));
        for (int i = 0; i < 3; i++)
            stories.add(new Story(Type.values()[i], away(home, 1500, 700 * i), blocked, (6 + 3 * i) * DAY, List.of(new Event(20, What.FLAG, kandy.get(i)), new Event(45, What.FAKE, null))));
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
            // Five fakes in all, by people of different districts, so nobody but BLOCKED comes near three strikes.
            events.add(new Event(between(25, 90), i % 95 == 7 && i < 475 ? What.FAKE : What.MISTAKE, null));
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
        if (flagged && i % 19 != 7) events.add(0, new Event(2, What.FLAG, people.get(7)));
        Spot spot = spot(town.spot(), type, 2000);
        List<Person> mayPost = people.stream().filter(p -> events.stream().noneMatch(e -> p.equals(e.who()) && !p.equals(people.get(0))) && maySend(p, age)).toList();
        if (mayPost.isEmpty()) return;
        Person poster = mayPost.contains(people.get(0)) ? people.get(0) : mayPost.get(0);
        events.replaceAll(e -> people.get(0).equals(e.who()) ? new Event(e.minute(), e.what(), poster) : e);
        stories.add(new Story(type, spot, poster, age, List.copyOf(events)));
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
                && stories.stream().noneMatch(o -> o.type() == type && ReportService.metres(o.spot(), s) <= 1100)) return s;
        }
        throw new IllegalStateException("No free spot near " + around);
    }

    private Spot overlap() {
        return IntStream.range(0, 40_000).mapToObj(i -> new Spot(7.3 + i / 200 * 0.001, 81.7 + i % 200 * 0.001))
            .filter(s -> areas.at(s.latitude(), s.longitude()).size() == 2).findFirst().orElseThrow();
    }

    private List<Home> homes(Town town) {
        int language = random.nextInt(4) == 0 ? 0 : TAMIL.contains(town.district()) ? 2 : 1, first = towns.indexOf(town);
        List<Home> homes = new ArrayList<>();
        for (int n = between(1, 4); n >= 0; n--) {
            // The first one near the own town, the others also in the next towns of the list, which are not far.
            Spot around = towns.get((first + (n == 0 ? 0 : random.nextInt(3))) % towns.size()).spot(), spot = around;
            for (int tries = 0; tries < 50; tries++) {
                Spot s = away(around, between(-2500, 2500), between(-2500, 2500));
                if (areas.covers(s.latitude(), s.longitude())) { spot = s; break; }
            }
            Integer[] reach = {3, 3, 5, 10, null};
            homes.add(new Home(PLACE_NAMES.get(language).get(n), spot, reach[random.nextInt(reach.length)]));
        }
        return homes;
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
