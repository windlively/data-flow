package ink.windlively.dataflow.server.runtime;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

class DefaultServerConfigTest {

    @Test
    void bindsTypedListenTablesAndIngest() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("data-flow.server.listen-table-config[0].schema", "demo")
                .withProperty("data-flow.server.listen-table-config[0].tables[0]", "orders")
                .withProperty("data-flow.server.listen-table-config[0].tables[1]", "users")
                .withProperty("data-flow.server.ingest.max-attempts", "5")
                .withProperty("data-flow.server.ingest.backoff-millis", "50")
                .withProperty("data-flow.server.ingest.dlq-topic", "dead-letters")
                .withProperty("data-flow.server.ingest.dlq-properties.bootstrap-servers", "localhost:9092");

        DefaultServerConfig config = new Binder(ConfigurationPropertySources.get(environment))
                .bind("data-flow.server", Bindable.of(DefaultServerConfig.class))
                .get();

        DefaultServerConfig.ListenTable listenTable = config.getListenTableConfig().get(0);
        assertThat(listenTable.getSchema()).isEqualTo("demo");
        assertThat(listenTable.getTables()).containsExactly("orders", "users");
        assertThat(config.getIngest().retryPolicy().maxAttempts()).isEqualTo(5);
        assertThat(config.getIngest().retryPolicy().backoffMillis()).isEqualTo(50);
        assertThat(config.getIngest().getDlqTopic()).isEqualTo("dead-letters");
        assertThat(config.getIngest().getDlqProperties())
                .containsEntry("bootstrap-servers", "localhost:9092");
    }
}
