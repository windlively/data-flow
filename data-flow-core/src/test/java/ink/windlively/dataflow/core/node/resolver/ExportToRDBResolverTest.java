package ink.windlively.dataflow.core.node.resolver;

import ink.windlively.dataflow.core.ConfigurationResolveException;
import ink.windlively.dataflow.core.SpringELExpressionService;
import ink.windlively.dataflow.core.TransferEntity;
import ink.windlively.dataflow.datasource.DynamicDataSource;
import ink.windlively.dataflow.datasource.dao.DefaultCommonJdbcDao;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

class ExportToRDBResolverTest {

    private final SpringELExpressionService expressions = mock(SpringELExpressionService.class);

    private JdbcTemplate jdbc;

    private ExportToRDBResolver resolver;

    @BeforeEach
    void setUp() {
        JdbcDataSource h2 = new JdbcDataSource();
        h2.setURL("jdbc:h2:mem:upsert_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(h2);
        jdbc.execute("CREATE SCHEMA IF NOT EXISTS s");
        jdbc.execute("CREATE TABLE s.t (id INT PRIMARY KEY, name VARCHAR(64))");
        resolver = new ExportToRDBResolver(expressions,
                new DefaultCommonJdbcDao(new DynamicDataSource(h2)));
    }

    private static Map<String, Object> config() {
        Map<String, Object> config = new HashMap<>();
        config.put("method", "upsert");
        config.put("target_schema", "s");
        config.put("target_table", "t");
        return config;
    }

    private static Map<String, Object> row(int id, String name) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", id);
        data.put("name", name);
        return data;
    }

    private static TransferEntity transfer(Map<String, Object> data) {
        return new TransferEntity(null, null, "s", "t", "insert", data);
    }

    private void resolve(Map<String, Object> config, Map<String, Object> data) {
        resolver.resolve(null, null, transfer(data), config, Map.of());
    }

    @Test
    void nativeUpsertUpdatesExistingRow() {
        Map<String, Object> config = config();
        config.put("upsert_strategy", "native");
        config.put("conflict_fields", List.of("id"));
        config.put("insert", Map.of());

        resolve(config, row(1, "first"));
        resolve(config, row(1, "second"));

        assertEquals("second", jdbc.queryForObject("SELECT name FROM s.t WHERE id = 1", String.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM s.t", Integer.class));
    }

    @Test
    void nativeUpsertInfersStrategyFromConflictFields() {
        Map<String, Object> config = config();
        config.put("conflict_fields", List.of("id"));
        config.put("insert", Map.of());

        resolve(config, row(2, "inferred"));

        assertEquals("inferred", jdbc.queryForObject("SELECT name FROM s.t WHERE id = 2", String.class));
    }

    @Test
    void findThenWriteInsertsAndUpdates() {
        Map<String, Object> config = config();
        config.put("find_original", Map.of("match_fields", List.of("id")));
        config.put("insert", Map.of());
        config.put("update", Map.of("match_fields", List.of("id")));

        resolve(config, row(3, "created"));
        resolve(config, row(3, "changed"));

        assertEquals("changed", jdbc.queryForObject("SELECT name FROM s.t WHERE id = 3", String.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM s.t", Integer.class));
    }

    @Test
    void findThenWriteWrapsWritesInTransaction() {
        Map<String, Object> config = config();
        config.put("transactional", true);
        config.put("find_original", Map.of("match_fields", List.of("id")));
        config.put("insert", Map.of());
        config.put("update", Map.of("match_fields", List.of("id")));

        resolve(config, row(4, "created"));
        resolve(config, row(4, "changed"));

        assertEquals("changed", jdbc.queryForObject("SELECT name FROM s.t WHERE id = 4", String.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM s.t", Integer.class));
    }

    @Test
    void nativeRequiresConflictFields() {
        Map<String, Object> config = config();
        config.put("upsert_strategy", "native");
        config.put("insert", Map.of());

        assertThrows(ConfigurationResolveException.class, () -> resolve(config, row(5, "x")));
    }

    @Test
    void nativeRejectsCustomInsertSql() {
        Map<String, Object> config = config();
        config.put("upsert_strategy", "native");
        config.put("conflict_fields", List.of("id"));
        config.put("insert", Map.of("sql", "INSERT INTO s.t VALUES (1)"));

        assertThrows(ConfigurationResolveException.class, () -> resolve(config, row(6, "x")));
    }

    @Test
    void findThenWriteRequiresFindConfig() {
        Map<String, Object> config = config();
        config.put("insert", Map.of());

        assertThrows(ConfigurationResolveException.class, () -> resolve(config, row(7, "x")));
    }

    @Test
    void rejectsUnknownStrategy() {
        Map<String, Object> config = config();
        config.put("upsert_strategy", "replace");

        assertThrows(ConfigurationResolveException.class, () -> resolve(config, row(8, "x")));
    }
}
