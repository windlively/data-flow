package ink.windlively.dataflow.util;

import ink.windlively.dataflow.core.ConfigurationResolveException;
import org.springframework.lang.Nullable;
import org.springframework.util.Assert;

import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** 默认 JDBC 执行使用占位符。保留 gen*SQL 接口供旧版自定义 DAO 使用。 */
public class SQLGenerator {
    private static final Pattern IDENTIFIER = Pattern.compile("[\\p{L}_][\\p{L}\\p{N}_$]*");

    private static String column(String name) {
        Assert.isTrue(IDENTIFIER.matcher(name).matches(), "Invalid column name: " + name);
        return name;
    }

    private static String value(Object value, @Nullable List<Object> parameters) {
        if (parameters == null) return GeneralTools.javaValToSqlVal(value);
        parameters.add(value);
        return "?";
    }

    private static Map<String, String> fields(Map<String, Object> data, @Nullable Map<String, String> custom,
                                               @Nullable List<Object> parameters) {
        Assert.notEmpty(data, "No data supplied");
        Map<String, String> result = new LinkedHashMap<>();
        data.forEach((name, item) -> {
            if (item != null && (custom == null || !custom.containsKey(name))) {
                result.put(column(name), value(item, parameters));
            }
        });
        // custom_fields 是受信配置中的 SQL 表达式，例如 NOW()。
        if (custom != null) custom.forEach((name, expression) -> result.put(column(name), expression));
        Assert.notEmpty(result, "No non-null values to write");
        return result;
    }

    private static String where(List<String> matchFields, Map<String, Object> data,
                                @Nullable List<Object> parameters) {
        Assert.notEmpty(matchFields, "Missing match_fields");
        return matchFields.stream().map(name -> column(name) + "=" +
                value(Objects.requireNonNull(data.get(name), "Missing match field: " + name), parameters))
                .collect(Collectors.joining(" AND "));
    }

    public static String genInsertSQL(Map<String, Object> data, Map<String, String> custom, String schema, String table) {
        return genInsertSQL(data, custom, schema, table, null);
    }

    public static String genInsertSQL(Map<String, Object> data, Map<String, String> custom, String schema, String table,
                                      @Nullable List<Object> parameters) {
        var values = fields(data, custom, parameters);
        return "INSERT INTO " + schema + "." + table + " (" + String.join(",", values.keySet())
                + ") VALUES (" + String.join(",", values.values()) + ")";
    }

    public static String genUpdateSQL(Map<String, Object> data, Map<String, String> custom, List<String> matchFields,
                                      String schema, String table) {
        return genUpdateSQL(data, custom, matchFields, schema, table, null);
    }

    public static String genUpdateSQL(Map<String, Object> data, Map<String, String> custom, List<String> matchFields,
                                      String schema, String table, @Nullable List<Object> parameters) {
        var assignments = fields(data, custom, parameters).entrySet().stream()
                .map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining(","));
        return "UPDATE " + schema + "." + table + " SET " + assignments + " WHERE " + where(matchFields, data, parameters);
    }

    /**
     * 生成依赖唯一索引的原生 upsert 语句
     *
     * @param conflictFields 唯一索引包含的列, 必须存在于数据中
     */
    public static String genUpsertSQL(JdbcDialect dialect, Map<String, Object> data, Map<String, String> custom,
                                      List<String> conflictFields, String schema, String table,
                                      @Nullable List<Object> parameters) {
        Assert.notEmpty(conflictFields, "Missing conflict_fields for native upsert");
        List<String> keys = conflictFields.stream().distinct().map(SQLGenerator::column).toList();
        var values = fields(data, custom, parameters);
        for (String key : keys) {
            Assert.isTrue(values.containsKey(key), "Missing conflict field: " + key);
        }
        String columns = String.join(",", values.keySet());
        String placeholders = String.join(",", values.values());
        return switch (dialect) {
            case MYSQL -> "INSERT INTO " + schema + "." + table + " (" + columns + ") VALUES (" + placeholders + ")"
                    + " ON DUPLICATE KEY UPDATE " + assignments(values, keys, true);
            case POSTGRESQL -> "INSERT INTO " + schema + "." + table + " (" + columns + ") VALUES (" + placeholders + ")"
                    + " ON CONFLICT (" + String.join(",", keys) + ") DO UPDATE SET "
                    + assignments(values, keys, false);
            case H2 -> "MERGE INTO " + schema + "." + table + " (" + columns + ") KEY (" + String.join(",", keys) + ")"
                    + " VALUES (" + placeholders + ")";
            default -> throw new ConfigurationResolveException(
                    "native upsert is not supported for dialect " + dialect);
        };
    }

    private static String assignments(Map<String, String> values, List<String> conflictFields, boolean mysql) {
        String result = values.keySet().stream()
                .filter(column -> !conflictFields.contains(column))
                .map(column -> mysql ? column + "=VALUES(" + column + ")" : column + "=EXCLUDED." + column)
                .collect(Collectors.joining(","));
        if (result.isEmpty()) {
            throw new ConfigurationResolveException(
                    "native upsert requires at least one non-conflict field to update");
        }
        return result;
    }

    public static String genDeleteSQL(Map<String, Object> data, List<String> matchFields, String schema, String table) {
        return "DELETE FROM " + schema + "." + table + " WHERE " + where(matchFields, data, null);
    }

    public static String genSelectSQL(Map<String, Object> data, List<String> selectFields, List<String> matchFields,
                                      String schema, String table) {
        return genSelectSQL(data, selectFields, matchFields, schema, table, null);
    }

    public static String genSelectSQL(Map<String, Object> data, List<String> selectFields, List<String> matchFields,
                                      String schema, String table, @Nullable List<Object> parameters) {
        String projection = selectFields == null || selectFields.isEmpty() ? "*" : String.join(",", selectFields);
        return "SELECT " + projection + " FROM " + schema + "." + table + " WHERE " + where(matchFields, data, parameters);
    }
}
