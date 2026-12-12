package ink.windlively.dataflow.autoconfigure;

import ink.windlively.dataflow.core.DataFlowProperties;
import ink.windlively.dataflow.util.TraceIdThreadPool;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.CustomizableThreadFactory;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 统一的线程池管理, 随容器关闭而释放, 避免各组件自行创建线程池导致泄漏
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "data-flow.enable", havingValue = "true", matchIfMissing = true)
public class DataFlowExecutorConfiguration {

    @Bean(name = "dataFlowExecutor", destroyMethod = "shutdown")
    @ConditionalOnMissingBean(name = "dataFlowExecutor")
    public ExecutorService dataFlowExecutor(DataFlowProperties properties) {
        DataFlowProperties.ExecutorOptions options = properties.getExecutor();
        ThreadPoolExecutor pool = new ThreadPoolExecutor(
                options.getCoreSize(),
                Math.max(options.getMaxSize(), options.getCoreSize()),
                options.getKeepAliveSeconds(),
                TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(Math.max(1, options.getQueueCapacity())),
                new CustomizableThreadFactory("data-flow-worker-"),
                new ThreadPoolExecutor.CallerRunsPolicy()
        );
        pool.allowCoreThreadTimeOut(true);
        return new TraceIdThreadPool(pool);
    }

    @Bean(name = "dataFlowMonitorExecutor", destroyMethod = "shutdown")
    @ConditionalOnMissingBean(name = "dataFlowMonitorExecutor")
    public ScheduledExecutorService dataFlowMonitorExecutor(DataFlowProperties properties) {
        return Executors.newScheduledThreadPool(
                Math.max(1, properties.getExecutor().getMonitorPoolSize()),
                new CustomizableThreadFactory("data-flow-monitor-")
        );
    }

}
