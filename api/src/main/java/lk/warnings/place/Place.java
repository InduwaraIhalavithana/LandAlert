package lk.warnings.place;

import java.util.List;

/**
 * A saved place. The spot is rounded to about 1 km; the areas were worked out from the exact one.
 * {@code off}: the types of warnings that send no alert for this place.
 */
record Place(long id, String name, double latitude, double longitude, String reach, List<String> areas, List<String> off) {
    /** The reach that means the whole area. The others are a number of kilometres. */
    static final String AREA = "AREA";
    /** The codes of the table report_type. */
    static final String TYPE = "FLOOD|LANDSLIDE|ROAD|ACCIDENT|TREE|BUILDING|POWER";
}
