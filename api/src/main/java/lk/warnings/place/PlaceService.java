package lk.warnings.place;

import lk.warnings.division.AreaFinder;
import lk.warnings.web.Refused;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** A person's saved places. The user's id always comes from the session, never from the request. */
@Service
class PlaceService {
    static final int MAX_PLACES = 5;
    static final int MAX_NAME = 40;
    /** Control characters and invisible ones, some of which turn text around. Sinhala and emoji need the two that join letters. */
    private static final Pattern HIDDEN = Pattern.compile("[\\p{Cc}\\p{Cs}\\p{Zl}\\p{Zp}]|[\\p{Cf}&&[^\\x{200C}\\x{200D}]]");
    private static final Pattern VISIBLE = Pattern.compile("[\\p{L}\\p{N}\\p{P}\\p{S}]");

    private final PlaceRepository places;
    private final AreaFinder areas;

    PlaceService(PlaceRepository places, AreaFinder areas) {
        this.places = places;
        this.areas = areas;
    }

    List<Place> all(long user) {
        return places.all(user);
    }

    /** The areas come from the exact spot, which is then rounded and forgotten. Never log it. */
    @Transactional
    Place add(long user, String rawName, double latitude, double longitude, String reach) {
        String name = clean(rawName);
        List<String> found = areas.at(latitude, longitude);
        if (found.isEmpty()) throw new Refused(HttpStatus.BAD_REQUEST, Refused.Reason.OUTSIDE, "This spot is not in Sri Lanka.");
        if (!places.lock(user)) throw Refused.signedOut();
        if (places.count(user) >= MAX_PLACES)
            throw new Refused(HttpStatus.CONFLICT, Refused.Reason.PLACES_FULL, "You can save up to " + MAX_PLACES + " places. Delete one first.");
        try {
            return find(user, places.add(user, name, round(latitude), round(longitude), reach, found));
        } catch (DuplicateKeyException e) {
            throw nameTaken();
        }
    }

    /** Changes the name, the reach and, when they are given, the types that send no alert. To move a place, delete it and add it again with its exact spot. */
    @Transactional
    Place change(long user, long id, String rawName, String reach, Set<String> off) {
        String name = clean(rawName);
        try {
            if (!places.change(user, id, name, reach)) throw noPlace();
        } catch (DuplicateKeyException e) {
            throw nameTaken();
        }
        if (off != null) places.setOff(id, off);   // the change above has locked the place, and it is this person's
        return find(user, id);
    }

    void delete(long user, long id) {
        if (!places.delete(user, id)) throw noPlace();
    }

    private Place find(long user, long id) {
        return places.find(user, id).orElseThrow(PlaceService::noPlace);
    }

    private static BigDecimal round(double degrees) {
        return BigDecimal.valueOf(degrees).setScale(2, RoundingMode.HALF_UP);
    }

    private static String clean(String raw) {
        String name = Normalizer.normalize(raw, Normalizer.Form.NFC).strip();
        if (name.codePointCount(0, name.length()) > MAX_NAME || HIDDEN.matcher(name).find() || !VISIBLE.matcher(name).find())
            throw new Refused(HttpStatus.BAD_REQUEST, Refused.Reason.BAD_NAME, "Give the place a name of 1 to " + MAX_NAME + " characters.");
        return name;
    }

    private static Refused nameTaken() {
        return new Refused(HttpStatus.CONFLICT, Refused.Reason.NAME_TAKEN, "You already have a place with this name.");
    }

    /** The same for a place that never existed and for one of another person. */
    private static Refused noPlace() {
        return new Refused(HttpStatus.NOT_FOUND, Refused.Reason.NO_PLACE, "You have no such place.");
    }
}
