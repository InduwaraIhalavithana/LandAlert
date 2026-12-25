package lk.warnings.report;

import java.time.Instant;
import java.util.List;

/** A community warning, as anyone may see it. Never who posted it. {@code sample}: made up for a demo, and every page must say so. */
record Report(long id, Type type, double latitude, double longitude, List<String> areas, State state, int confirmations,
              Instant postedAt, Instant lastConfirmedAt, Instant endsAt, boolean sample) {
    /** The same codes as the table report_type, which holds the numbers of each. */
    enum Type { FLOOD, LANDSLIDE, ROAD, ACCIDENT, TREE, BUILDING, POWER }

    enum State { NEW, CONFIRMED, DISPUTED, CLEARED }

    enum Vote { SEEN, NOT_TRUE, CLEARED }

    /** Why the admin hid it. Only FAKE gives the poster a strike. */
    enum HiddenReason { FAKE, MISTAKE }
}
