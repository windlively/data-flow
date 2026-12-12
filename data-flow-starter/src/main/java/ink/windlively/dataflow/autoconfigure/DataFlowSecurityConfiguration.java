package ink.windlively.dataflow.autoconfigure;

import ink.windlively.dataflow.core.DataFlowProperties;
import ink.windlively.dataflow.server.audit.AuditLogService;
import ink.windlively.dataflow.server.security.ApiKeyFilter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.data.redis.core.RedisTemplate;

/**
 * 管理接口安全与审计
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "data-flow.enable", havingValue = "true", matchIfMissing = true)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class DataFlowSecurityConfiguration {

    @Bean
    @ConditionalOnMissingBean
    AuditLogService auditLogService(RedisTemplate<String, String> redisTemplate,
                                    DataFlowProperties dataFlowProperties) {
        return new AuditLogService(redisTemplate,
                dataFlowProperties.getConfigCenter().getAuditLogLimit());
    }

    @Bean
    FilterRegistrationBean<ApiKeyFilter> apiKeyFilter(DataFlowProperties dataFlowProperties) {
        FilterRegistrationBean<ApiKeyFilter> registration = new FilterRegistrationBean<>(
                new ApiKeyFilter(dataFlowProperties.getSecurity().getApiKey()));
        registration.addUrlPatterns(ApiKeyFilter.protectedUrlPatterns());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return registration;
    }

}
