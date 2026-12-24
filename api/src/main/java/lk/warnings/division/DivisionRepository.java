package lk.warnings.division;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
class DivisionRepository {
    private final JdbcClient jdbc;

    DivisionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<Division> findAll() {
        return jdbc.sql("SELECT code, district_code, name_en, name_si, name_ta FROM division ORDER BY code")
            .query(Division.class).list();
    }
}
