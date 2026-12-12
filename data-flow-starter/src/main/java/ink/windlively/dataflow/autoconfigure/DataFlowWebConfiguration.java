package ink.windlively.dataflow.autoconfigure;

import ink.windlively.dataflow.core.DataFlowProperties;
import ink.windlively.dataflow.core.flow.DataFlowManager;
import ink.windlively.dataflow.core.mq.MessageQueueContainer;
import ink.windlively.dataflow.datasource.DynamicDataSource;
import ink.windlively.dataflow.interceptor.HttpInvokeInterceptor;
import ink.windlively.dataflow.monitor.FlowEngineHealthIndicator;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.lang.NonNull;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.socket.server.standard.ServerEndpointExporter;

/**
 * Web 层: 接口访问控制、OpenAPI 文档、WebSocket 端点注册与健康检查
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "data-flow.enable", havingValue = "true", matchIfMissing = true)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class DataFlowWebConfiguration implements WebMvcConfigurer {

    private final DataFlowProperties dataFlowProperties;

    public DataFlowWebConfiguration(DataFlowProperties dataFlowProperties) {
        this.dataFlowProperties = dataFlowProperties;
    }

    @Override
    public void addInterceptors(@NonNull InterceptorRegistry registry) {
        registry.addInterceptor(new HttpInvokeInterceptor(dataFlowProperties.getHttpOptions().isEnableFlowConfig(), "server not enable to access flow config interface"))
                .addPathPatterns("/flow-config/**");
        registry.addInterceptor(new HttpInvokeInterceptor(dataFlowProperties.getHttpOptions().isEnableFlowConfig(), "server not enable to access datasource interface"))
                .addPathPatterns("/datasources/**");
        registry.addInterceptor(new HttpInvokeInterceptor(dataFlowProperties.getHttpOptions().isEnableMonitor(), "server not enable to access monitor interface"))
                .addPathPatterns("/monitor/**");
    }

    @Bean
    @ConditionalOnMissingBean
    public OpenAPI dataFlowOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("data-flow")
                        .version("1.0.0")
                        .description("配置化数据处理框架: 在多数据源之间构建数据流向"));
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    public ServerEndpointExporter serverEndpointExporter() {
        return new ServerEndpointExporter();
    }

    @Bean
    @ConditionalOnMissingBean
    public HealthIndicator flowEngineHealthIndicator(DataFlowManager dataFlowManager,
                                                     MessageQueueContainer messageQueueContainer,
                                                     ObjectProvider<DynamicDataSource> dynamicDataSource) {
        return new FlowEngineHealthIndicator(dataFlowManager, messageQueueContainer,
                dynamicDataSource.getIfAvailable());
    }

}
