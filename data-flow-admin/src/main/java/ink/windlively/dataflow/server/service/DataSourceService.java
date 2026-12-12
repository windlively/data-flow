package ink.windlively.dataflow.server.service;

import ink.windlively.dataflow.server.entity.DataSourceDefinition;

import java.util.Map;

/**
 * 数据源连接管理: 持久化连接定义, 并同步到 JDBC / MQ / Redis 运行时容器
 */
public interface DataSourceService {

    /**
     * 托管连接列表(密码脱敏)与配置文件内置连接
     */
    Map<String, Object> list();

    /**
     * 获取托管连接的完整定义
     */
    DataSourceDefinition get(String name);

    /**
     * 新增或更新连接. 保存成功即持久化, 接入运行时失败时通过返回值提示
     */
    Map<String, Object> save(DataSourceDefinition definition, boolean create);

    int delete(String name);

    /**
     * 测试未保存的连接参数
     */
    Map<String, Object> test(DataSourceDefinition definition);

    /**
     * 测试已保存的连接
     */
    Map<String, Object> testSaved(String name);

}
