package ink.windlively.dataflow.datasource.dao;

import java.util.List;

/** 支持按顺序绑定 JDBC 参数的 DAO。 */
public interface ParameterizedJdbcDao extends CommonJdbcDao {
    Object query(String sql, String dataSource, String resultType, List<Object> parameters);

    int execute(String sql, List<Object> parameters);
}
