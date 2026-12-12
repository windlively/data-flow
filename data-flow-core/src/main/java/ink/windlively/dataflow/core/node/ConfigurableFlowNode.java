package ink.windlively.dataflow.core.node;

import ink.windlively.dataflow.core.flow.FlowNodeDefinition;
import ink.windlively.dataflow.core.node.resolver.DefaultConfigurationResolver;
import ink.windlively.dataflow.util.GeneralTools;
import ink.windlively.dataflow.core.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.expression.spel.support.StandardEvaluationContext;
import org.springframework.lang.Nullable;

import java.util.*;

/**
 * 配置化的转换器
 */
@Slf4j
public class ConfigurableFlowNode implements FlowNode {

    private final Registry<DefaultConfigurationResolver> nodeConfigResolverRegistry;

    private List<DefaultConfigurationResolver> chain;

    private final SpringELExpressionService expressionService;

    private final String name;

    @Override
    public String getName() {
        return name;
    }

    private FlowNodeDefinition definition;

    @Nullable
    public Map<String, Object> getConfig() {
        return definition == null ? null : definition.config();
    }

    public void setDefinition(FlowNodeDefinition definition) {
        this.definition = definition;
        List<String> order = definition.resolveOrder();
        chain = nodeConfigResolverRegistry.get().stream().sorted(Comparator.comparingInt(resolver -> {
            int index = order.indexOf(resolver.getName());
            return index < 0 ? Integer.MAX_VALUE : index;
        })).toList();
    }

    public void setConfig(Map<String, Object> config) {
        setDefinition(FlowNodeDefinition.from(config, name));
    }

    public ConfigurableFlowNode(String name,
                                Registry<DefaultConfigurationResolver> nodeConfigResolverRegistry,
                                SpringELExpressionService expressionService) {
        this.name = name;
        this.nodeConfigResolverRegistry = nodeConfigResolverRegistry;
        this.expressionService = expressionService;
    }

    @Override
    @Nullable
    public TransferEntity apply(SourceEntity source, TransferEntity input) throws FlowNodeProcessException {
        FlowNodeDefinition definition = Objects.requireNonNull(this.definition, "node config is not set: " + name);
        TransferEntity target = new TransferEntity();
        GeneralTools.copyFields(input, target);
        target.setData(new HashMap<>());
        String resolverName = null;
        try {
            Map<String, Object> root = new HashMap<>(4);
            StandardEvaluationContext context = expressionService.evaluationContext();
            context.setRootObject(root);
            context.setVariable("src", source);
            context.setVariable("in", input.getData());
            context.setVariable("res", target.getData());
            if (input.getData() != null) root.putAll(input.getData());
            for (DefaultConfigurationResolver resolver : chain) {
                resolverName = resolver.getName();
                resolver.resolve(source, input, target, definition.resolverConfig(resolverName), root);
            }
        } catch (Exception ex) {
            var failure = new FlowNodeProcessException(name, resolverName, ex);
            if (!definition.skipIfException()) throw failure;
            FlowExecution.skipped(failure);
            log.warn("Skipping failed step {} in node {}", resolverName, name, ex);
            target.setData(input.getData());
        }
        return target;
    }
}
