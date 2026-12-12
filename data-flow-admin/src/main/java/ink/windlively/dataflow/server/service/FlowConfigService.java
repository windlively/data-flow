package ink.windlively.dataflow.server.service;

import ink.windlively.dataflow.core.flow.DataFlowManager;

import java.util.List;
import java.util.Map;

/**
 *
 * flow配置管理，与{@link DataFlowManager}相似，
 * 但是此类主要为与http接口交互服务，而DataFlowManager不会向外部暴露可调用方法
 *
 */
public interface FlowConfigService {

    List<Map<String, Object>> getAllFlowConfig();

    int updateFlowConfig(Map<String, Object> flowConfig);

    int addFlowConfig(Map<String, Object> flowConfig);

    int deleteFlowConfig(String[] flowIds);

    int reloadFlow(String[] flowIds);

    int reloadFlow();

    int reloadFlow(String source, String schema, String name);

    /**
     * 校验配置是否符合规则模板, 不落库, 不执行表达式
     *
     * @throws ink.windlively.dataflow.util.ConfigValidationException 校验未通过
     */
    void validateFlowConfig(Map<String, Object> flowConfig);

    /**
     * 获取flow配置的历史版本, 新版本在前
     */
    List<Map<String, Object>> getVersionHistory(String flowId);

    /**
     * 回滚到指定版本
     *
     * @return 1成功, 0失败
     */
    int rollback(String flowId, long version);
}
