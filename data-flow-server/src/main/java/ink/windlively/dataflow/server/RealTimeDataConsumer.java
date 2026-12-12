package ink.windlively.dataflow.server;

import com.alibaba.otter.canal.protocol.Message;
import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import ink.windlively.dataflow.core.DataRouter;
import ink.windlively.dataflow.core.SourceEntity;
import ink.windlively.dataflow.core.SpringELExpressionService;
import ink.windlively.dataflow.core.ingest.DeadLetterPublisher;
import ink.windlively.dataflow.core.ingest.RetryPolicy;
import ink.windlively.dataflow.server.ingest.ByteArrayCanalMessageConverter;
import ink.windlively.dataflow.server.ingest.CanalMessageToSourceEntityConverter;
import ink.windlively.dataflow.server.runtime.DefaultServerConfig;
import ink.windlively.dataflow.core.message.OGGMessage;
import ink.windlively.dataflow.util.converter.JSONStringToOGGMessageConverter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.MDC;
import org.springframework.kafka.listener.BatchAcknowledgingMessageListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.lang.Nullable;
import org.springframework.util.Assert;

import jakarta.annotation.PostConstruct;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static ink.windlively.dataflow.util.GeneralTools.shortTraceId;


@Slf4j
public class RealTimeDataConsumer implements BatchAcknowledgingMessageListener<Long, byte[]> {

    private final DefaultServerConfig defaultServerConfig;

    private final DataRouter dataRouter;

    private final SpringELExpressionService expressionService;

    private final RetryPolicy retryPolicy;

    @Nullable
    private final DeadLetterPublisher deadLetterPublisher;

    private List<TableFilter> tableFilters;

    private record TableFilter(Pattern schema, List<Pattern> tables) {
    }

    public RealTimeDataConsumer(DefaultServerConfig defaultServerConfig,
                                DataRouter dataRouter,
                                SpringELExpressionService expressionService,
                                RetryPolicy retryPolicy,
                                @Nullable DeadLetterPublisher deadLetterPublisher) {
        this.defaultServerConfig = defaultServerConfig;
        this.dataRouter = dataRouter;
        this.expressionService = expressionService;
        this.retryPolicy = retryPolicy;
        this.deadLetterPublisher = deadLetterPublisher;
    }

    @PostConstruct
    public void init() {
        tableFilters = defaultServerConfig.getListenTableConfig().stream()
                .filter(table -> table.getSchema() != null)
                .map(table -> new TableFilter(
                        Pattern.compile(table.getSchema()),
                        Optional.ofNullable(table.getTables()).orElse(List.of()).stream()
                                .map(Pattern::compile)
                                .toList()))
                .toList();
    }

    @Override
    public void onMessage(List<ConsumerRecord<Long, byte[]>> list, Acknowledgment acknowledgment) {
        for (ConsumerRecord<Long, byte[]> record : list) {
            processWithRetry(record);
        }
        acknowledgment.acknowledge();
    }

    private void processWithRetry(ConsumerRecord<Long, byte[]> record) {
        MDC.put("traceId", shortTraceId());
        try {
            retryPolicy.run(() -> process(record));
            log.info("consume record offset: {}", record.offset());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while processing offset " + record.offset(), ex);
        } catch (Exception ex) {
            publishDeadLetter(record, ex);
        } finally {
            MDC.remove("traceId");
        }
    }

    private void process(ConsumerRecord<Long, byte[]> record) throws Exception {
        for (SourceEntity sourceEntity : convert(record.value())) {
            if (accept(sourceEntity)) {
                dataRouter.routeAndProcessStrict(sourceEntity);
            }
        }
    }

    private boolean accept(SourceEntity sourceEntity) {
        if (sourceEntity.getSchema() == null || sourceEntity.getName() == null) {
            return false;
        }
        for (TableFilter filter : tableFilters) {
            if (!filter.schema().matcher(sourceEntity.getSchema()).matches()) {
                continue;
            }
            if (filter.tables().stream().anyMatch(table -> table.matcher(sourceEntity.getName()).matches())) {
                return true;
            }
        }
        log.debug("business entity: {} not in listen table config", sourceEntity);
        return false;
    }

    private void publishDeadLetter(ConsumerRecord<Long, byte[]> record, Exception failure) {
        if (deadLetterPublisher == null) {
            throw new IllegalStateException(String.format(
                    "offset %d failed after %d attempt(s) and no dead letter publisher is configured",
                    record.offset(), retryPolicy.maxAttempts()), failure);
        }
        byte[] key = record.key() == null ? null : String.valueOf(record.key()).getBytes(StandardCharsets.UTF_8);
        try {
            deadLetterPublisher.publish(key, record.value(), failure);
            log.error("offset {} moved to dead letter topic after {} attempt(s)",
                    record.offset(), retryPolicy.maxAttempts(), failure);
        } catch (Exception dlqFailure) {
            if (dlqFailure instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            dlqFailure.addSuppressed(failure);
            throw new IllegalStateException("cannot publish failed offset " + record.offset()
                    + " to dead letter topic", dlqFailure);
        }
    }

    private final ByteArrayCanalMessageConverter byteArrayCanalMessageConverter = new ByteArrayCanalMessageConverter();

    private final CanalMessageToSourceEntityConverter canalMessageToSourceEntityConverter = new CanalMessageToSourceEntityConverter();

    private final JSONStringToOGGMessageConverter jsonStringToOGGMessageConverter = new JSONStringToOGGMessageConverter();

    private static final Gson gson = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .setFieldNamingPolicy(FieldNamingPolicy.UPPER_CAMEL_CASE_WITH_SPACES)
            .create();

    public List<SourceEntity> convert(byte[] body) {
        DefaultServerConfig.KafkaMsgType kafkaMsgType = defaultServerConfig.getKafkaMsg().getType();
        switch (kafkaMsgType) {
            case CANAL:
                Message convert = byteArrayCanalMessageConverter.convert(body);
                Assert.notNull(convert, "convert canal message is null");
                return canalMessageToSourceEntityConverter.convert(convert);
            case CANAL_PLAIN:


            case OGG:
                OGGMessage message = jsonStringToOGGMessageConverter.convert(new String(body, StandardCharsets.UTF_8));
                Assert.notNull(message, "convert ogg message is null");
                String schemaName = message.getSchemaName();
                String tableName = message.getSimpleTableName();
                SourceEntity sourceEntity = SourceEntity.builder()
                        .before(message.getBefore())
                        .data(message.getAfter())
                        .opType(convertOpType(message.getOpType()))
                        .schema(schemaName)
                        .name(tableName)
                        .source("")
                        .build();
                return Collections.singletonList(sourceEntity);
            case SOURCE_ENTITY:
                return Collections.singletonList(gson.fromJson(new String(body, StandardCharsets.UTF_8), SourceEntity.class));
            case JSON:
                return Collections.singletonList(convertJsonMsgToSourceEntity(
                        gson.fromJson(new String(body, StandardCharsets.UTF_8), new TypeToken<Map<String, Object>>() {
                        }.getType())
                ));
            case JSON_ARRAY:
                //noinspection unchecked
                return ((List<Map<String, Object>>) gson.fromJson(new String(body, StandardCharsets.UTF_8),
                        new TypeToken<List<Map<String, Object>>>() {
                        }.getType()))
                        .stream().map(this::convertJsonMsgToSourceEntity)
                        .collect(Collectors.toList());
            default:
                throw new IllegalArgumentException("unknown kafka msg type: " + kafkaMsgType);
        }
    }

    private static String convertOpType(String oggOpType) {
        Objects.requireNonNull(oggOpType, "ogg OpType is null");
        switch (oggOpType) {
            case "I":
                return "INSERT";
            case "U":
                return "UPDATE";
            case "D":
                return "DELETE";
            default:
                throw new IllegalArgumentException("unknown ogg OpType: '" + oggOpType + "'");
        }
    }

    private SourceEntity convertJsonMsgToSourceEntity(Map<String, Object> jsonObject) {
        DefaultServerConfig.KafkaMsg kafkaMsgConfig = defaultServerConfig.getKafkaMsg();
        if (kafkaMsgConfig.getJsonMsgConvertConfig() == null) {
            return SourceEntity.builder()
                    .data(jsonObject)
                    .build();
        } else {
            DefaultServerConfig.JsonMsgConvertConfig convertConfig = kafkaMsgConfig.getJsonMsgConvertConfig();
            expressionService.evaluationContext().setRootObject(jsonObject);
            SourceEntity sourceEntity = new SourceEntity();
            String exp;

            if (StringUtils.isNotEmpty((exp = convertConfig.getData()))) {
                //noinspection unchecked
                sourceEntity.setData((Map<String, Object>) Objects.requireNonNull(
                        expressionService.executeExpression(exp),
                        "exception in obtain data from json msg"
                ));
            } else {
                sourceEntity.setData(jsonObject);
            }

            if (StringUtils.isNotEmpty((exp = convertConfig.getId()))) {
                sourceEntity.setId(Objects.requireNonNull(
                        expressionService.executeExpression(exp, Long.class),
                        "exception in obtain id from json msg"
                ));
            }

            if (StringUtils.isNotEmpty(exp = convertConfig.getBefore())) {
                //noinspection unchecked
                sourceEntity.setBefore((Map<String, Object>) expressionService.executeExpression(exp));
            }

            if (StringUtils.isNotEmpty(exp = convertConfig.getKey())) {
                sourceEntity.setKey(expressionService.executeExpression(exp, String.class));
            }

            if (StringUtils.isNotEmpty(exp = convertConfig.getSource())) {
                sourceEntity.setSource(Objects.requireNonNull(
                        expressionService.executeExpression(exp, String.class),
                        "exception in obtain source from json msg"
                ));
            }

            if (StringUtils.isNotEmpty(exp = convertConfig.getSchema())) {
                sourceEntity.setSchema(Objects.requireNonNull(
                        expressionService.executeExpression(exp, String.class),
                        "exception in obtain schema from json msg"
                ));
            }

            if (StringUtils.isNotEmpty(exp = convertConfig.getName())) {
                sourceEntity.setName(Objects.requireNonNull(
                        expressionService.executeExpression(exp, String.class),
                        "exception in obtain name from json msg"
                ));
            }

            if (StringUtils.isNotEmpty(exp = convertConfig.getOpType())) {
                sourceEntity.setOpType(expressionService.executeExpression(exp, String.class));
            }

            if (StringUtils.isNotEmpty(exp = convertConfig.getTimestamp())) {
                sourceEntity.setTimestamp(Objects.requireNonNull(
                        expressionService.executeExpression(exp, Long.class),
                        "exception in obtain timestamp from json msg"
                ));
            }

            return sourceEntity;
        }

    }
}
