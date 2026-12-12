package ink.windlively.dataflow.core.node.resolver;

import ink.windlively.dataflow.core.ConfigurationResolveException;
import ink.windlively.dataflow.core.SourceEntity;
import ink.windlively.dataflow.core.SpringELExpressionService;
import ink.windlively.dataflow.core.TransferEntity;
import ink.windlively.dataflow.datasource.DynamicDataSource;
import ink.windlively.dataflow.datasource.dao.CommonJdbcDao;
import ink.windlively.dataflow.datasource.dao.ParameterizedJdbcDao;
import ink.windlively.dataflow.util.JdbcDialect;
import ink.windlively.dataflow.util.SQLGenerator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** 将节点输出写入关系型数据库。 */
@Slf4j
public class ExportToRDBResolver extends DefaultConfigurationResolver {

    private static final String STRATEGY_NATIVE = "native";

    private static final String STRATEGY_FIND_THEN_WRITE = "find_then_write";

    private final CommonJdbcDao dao;

    private final ConcurrentMap<DataSource, JdbcDialect> dialects = new ConcurrentHashMap<>();

    private volatile TransactionTemplate transactionTemplate;

    private volatile DynamicDataSource transactionDataSource;

    public ExportToRDBResolver(SpringELExpressionService expressionService, CommonJdbcDao dao) {
        super(expressionService);
        this.dao = dao;
    }

    @Override
    public String getName() {
        return "export_to_rdb";
    }

    @Override
    @SuppressWarnings("unchecked")
    public void resolve(SourceEntity source, TransferEntity input, TransferEntity target, Object config, Map<String, Object> rootData) {
        if (config == null) return;
        checkConfigType(config, Map.class, "Map<String,Object>");
        var options = (Map<String, Object>) config;
        String method = text(options, "method", "upsert");
        String pool = text(options, "target_data_source", "master");
        String schema = (String) options.get("target_schema");
        String table = (String) options.get("target_table");
        boolean sqlLog = Boolean.TRUE.equals(options.get("sql_log"));
        Map<String, Object> data = options.get("data") instanceof String expression
                ? Objects.requireNonNull(expressionService.executeExpression(expression, Map.class)) : target.getData();

        switch (method) {
            case "insert" -> writeInsert(options, data, pool, schema, table, sqlLog);
            case "upsert" -> {
                String strategy = upsertStrategy(options);
                if (STRATEGY_NATIVE.equals(strategy)) writeNative(options, data, pool, schema, table, sqlLog);
                else writeFindThenWrite(options, data, pool, schema, table, sqlLog);
            }
            default -> throw new ConfigurationResolveException("Unknown export method: " + method);
        }
    }

    private void writeInsert(Map<String, Object> options, Map<String, Object> data, String pool,
                             String schema, String table, boolean sqlLog) {
        var write = asMap(options.get("insert"), "insert");
        List<Object> args = parameterList();
        String sql = writeSql(write, data, false, schema, table, args);
        onDataSource(pool, () -> {
            execute(sql, args, false, sqlLog);
            return null;
        });
    }

    private void writeNative(Map<String, Object> options, Map<String, Object> data, String pool,
                             String schema, String table, boolean sqlLog) {
        var insert = asMap(options.get("insert"), "insert");
        if (insert.get("sql") instanceof String) {
            throw new ConfigurationResolveException(
                    "native upsert does not support insert.sql, remove it or use upsert_strategy find_then_write");
        }
        List<String> conflictFields = conflictFields(options);
        List<Object> args = parameterList();
        String sql = SQLGenerator.genUpsertSQL(dialect(pool), data, customFields(insert),
                conflictFields, schema, table, args);
        onDataSource(pool, () -> {
            execute(sql, args, false, sqlLog);
            return null;
        });
    }

    private void writeFindThenWrite(Map<String, Object> options, Map<String, Object> data, String pool,
                                    String schema, String table, boolean sqlLog) {
        var find = asMap(options.get("find_original"), "find_original");
        boolean transactional = Boolean.TRUE.equals(options.get("transactional"));
        Runnable write = () -> {
            boolean exists = exists(find, data, pool, schema, table, transactional);
            var writeConfig = asMap(options.get(exists ? "update" : "insert"), exists ? "update" : "insert");
            List<Object> args = parameterList();
            String sql = writeSql(writeConfig, data, exists, schema, table, args);
            execute(sql, args, exists, sqlLog);
        };
        onDataSource(pool, () -> {
            if (transactional) transactionTemplate().executeWithoutResult(status -> write.run());
            else write.run();
            return null;
        });
    }

    private void execute(String sql, List<Object> args, boolean update, boolean sqlLog) {
        if (sqlLog) log.info("Writing data using {}", sql);
        if (dao instanceof ParameterizedJdbcDao jdbc && !args.isEmpty()) jdbc.execute(sql, args);
        else if (update) dao.update(sql);
        else dao.insert(sql);
    }

    private <T> T onDataSource(String pool, java.util.function.Supplier<T> action) {
        String previous = dao.getDataSource() instanceof DynamicDataSource dynamic ? dynamic.getLookupKey() : "master";
        dao.setDataSource(pool);
        try {
            return action.get();
        } finally {
            dao.setDataSource(previous);
        }
    }

    private TransactionTemplate transactionTemplate() {
        if (!(dao.getDataSource() instanceof DynamicDataSource dynamic)) {
            throw new ConfigurationResolveException("transactional upsert requires a DynamicDataSource");
        }
        TransactionTemplate current = transactionTemplate;
        if (current == null || transactionDataSource != dynamic) {
            synchronized (this) {
                if (transactionTemplate == null || transactionDataSource != dynamic) {
                    transactionTemplate = new TransactionTemplate(new DataSourceTransactionManager(dynamic));
                    transactionDataSource = dynamic;
                }
                current = transactionTemplate;
            }
        }
        return current;
    }

    private JdbcDialect dialect(String pool) {
        Object source = dao.getDataSource();
        if (!(source instanceof DataSource dataSource)) {
            throw new ConfigurationResolveException("native upsert requires a DataSource-backed dao");
        }
        DataSource target = source instanceof DynamicDataSource dynamic ? targetDataSource(dynamic, pool) : dataSource;
        return dialects.computeIfAbsent(target, JdbcDialect::detect);
    }

    private static DataSource targetDataSource(DynamicDataSource dynamic, String pool) {
        DataSource target = dynamic.getDataSource(pool);
        if (target == null) target = dynamic.getMasterDataSource();
        if (target == null) {
            throw new ConfigurationResolveException("data source '" + pool + "' is not configured");
        }
        return target;
    }

    @SuppressWarnings("unchecked")
    private boolean exists(Map<String, Object> find, Map<String, Object> data, String pool, String schema,
                           String table, boolean lock) {
        if (find.get("sql") instanceof String template) {
            var sql = Objects.requireNonNull(expressionService.executeExpression(template, String.class, true));
            if (lock) log.debug("Custom find_original SQL is executed as-is; add FOR UPDATE manually if needed");
            return dao.select(sql, pool, "map") != null;
        }
        var fields = (List<String>) find.get("match_fields");
        if (dao instanceof ParameterizedJdbcDao jdbc) {
            var args = new ArrayList<>();
            var sql = SQLGenerator.genSelectSQL(data, List.of("1"), fields, schema, table, args);
            if (lock) sql += " FOR UPDATE";
            return jdbc.query(sql, pool, "map", args) != null;
        }
        var sql = SQLGenerator.genSelectSQL(data, null, fields, schema, table);
        if (lock) sql += " FOR UPDATE";
        return dao.select(sql, pool, "map") != null;
    }

    private String writeSql(Map<String, Object> write, Map<String, Object> data, boolean update,
                            String schema, String table, List<Object> args) {
        if (write.get("sql") instanceof String template) {
            return Objects.requireNonNull(expressionService.executeExpression(template, String.class, true));
        }
        if (update) {
            return SQLGenerator.genUpdateSQL(data, customFields(write), matchFields(write), schema, table, args);
        }
        return SQLGenerator.genInsertSQL(data, customFields(write), schema, table, args);
    }

    private List<Object> parameterList() {
        return dao instanceof ParameterizedJdbcDao ? new ArrayList<>() : null;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> customFields(Map<String, Object> write) {
        return write.get("custom_fields") instanceof Map<?, ?> custom ? (Map<String, String>) custom : null;
    }

    @SuppressWarnings("unchecked")
    private static List<String> matchFields(Map<String, Object> write) {
        return (List<String>) write.get("match_fields");
    }

    @SuppressWarnings("unchecked")
    private static List<String> conflictFields(Map<String, Object> options) {
        if (!(options.get("conflict_fields") instanceof List<?> fields) || fields.isEmpty()) {
            throw new ConfigurationResolveException(
                    "conflict_fields is required for native upsert (columns of the unique key)");
        }
        return fields.stream().map(String::valueOf).distinct().toList();
    }

    private static String upsertStrategy(Map<String, Object> options) {
        String strategy = options.get("upsert_strategy") instanceof String value ? value : null;
        if (strategy == null) {
            strategy = options.get("conflict_fields") instanceof List<?> ? STRATEGY_NATIVE : STRATEGY_FIND_THEN_WRITE;
        }
        if (!Set.of(STRATEGY_NATIVE, STRATEGY_FIND_THEN_WRITE).contains(strategy)) {
            throw new ConfigurationResolveException("Unknown upsert_strategy: " + strategy);
        }
        return strategy;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value, String name) {
        if (!(value instanceof Map<?, ?> map)) {
            throw new ConfigurationResolveException("export_to_rdb." + name + " must be an object");
        }
        return (Map<String, Object>) map;
    }

    private static String text(Map<String, Object> options, String key, String defaultValue) {
        Object value = options.get(key);
        return value instanceof String text && !text.isBlank() ? text : defaultValue;
    }
}
