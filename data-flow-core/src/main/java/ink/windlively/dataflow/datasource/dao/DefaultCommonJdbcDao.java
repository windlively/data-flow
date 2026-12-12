package ink.windlively.dataflow.datasource.dao;

import ink.windlively.dataflow.datasource.DynamicDataSource;
import ink.windlively.dataflow.util.GeneralTools;
import lombok.extern.slf4j.Slf4j;
import org.springframework.lang.NonNull;
import org.springframework.lang.Nullable;
import org.springframework.util.Assert;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.ReflectionUtils;

import javax.sql.DataSource;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.sql.*;
import java.util.*;

import static org.springframework.util.ReflectionUtils.findMethod;
import static org.springframework.util.ReflectionUtils.invokeMethod;

@Slf4j
public class DefaultCommonJdbcDao implements ParameterizedJdbcDao {

    private final DynamicDataSource dynamicDataSource;
    private final JdbcTemplate jdbc;

    public DefaultCommonJdbcDao(DynamicDataSource dynamicDataSource) {
        this.dynamicDataSource = dynamicDataSource;
        this.jdbc = new JdbcTemplate(dynamicDataSource);
    }

    @Override
    public void setDataSource(Object dataSource) {
        Assert.isTrue(dataSource instanceof String, "please provide data source name");
        dynamicDataSource.changeLookupKey((String) dataSource);
    }

    @Override
    public DataSource getDataSource() {
        return dynamicDataSource;
    }

    @Override
    @NonNull
    public List<Map<String, Object>> select(@NonNull String sql) {
        return jdbc.queryForList(sql);
    }

    @Override
    public Object query(String sql, String dataSource, String resultType, List<Object> parameters) {
        String previous = dynamicDataSource.getLookupKey();
        try {
            if (dataSource != null && !dataSource.isBlank()) dynamicDataSource.changeLookupKey(dataSource);
            var rows = jdbc.queryForList(sql, parameters.toArray());
            return switch (resultType) {
                case "list" -> rows;
                case "object", "map" -> singleResult(rows);
                default -> throw new IllegalArgumentException("Unsupported result type: " + resultType);
            };
        } finally {
            dynamicDataSource.changeLookupKey(previous);
        }
    }

    private static <T> T singleResult(List<T> rows) {
        if (rows.size() > 1) throw new IllegalStateException("Expected one row, got " + rows.size());
        return rows.isEmpty() ? null : rows.getFirst();
    }

    @Override
    @NonNull
    public <R> List<R> select(String sql, Class<R> clazz, boolean nameMapping) {
        try (
                Connection connection = dynamicDataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet resultSet = statement.executeQuery(sql);
        ) {
            List<R> list = new ArrayList<>();
            ResultSetMetaData metaData = resultSet.getMetaData();
            Map<Integer, Method> methodCache = new HashMap<>(metaData.getColumnCount());
            for (int i = 1; i <= metaData.getColumnCount(); i++) {
                String fieldName = metaData.getColumnLabel(i);
                if (nameMapping) fieldName = GeneralTools.upCaseToCamelCase(fieldName, false);
                String methodName = GeneralTools.genSetterMethodName(fieldName);
                Method method = Objects.requireNonNull(
                        findMethod(clazz, methodName, (Class<?>) null),
                        "class " + clazz.getName() + " could not found method " + methodName
                );
                methodCache.put(i, method);
            }
            Constructor<R> constructor = clazz.getConstructor();
            while (resultSet.next()) {
                R r = constructor.newInstance();
                for (int i = 1; i <= metaData.getColumnCount(); i++) {
                    Method method = methodCache.get(i);
                    ReflectionUtils.invokeMethod(method, r, GeneralTools.conversionService().convert(resultSet.getObject(i), method.getParameterTypes()[0]));
                }
                list.add(r);
            }
            return list;
        } catch (SQLException | NoSuchMethodException | InstantiationException | IllegalAccessException | InvocationTargetException ex) {
            throw new IllegalStateException("exception in execute sql [" + sql + "], message: " + ex.getMessage(), ex);
        }
    }

    @NonNull
    @Override
    public <R> List<R> select(String sql, Class<R> clazz) {
        return select(sql, clazz, false);
    }

    @Override
    public Map<String, Object> selectOne(@NonNull String sql) {
        return singleResult(select(sql));
    }

    @Override
    public <R> R selectOne(String sql, Class<R> clazz, boolean nameMapping) {
        return singleResult(select(sql, clazz, nameMapping));
    }

    @Override
    public int execute(String sql, List<Object> parameters) {
        return jdbc.update(sql, parameters.toArray());
    }

    @Override
    public int update(String sql) {
        return jdbc.update(sql);
    }

    @Override
    public int delete(String sql) {
        return update(sql);
    }

    @Override
    public int insert(String sql) {
        return update(sql);
    }

    @Override
    public Object select(@NonNull String sql, @Nullable Object dataSource, @NonNull String resultType) {
        String previous = dynamicDataSource.getLookupKey();
        if(dataSource == null || dataSource instanceof String name && name.isBlank())
            return select(sql, resultType);
        try {
            Assert.isTrue(dataSource instanceof String, "param 'dataSource' must be string");
            dynamicDataSource.changeLookupKey((String) dataSource);
            return select(sql, resultType);
        } finally {
            dynamicDataSource.changeLookupKey(previous);
        }
    }

    @Override
    public Object select(@NonNull String sql, @NonNull String resultType) {
        switch (resultType) {
            case "list":
                return select(sql);
            case "map":
            case "object":
                return selectOne(sql);
        }
        throw new IllegalArgumentException("not support result type: " + resultType);
    }

}
