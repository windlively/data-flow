package ink.windlively.dataflow.util;

import com.zaxxer.hikari.HikariDataSource;
import ink.windlively.dataflow.core.ConfigurationResolveException;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * 从目标数据源推断 JDBC 方言, 用于生成原生 upsert 语句
 */
public enum JdbcDialect {

    MYSQL,
    POSTGRESQL,
    H2,
    UNSUPPORTED;

    public static JdbcDialect detect(DataSource dataSource) {
        String url = jdbcUrl(dataSource);
        if (url == null) {
            try (Connection connection = dataSource.getConnection()) {
                url = connection.getMetaData().getURL();
            } catch (SQLException ex) {
                throw new ConfigurationResolveException("cannot detect jdbc dialect: " + ex.getMessage());
            }
        }
        if (url.startsWith("jdbc:mysql:") || url.startsWith("jdbc:mariadb:")) {
            return MYSQL;
        }
        if (url.startsWith("jdbc:postgresql:")) {
            return POSTGRESQL;
        }
        if (url.startsWith("jdbc:h2:")) {
            return H2;
        }
        return UNSUPPORTED;
    }

    private static String jdbcUrl(DataSource dataSource) {
        if (dataSource instanceof HikariDataSource hikari) {
            return hikari.getJdbcUrl();
        }
        try {
            return dataSource.unwrap(HikariDataSource.class).getJdbcUrl();
        } catch (SQLException ignored) {
            return null;
        }
    }
}
