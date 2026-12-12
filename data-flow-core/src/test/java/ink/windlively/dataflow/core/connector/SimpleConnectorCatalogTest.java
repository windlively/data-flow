package ink.windlively.dataflow.core.connector;

import ink.windlively.dataflow.core.mq.MessageQueueInstance;
import ink.windlively.dataflow.core.mq.MqInstanceConfig;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SimpleConnectorCatalogTest {

    private static Connector connector(String type, ConnectorKind kind) {
        return new Connector() {
            @Override
            public String type() {
                return type;
            }

            @Override
            public ConnectorKind kind() {
                return kind;
            }
        };
    }

    @Test
    void registersAndFiltersByKind() {
        SimpleConnectorCatalog catalog = new SimpleConnectorCatalog();
        catalog.register(connector("source-a", ConnectorKind.SOURCE));
        catalog.register(connector("sink-a", ConnectorKind.SINK));

        assertThat(catalog.get("source-a").kind()).isEqualTo(ConnectorKind.SOURCE);
        assertThat(catalog.getByKind(ConnectorKind.SINK))
                .extracting(Connector::type)
                .containsExactly("sink-a");
        assertThat(catalog.getAll()).hasSize(2);
    }

    @Test
    void laterRegistrationReplacesSameTypeInPlace() {
        SimpleConnectorCatalog catalog = new SimpleConnectorCatalog();
        catalog.register(connector("kafka", ConnectorKind.SOURCE));
        catalog.register(connector("other", ConnectorKind.SINK));
        catalog.register(connector("kafka", ConnectorKind.MQ));

        assertThat(catalog.get("kafka").kind()).isEqualTo(ConnectorKind.MQ);
        assertThat(catalog.getAll()).extracting(Connector::type).containsExactly("kafka", "other");
    }

    @Test
    void requireRejectsUnknownTypeAndWrongKind() {
        SimpleConnectorCatalog catalog = new SimpleConnectorCatalog();
        catalog.register(connector("kafka", ConnectorKind.SOURCE));

        assertThatThrownBy(() -> catalog.require("missing", Connector.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unknown connector type");
        assertThatThrownBy(() -> catalog.require("kafka", MessageQueueConnector.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not MessageQueueConnector");
    }

    @Test
    void factoryUsesRegisteredConnectorAndDefaultType() {
        SimpleConnectorCatalog catalog = new SimpleConnectorCatalog();
        var properties = new ink.windlively.dataflow.core.DataFlowProperties();
        properties.setDefaultMqType("fake");

        MqInstanceConfig config = new MqInstanceConfig();
        config.setName("orders");
        catalog.register(new MessageQueueConnector() {
            @Override
            public String type() {
                return "fake";
            }

            @Override
            public MessageQueueInstance<?, ?> create(MqInstanceConfig instanceConfig) {
                return new MessageQueueInstance<>() {
                    @Override public String getName() { return instanceConfig.getName(); }
                    @Override public String getType() { return type(); }
                    @Override public Object getProducer() { return new Object(); }
                    @Override public void close() {}
                };
            }
        });
        properties.setMqInstances(new MqInstanceConfig[]{config});

        var container = MessageQueueContainerFactory.create(properties, catalog);

        assertThat(container.getByName("orders").getType()).isEqualTo("fake");
    }
}
