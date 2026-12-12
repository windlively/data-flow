package ink.windlively.dataflow.core.node.resolver;

import ink.windlively.dataflow.core.SourceEntity;
import ink.windlively.dataflow.core.SpringELExpressionService;
import ink.windlively.dataflow.core.TransferEntity;
import ink.windlively.dataflow.util.GeneralTools;
import lombok.extern.slf4j.Slf4j;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

/**
 * 将处理结果以 HTTP 请求的方式推送到下游系统
 * <pre>
 * "export_to_http": {
 *   "url": "http://host:port/api/data/${[id]}",
 *   "method": "POST",
 *   "headers": {"Authorization": "Bearer xxx"},
 *   "body": "${[payload]}",
 *   "content_type": "application/json",
 *   "timeout_ms": 5000
 * }
 * </pre>
 */
@Slf4j
public class ExportToHttpResolver extends DefaultConfigurationResolver {

    private final HttpClient httpClient;

    public ExportToHttpResolver(SpringELExpressionService expressionService, HttpClient httpClient) {
        super(expressionService);
        this.httpClient = httpClient;
    }

    @Override
    public String getName() {
        return "export_to_http";
    }

    @SuppressWarnings("unchecked")
    @Override
    public void resolve(SourceEntity source, TransferEntity input, TransferEntity target, Object config, Map<String, Object> rootData) throws Exception {
        if (config == null) return;
        checkConfigType(config, Map.class, "Map<String, Object>");
        Map<String, Object> cfg = (Map<String, Object>) config;

        String url = (String) cfg.get("url");
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException("export_to_http requires 'url'");
        }
        url = String.valueOf(expressionService.executeExpression(url, true));

        String method = String.valueOf(cfg.getOrDefault("method", "POST")).toUpperCase();
        long timeoutMillis = cfg.get("timeout_ms") == null ? 5000 : ((Number) cfg.get("timeout_ms")).longValue();

        Object bodyConfig = cfg.get("body");
        String body;
        if (bodyConfig == null) {
            body = GeneralTools.GSON().toJson(input.getData());
        } else if (bodyConfig instanceof String expression) {
            Object value = expressionService.executeExpression(expression, true);
            body = value instanceof CharSequence ? value.toString() : GeneralTools.GSON().toJson(value);
        } else {
            body = GeneralTools.GSON().toJson(bodyConfig);
        }

        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMillis(timeoutMillis))
                .header("Content-Type", String.valueOf(cfg.getOrDefault("content_type", "application/json")));

        if (cfg.get("headers") instanceof Map<?, ?> headers) {
            headers.forEach((k, v) -> builder.header(String.valueOf(k), String.valueOf(v)));
        }

        builder.method(method, HttpRequest.BodyPublishers.ofByteArray(body.getBytes(StandardCharsets.UTF_8)));
        HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() >= 300) {
            throw new IllegalStateException(String.format(
                    "export_to_http failed, url: %s, status: %d, body: %s", url, response.statusCode(), response.body()));
        }
        log.debug("send http request success, url: {}, status: {}", url, response.statusCode());
    }

}
