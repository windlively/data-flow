package ink.windlively.dataflow.server.web.controller;

import ink.windlively.dataflow.core.Registry;
import ink.windlively.dataflow.core.connector.Connector;
import ink.windlively.dataflow.core.connector.ConnectorCatalog;
import ink.windlively.dataflow.core.mq.MessageQueueContainer;
import ink.windlively.dataflow.core.mq.MessageQueueInstance;
import ink.windlively.dataflow.core.node.resolver.DefaultConfigurationResolver;
import ink.windlively.dataflow.datasource.DynamicDataSource;
import ink.windlively.dataflow.server.entity.HttpResult;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static ink.windlively.dataflow.server.entity.HttpResult.SUCCESS;

/**
 * 连接器目录: 展示当前可用的数据源、MQ实例与数据出口类型
 */
@RestController
@RequestMapping("/connectors")
@Tag(name = "连接器管理")
public class ConnectorController {

    private final MessageQueueContainer messageQueueContainer;

    private final ConnectorCatalog connectorCatalog;

    private final Registry<DefaultConfigurationResolver> resolverRegistry;

    private final ObjectProvider<DynamicDataSource> dynamicDataSource;

    public ConnectorController(MessageQueueContainer messageQueueContainer,
                               ConnectorCatalog connectorCatalog,
                               Registry<DefaultConfigurationResolver> resolverRegistry,
                               ObjectProvider<DynamicDataSource> dynamicDataSource) {
        this.messageQueueContainer = messageQueueContainer;
        this.connectorCatalog = connectorCatalog;
        this.resolverRegistry = resolverRegistry;
        this.dynamicDataSource = dynamicDataSource;
    }

    @GetMapping
    public HttpResult<Map<String, Object>> catalog() {
        Map<String, Object> catalog = new LinkedHashMap<>();

        List<String> dataSources = new ArrayList<>();
        DynamicDataSource source = dynamicDataSource.getIfAvailable();
        if (source != null) {
            source.getIncludedDataSource().keySet().forEach(name -> dataSources.add(String.valueOf(name)));
        }
        catalog.put("dataSources", dataSources);

        List<Map<String, String>> mqInstances = new ArrayList<>();
        for (MessageQueueInstance<?, ?> instance : messageQueueContainer.getAll()) {
            Map<String, String> item = new LinkedHashMap<>();
            item.put("name", instance.getName());
            item.put("type", instance.getType());
            mqInstances.add(item);
        }
        catalog.put("mqInstances", mqInstances);

        List<Map<String, String>> connectorTypes = new ArrayList<>();
        for (Connector connector : connectorCatalog.getAll()) {
            Map<String, String> item = new LinkedHashMap<>();
            item.put("type", connector.type());
            item.put("kind", connector.kind().name());
            item.put("description", connector.description());
            connectorTypes.add(item);
        }
        catalog.put("connectorTypes", connectorTypes);

        List<String> sinks = resolverRegistry.get().stream()
                .map(DefaultConfigurationResolver::getName)
                .filter(name -> name.startsWith("export_to"))
                .toList();
        catalog.put("sinks", sinks);
        catalog.put("resolvers", resolverRegistry.get().stream()
                .map(DefaultConfigurationResolver::getName)
                .toList());

        return SUCCESS(catalog);
    }

}
