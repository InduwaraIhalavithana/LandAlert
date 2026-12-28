package lk.warnings.place;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Every query about a place also asks whose it is, so another person's place looks the same as one that does not exist. */
@Repository
class PlaceRepository {
    private static final String SELECT = """
        SELECT p.id, p.name, p.latitude, p.longitude, p.reach_km,
          (SELECT LISTAGG(a.division_code, ',') WITHIN GROUP (ORDER BY a.division_code) FROM place_area a WHERE a.place_id = p.id) AS areas,
          (SELECT LISTAGG(o.type_code, ',') WITHIN GROUP (ORDER BY o.type_code) FROM place_type_off o WHERE o.place_id = p.id) AS off
        FROM place p WHERE p.user_id = ?""";

    private final JdbcClient jdbc;

    PlaceRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<Place> all(long user) {
        return jdbc.sql(SELECT + " ORDER BY p.id").param(user).query(PlaceRepository::place).list();
    }

    Optional<Place> find(long user, long id) {
        return jdbc.sql(SELECT + " AND p.id = ?").params(user, id).query(PlaceRepository::place).optional();
    }

    /** Until the caller's transaction ends, nobody else can add a place for this person. False when the account is gone. */
    boolean lock(long user) {
        return jdbc.sql("SELECT id FROM app_user WHERE id = ? FOR UPDATE").param(user).query(Long.class).optional().isPresent();
    }

    int count(long user) {
        return jdbc.sql("SELECT COUNT(*) FROM place WHERE user_id = ?").param(user).query(Integer.class).single();
    }

    long add(long user, String name, BigDecimal latitude, BigDecimal longitude, String reach, List<String> areas) {
        var key = new GeneratedKeyHolder();
        jdbc.sql("INSERT INTO place (user_id, name, latitude, longitude, reach_km) VALUES (?, ?, ?, ?, ?)")
            .params(user, name, latitude, longitude, km(reach)).update(key, "id");
        long id = Objects.requireNonNull(key.getKey()).longValue();
        for (String area : areas) jdbc.sql("INSERT INTO place_area (place_id, division_code) VALUES (?, ?)").params(id, area).update();
        return id;
    }

    boolean change(long user, long id, String name, String reach) {
        return jdbc.sql("UPDATE place SET name = ?, reach_km = ? WHERE id = ? AND user_id = ?").params(name, km(reach), id, user).update() == 1;
    }

    /** Only call it when the place is known to be this person's. */
    void setOff(long id, Set<String> types) {
        jdbc.sql("DELETE FROM place_type_off WHERE place_id = ?").param(id).update();
        for (String type : types) jdbc.sql("INSERT INTO place_type_off (place_id, type_code) VALUES (?, ?)").params(id, type).update();
    }

    boolean delete(long user, long id) {
        return jdbc.sql("DELETE FROM place WHERE id = ? AND user_id = ?").params(id, user).update() == 1;
    }

    private static Integer km(String reach) {
        return reach.equals(Place.AREA) ? null : Integer.valueOf(reach);
    }

    private static Place place(ResultSet row, int number) throws SQLException {
        String km = row.getString("reach_km");
        String off = row.getString("off");
        return new Place(row.getLong("id"), row.getString("name"), row.getDouble("latitude"), row.getDouble("longitude"),
            km == null ? Place.AREA : km, List.of(row.getString("areas").split(",")),
            off == null ? List.of() : List.of(off.split(",")));
    }
}
