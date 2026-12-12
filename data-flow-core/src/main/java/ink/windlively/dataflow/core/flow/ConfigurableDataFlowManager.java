package ink.windlively.dataflow.core.flow;


import com.google.gson.reflect.TypeToken;
import ink.windlively.dataflow.core.Registry;
import ink.windlively.dataflow.core.SpringELExpressionService;
import ink.windlively.dataflow.core.node.ConfigurableFlowNode;
import ink.windlively.dataflow.core.node.resolver.DefaultConfigurationResolver;
import ink.windlively.dataflow.util.ConfigValidationException;
import ink.windlively.dataflow.util.JSONValidator;
import ink.windlively.dataflow.util.GeneralTools;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.lang.NonNull;
import org.springframework.lang.Nullable;

import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Supplier;

@Slf4j
public abstract class ConfigurableDataFlowManager implements DataFlowManager {

    @Value("classpath:/config-regular/flow_config_regular.json")
    private Resource configRegularFile;

    @Value("classpath:/config-regular/regular_template.json")
    private Resource regularTemplateFile;

    private record Namespace(String source, String schema, String name) {
        static Namespace of(DataFlow flow) {
            return new Namespace(flow.getApplySource(), flow.getApplySchema(), flow.getApplyName());
        }
    }

    private record Index(Map<String, DataFlow> byName, Map<Namespace, List<DataFlow>> byNamespace) {}

    // 两个索引同时发布，读线程始终看到同一批已通过校验的配置。
    private volatile Index index = new Index(Map.of(), Map.of());

    private void publish(Map<String, DataFlow> flows) {
        Map<Namespace, List<DataFlow>> grouped = new HashMap<>();
        flows.values().forEach(flow ->
                grouped.computeIfAbsent(Namespace.of(flow), key -> new ArrayList<>()).add(flow));
        grouped.replaceAll((key, list) -> List.copyOf(list));
        index = new Index(Collections.unmodifiableMap(flows), Map.copyOf(grouped));
    }

    protected Supplier<Registry<DefaultConfigurationResolver>> nodeConfigResolverRegistrySupplier = () -> {
      throw new IllegalStateException("convert resolver registry supplier not set");
    };

    protected Supplier<SpringELExpressionService> expressionServiceSupplier = () -> {
        throw new IllegalStateException("expression service supplier not set");
    };

    public void setNodeConfigResolverRegistrySupplier(Supplier<Registry<DefaultConfigurationResolver>> nodeConfigResolverRegistrySupplier) {
        this.nodeConfigResolverRegistrySupplier = nodeConfigResolverRegistrySupplier;
    }

    @PostConstruct
    protected void init(){
        try {
            var type = new TypeToken<Map<String, Object>>() {};
            var rules = GeneralTools.GSON().fromJson(configRegularFile.getContentAsString(StandardCharsets.UTF_8), type);
            var template = GeneralTools.GSON().fromJson(regularTemplateFile.getContentAsString(StandardCharsets.UTF_8), type);
            var errors = new JSONValidator(template).validate(rules);
            if (!errors.isEmpty()) throw new ConfigValidationException(errors);
            flowConfigValidator = new FlowDefinitionValidator(rules);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read flow validation rules", e);
        }
        reload();
    }

    @Override
    public List<DataFlow> getFlow() {
        return List.copyOf(index.byName.values());
    }

    @Override
    public List<DataFlow> getFlow(String source, String schema, String name) {
        return index.byNamespace.getOrDefault(new Namespace(source, schema, name), List.of());
    }

    @Nullable
    @Override
    public DataFlow getFlow(String flowName) {
        return index.byName.get(flowName);
    }

    @NonNull
    public DataFlow getNonNullFlow(String flowName){
        return Optional.ofNullable(getFlow(flowName))
                .orElseThrow(() -> new IllegalArgumentException(String.format(
                        "flow '%s' not exist", flowName
                )));
    }

    @Override
    public synchronized void reload() {
        Map<String, DataFlow> flows = new LinkedHashMap<>();
        getFlowConfig().stream().map(this::readFlowFromConfig).forEach(flow -> {
            if (flows.putIfAbsent(flow.getName(), flow) != null) {
                throw new IllegalArgumentException("Duplicate flow " + flow.getName());
            }
        });
        publish(flows);
        log.info("Loaded {} flows", flows.size());
    }

    @Override
    public synchronized void reload(String source, String schema, String name) {
        Namespace namespace = new Namespace(source, schema, name);
        var flows = new LinkedHashMap<>(index.byName);
        flows.values().removeIf(flow -> Namespace.of(flow).equals(namespace));
        getFlowConfig(source, schema, name).stream().map(this::readFlowFromConfig)
                .forEach(flow -> flows.put(flow.getName(), flow));
        publish(flows);
    }

    @Override
    public synchronized void reload(String flowName) {
        var flows = new LinkedHashMap<>(index.byName);
        var config = getFlowConfig(flowName);
        if (config == null) flows.remove(flowName);
        else flows.put(flowName, readFlowFromConfig(config));
        publish(flows);
    }

    private DataFlow readFlowFromConfig(Map<String, Object> flowConfig) {
        validateFlowConfig(flowConfig);
        FlowDefinition definition = FlowDefinition.from(flowConfig);
        DefaultDataFlow flow = new DefaultDataFlow(definition.id());
        flow.setApplySource(definition.source());
        flow.setApplySchema(definition.schema());
        flow.setApplyName(definition.name());
        for (FlowNodeDefinition node : definition.nodes()) {
            ConfigurableFlowNode flowNode = new ConfigurableFlowNode(node.name(),
                    nodeConfigResolverRegistrySupplier.get(),
                    expressionServiceSupplier.get());
            flowNode.setDefinition(node);
            flow.addLast(flowNode);
        }
        return flow;
    }

    /**
     * 获取所有的flow配置
     * get all flow config
     *
     * @return JSON形式的配置
     */
    public abstract List<Map<String, Object>> getFlowConfig();

    /**
     * 获取某个namespace下的flow配置
     *
     * @param source 源名称
     * @param schema 库名称
     * @param name   表名称
     * @return JSON形式的配置
     */
    public abstract List<Map<String, Object>> getFlowConfig(String source, String schema, String name);

    /**
     * 根据flowName获取flow配置
     *
     * @param flowName flow名称
     * @return JSON配置
     */
    @Nullable public abstract Map<String, Object> getFlowConfig(String flowName);

    /**
     * 根据namespace批量添加flow配置
     *
     * @param configs JSON配置内容
     * @return 新增条数
     */
    public abstract int addFlowConfig(List<Map<String, Object>> configs);

    /**
     * 新增一个flow配置
     *
     * @param config flow配置
     * @return 新增条数
     */
    public abstract int addFlowConfig(Map<String, Object> config);

    /**
     * 更新一个flow配置
     *
     * @param flowName flow名称
     * @param update   新的flow配置
     * @return 更新条数
     */
    public abstract int updateFlowConfig(String flowName, Map<String, Object> update);

    /**
     * 删除给定namespace下的flow配置
     *
     * @param source 源名称
     * @param schema 库名称
     * @param name   表名称
     * @return 删除数量
     */
    public abstract int deleteFlowConfig(String source, String schema, String name);

    /**
     * 删除flow配置
     *
     * @param flowName flow名称
     * @return 删除数量
     */
    public abstract int deleteFlowConfig(String flowName);

    /**
     * 为flow新增一个节点配置
     *
     * @param flowName   flow名称
     * @param nodeConfig 新节点配置
     * @return 新增节点数
     */
    public abstract int addNodeConfig(String flowName, Map<String, Object> nodeConfig);

    /**
     * 更新flow节点配置
     *
     * @param flowName flow名称
     * @param nodeName 节点名称
     * @param update   该节点新配置
     * @return 更新的节点数量
     */
    public abstract int updateNodeConfig(String flowName, String nodeName, Map<String, Object> update);

    /**
     * 更新指定位置的flow节点配置
     * 默认不可用
     *
     * @param flowName  flow名称
     * @param nodeIndex 节点位置
     * @param update    该节点新配置
     * @return 更新数量
     */
    public int updateNodeConfig(String flowName, int nodeIndex, Map<String, Object> update) {
        throw new UnsupportedOperationException();
    }

    /**
     * 删除一个flow节点配置
     * 默认不可用
     *
     * @param flowName flow名称
     * @param nodeName 节点名称
     * @return 删除的额节点个数
     */
    public abstract int deleteNodeConfig(String flowName, String nodeName);

    /**
     * 删除一个flow指定位置的节点配置
     *
     * @param flowName  flow名称
     * @param nodeIndex 节点位置
     * @return 删除的节点数量
     */
    public int deleteNodeConfig(String flowName, int nodeIndex) {
        throw new UnsupportedOperationException();
    }

    /**
     * 获取一个节点的配置
     *
     * @param flowName flow名称
     * @param nodeName 节点名称
     * @return 节点配置
     */
    public Map<String, Object> getNodeConfig(String flowName, String nodeName) {
        Map<String, Object> flowConfig = getFlowConfig(flowName);
        if (flowConfig == null) return null;
        //noinspection unchecked
        return Optional.ofNullable((List<Map<String, Object>>) flowConfig.get("node_list"))
                .orElse(Collections.emptyList())
                .stream()
                .filter(m -> Objects.equals(m.get("node_name"), nodeName))
                .findFirst()
                .orElse(null);
    }

    private FlowDefinitionValidator flowConfigValidator;

    public ConfigurableDataFlowManager() {

    }

    /**
     * flow配置校验
     *
     * @param flowConfig flow配置
     * @throws ConfigValidationException 校验未通过
     */
    public void validateFlowConfig(Map<String, Object> flowConfig) throws ConfigValidationException {
        Map<String, String> errors = validate(flowConfig);
        if (!errors.isEmpty()) {
            throw new ConfigValidationException(errors);
        }
    }

    /**
     * 校验配置是否符合规则模板, 不落库, 不执行表达式
     *
     * @return key: 错误位置, value: 错误描述
     */
    public Map<String, String> validate(Map<String, Object> flowConfig) {
        Objects.requireNonNull(flowConfigValidator, "validator is null");
        return flowConfigValidator.validate(flowConfig);
    }

}
