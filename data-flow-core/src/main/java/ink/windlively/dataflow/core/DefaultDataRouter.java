package ink.windlively.dataflow.core;

import ink.windlively.dataflow.core.flow.DataFlow;
import ink.windlively.dataflow.core.flow.DataFlowManager;
import ink.windlively.dataflow.monitor.AppStatusCollector;
import ink.windlively.dataflow.util.GeneralTools;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.lang.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.stream.Collectors;

/** 每条分支在独立虚拟线程上执行，按路由顺序收集结果。 */
@Slf4j
public class DefaultDataRouter implements DataRouter, AutoCloseable {
    @Setter
    @Getter
    private volatile DataFlowManager dataFlowManager;
    @Getter
    private final AppStatusCollector statusCollector;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final Semaphore permits;
    private final FlowExecution.Listener listener;
    @Nullable
    private final MeterRegistry meterRegistry;

    private final ConcurrentMap<String, Counter> receivedCounters = new ConcurrentHashMap<>();

    private final ConcurrentMap<String, Timer> flowDurationTimers = new ConcurrentHashMap<>();

    public DefaultDataRouter(DataFlowManager manager, AppStatusCollector collector) {
        this(manager, collector, 64);
    }

    public DefaultDataRouter(DataFlowManager manager, AppStatusCollector collector, int maxConcurrency) {
        this(manager, collector, maxConcurrency, execution -> {}, null);
    }

    public DefaultDataRouter(DataFlowManager manager, AppStatusCollector collector, int maxConcurrency,
                             FlowExecution.Listener listener) {
        this(manager, collector, maxConcurrency, listener, null);
    }

    public DefaultDataRouter(DataFlowManager manager, AppStatusCollector collector, int maxConcurrency,
                             FlowExecution.Listener listener, @Nullable MeterRegistry meterRegistry) {
        this.listener = listener;
        this.meterRegistry = meterRegistry;
        if (maxConcurrency < 1) throw new IllegalArgumentException("maxConcurrency must be positive");
        dataFlowManager = manager;
        statusCollector = collector;
        permits = new Semaphore(maxConcurrency);
    }

    @Override
    public List<DataFlow> route(SourceEntity source) {
        statusCollector.receiveOneMsg(source);
        if (meterRegistry != null) {
            String table = source.getSource() + "." + source.getSchema() + "." + source.getName();
            receivedCounters.computeIfAbsent(table, key -> Counter.builder("dataflow.messages.received")
                    .description("接收到的消息数量")
                    .tag("table", key)
                    .register(meterRegistry))
                    .increment();
        }
        List<DataFlow> flows = dataFlowManager.getFlow(source.getSource(), source.getSchema(), source.getName());
        if (flows.isEmpty()) {
            log.debug("source: {}, schema: {}, name: {} cannot be routed to at least one flow",
                    source.getSource(), source.getSchema(), source.getName());
        } else if (log.isDebugEnabled()) {
            log.debug("be routed to flow: {}", flows.stream().map(DataFlow::getName).collect(Collectors.joining(",")));
        }
        return flows;
    }

    @Override
    public List<TransferEntity> routeAndProcess(SourceEntity source) throws Exception {
        return routeAndProcess(source, false);
    }

    @Override
    public List<TransferEntity> routeAndProcessStrict(SourceEntity source) throws Exception {
        return routeAndProcess(source, true);
    }

    private List<TransferEntity> routeAndProcess(SourceEntity source, boolean failFast) throws Exception {
        String previous = MDC.get("traceId");
        String parent = previous == null ? GeneralTools.shortTraceId() : previous;
        MDC.put("traceId", parent);
        try {
            log.debug("starting process source entity: {}", source);
            List<Callable<TransferEntity>> tasks = new ArrayList<>();
            for (DataFlow flow : route(source)) {
                tasks.add(() -> {
                    permits.acquire();
                    try {
                        MDC.put("traceId", parent + "-" + GeneralTools.shortTraceId());
                        return process(flow, source, parent, failFast);
                    } finally {
                        MDC.remove("traceId");
                        permits.release();
                    }
                });
            }
            List<TransferEntity> results = new ArrayList<>(tasks.size());
            for (var future : executor.invokeAll(tasks)) {
                try {
                    TransferEntity result = future.get();
                    if (result != null) results.add(result);
                } catch (ExecutionException ex) {
                    if (ex.getCause() instanceof Exception cause) throw cause;
                    throw ex;
                }
            }
            statusCollector.processOneMsg(source);
            return results;
        } finally {
            if (previous == null) MDC.remove("traceId");
            else MDC.put("traceId", previous);
        }
    }

    private TransferEntity process(DataFlow flow, SourceEntity source, String traceId, boolean failFast) throws Exception {
        String name = flow.getName();
        statusCollector.inflowOne(name, source);
        Timer.Sample sample = meterRegistry == null ? null : Timer.start(meterRegistry);
        String resultTag = "success";
        try {
            TransferEntity result = FlowExecution.run(flow, source.clone(), traceId, this::notifyListener);
            statusCollector.successOne(name, source);
            return result;
        } catch (Exception e) {
            if (e instanceof FlowNodeProcessException node && node.getOriginalException() instanceof FilteredException) {
                log.debug(node.getOriginalException().getMessage());
                statusCollector.successOne(name, source);
                resultTag = "filtered";
                return null;
            }
            log.error("Flow {} failed", name, e);
            var failure = FlowFailInfo.builder().throwable(e);
            if (e instanceof FlowNodeProcessException node) {
                failure.position(node.getNodeName()).throwable(node.getOriginalException());
            }
            statusCollector.failedOne(name, source, failure.build());
            resultTag = "failed";
            if (failFast) throw e;
            return null;
        } finally {
            if (sample != null) {
                String tag = resultTag;
                String timerKey = name + "|" + tag;
                Timer timer = flowDurationTimers.computeIfAbsent(timerKey, key -> Timer.builder("dataflow.flow.duration")
                        .description("flow处理耗时")
                        .tag("flow", name)
                        .tag("result", tag)
                        .register(meterRegistry));
                sample.stop(timer);
            }
        }
    }

    private void notifyListener(FlowExecution execution) {
        try {
            listener.completed(execution);
        } catch (RuntimeException ex) {
            log.warn("Cannot record execution of {}", execution.flow(), ex);
        }
    }

    @Override
    public void close() {
        executor.close();
    }
}
