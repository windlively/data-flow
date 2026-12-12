package ink.windlively.dataflow.util;

import ink.windlively.dataflow.core.ConfigurationResolveException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SQLGeneratorTest {

    private static Map<String, Object> row() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", 1);
        data.put("name", "order");
        return data;
    }

    @Test
    void generatesMysqlNativeUpsert() {
        List<Object> args = new ArrayList<>();
        String sql = SQLGenerator.genUpsertSQL(JdbcDialect.MYSQL, row(), null, List.of("id"), "s", "t", args);
        assertEquals("INSERT INTO s.t (id,name) VALUES (?,?)"
                + " ON DUPLICATE KEY UPDATE name=VALUES(name)", sql);
        assertEquals(List.of(1, "order"), args);
    }

    @Test
    void generatesPostgresNativeUpsert() {
        String sql = SQLGenerator.genUpsertSQL(JdbcDialect.POSTGRESQL, row(), null, List.of("id"), "s", "t",
                new ArrayList<>());
        assertEquals("INSERT INTO s.t (id,name) VALUES (?,?)"
                + " ON CONFLICT (id) DO UPDATE SET name=EXCLUDED.name", sql);
    }

    @Test
    void generatesH2NativeUpsert() {
        String sql = SQLGenerator.genUpsertSQL(JdbcDialect.H2, row(), null, List.of("id"), "s", "t",
                new ArrayList<>());
        assertEquals("MERGE INTO s.t (id,name) KEY (id) VALUES (?,?)", sql);
    }

    @Test
    void rendersCustomFieldExpressionsVerbatim() {
        String sql = SQLGenerator.genUpsertSQL(JdbcDialect.MYSQL, row(), Map.of("updated_at", "NOW()"),
                List.of("id"), "s", "t", new ArrayList<>());
        assertTrue(sql.contains("id,name,updated_at"));
        assertTrue(sql.contains("NOW()"));
        assertTrue(sql.contains("updated_at=VALUES(updated_at)"));
    }

    @Test
    void rejectsMissingConflictField() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> SQLGenerator.genUpsertSQL(JdbcDialect.MYSQL, row(), null, List.of("missing"), "s", "t",
                        new ArrayList<>()));
        assertTrue(error.getMessage().contains("Missing conflict field"));
    }

    @Test
    void rejectsUpsertWithoutNonConflictFields() {
        Map<String, Object> data = Map.of("id", 1);
        assertThrows(ConfigurationResolveException.class,
                () -> SQLGenerator.genUpsertSQL(JdbcDialect.MYSQL, data, null, List.of("id"), "s", "t",
                        new ArrayList<>()));
    }

    @Test
    void rejectsUnsupportedDialect() {
        assertThrows(ConfigurationResolveException.class,
                () -> SQLGenerator.genUpsertSQL(JdbcDialect.UNSUPPORTED, row(), null, List.of("id"), "s", "t",
                        new ArrayList<>()));
    }

    @Test
    void escapesValuesWithoutParameterList() {
        String sql = SQLGenerator.genUpsertSQL(JdbcDialect.MYSQL, row(), null, List.of("id"), "s", "t", null);
        assertTrue(sql.contains("VALUES (1,'order')"));
        assertTrue(!sql.contains("?"));
    }
}
