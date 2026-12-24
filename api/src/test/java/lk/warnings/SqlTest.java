package lk.warnings;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** SQL injection needs a query built from a visitor's text. So a query may only be fixed text and CONSTANTS; values go in as parameters. */
class SqlTest {
    private static final Pattern TEXT = Pattern.compile("\"\"\".*?\"\"\"|\"(?:\\\\.|[^\"\\\\\n])*\"", Pattern.DOTALL);
    private static final Pattern QUERY = Pattern.compile("\\.sql\\(([^;]{0,80})");
    private static final Pattern FIXED = Pattern.compile("[\\sA-Z_+]*\\).*", Pattern.DOTALL);

    private static List<String> joined(String source) {
        List<String> bad = new ArrayList<>();
        Matcher query = QUERY.matcher(TEXT.matcher(source).replaceAll(""));
        while (query.find()) if (!FIXED.matcher(query.group(1)).matches()) bad.add(query.group());
        return bad;
    }

    @Test void no_query_is_built_from_joined_text() throws Exception {
        int queries = 0;
        try (var files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                String source = Files.readString(file);
                assertEquals(List.of(), joined(source), file.toString());
                assertFalse(source.matches("(?s).*\\b(JdbcTemplate|createStatement|prepareStatement)\\b.*"), file + ": use JdbcClient, which this test can check");
                queries += source.split("\\.sql\\(", -1).length - 1;
            }
        }
        assertTrue(queries > 10, "Found only " + queries + " queries, so this test looks in the wrong place");
    }

    @Test void the_check_itself_works() {
        assertEquals(0, joined("jdbc.sql(SELECT + \"WHERE id = ?\").param(id)").size());
        assertEquals(0, joined("jdbc.sql(\"\"\"\n SELECT 1 + ? \"\"\").param(name)").size());
        assertEquals(1, joined("jdbc.sql(\"SELECT 1 WHERE name = '\" + name + \"'\").query()").size());
        assertEquals(1, joined("jdbc.sql(\"SELECT %s\".formatted(name)).query()").size());
        assertEquals(1, joined("jdbc.sql(query).query()").size());
    }
}
