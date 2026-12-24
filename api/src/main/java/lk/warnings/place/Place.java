package lk.warnings.place;

import java.util.List;

/** A saved place. The spot is rounded to about 1 km; the areas were worked out from the exact one. */
record Place(long id, String name, double latitude, double longitude, String reach, List<String> areas) {
    /** The reach that means the whole area. The others are a number of kilometres. */
    static final String AREA = "AREA";
}
