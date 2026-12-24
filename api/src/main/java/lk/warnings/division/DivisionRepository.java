package lk.warnings.division;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
class DivisionRepository {
    private final JdbcClient jdbc;
    private volatile List<Division> all;

    DivisionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Read once and kept: only a migration can change the divisions, and that comes with a restart. */
    List<Division> findAll() {
        List<Division> known = all;
        if (known == null) {
            known = List.copyOf(jdbc.sql("SELECT code, district_code, name_en, name_si, name_ta FROM division ORDER BY code")
                .query(Division.class).list());
            all = known;
        }
        return known;
    }
}
