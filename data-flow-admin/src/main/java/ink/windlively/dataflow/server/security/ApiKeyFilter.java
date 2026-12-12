package ink.windlively.dataflow.server.security;

import ink.windlively.dataflow.server.audit.AuditContext;
import org.apache.commons.lang3.StringUtils;
import org.springframework.lang.NonNull;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;

/**
 * 管理接口鉴权: 配置了 data-flow.security.api-key 后, 管理/监控接口必须携带 X-API-Key 请求头;
 * 同时从 X-Operator 请求头记录操作人, 供审计日志使用
 */
public class ApiKeyFilter extends OncePerRequestFilter {

    private static final Set<String> PROTECTED_PREFIXES = Set.of(
            "/flow-config", "/monitor", "/connectors", "/audit", "/datasources"
    );

    /** 与鉴权判断使用同一份前缀, 避免过滤器注册与校验范围不一致 */
    public static String[] protectedUrlPatterns() {
        return PROTECTED_PREFIXES.stream().map(prefix -> prefix + "/*").toArray(String[]::new);
    }

    private final String apiKey;

    public ApiKeyFilter(String apiKey) {
        this.apiKey = apiKey;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws ServletException, IOException {
        String operator = request.getHeader("X-Operator");
        AuditContext.setOperator(operator);
        try {
            if (StringUtils.isNotBlank(apiKey) && isProtected(request.getServletPath())) {
                String key = request.getHeader("X-API-Key");
                if (!apiKey.equals(key)) {
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write("{\"code\":\"A0401\",\"success\":false,\"msg\":\"invalid api key\"}");
                    return;
                }
                if (StringUtils.isBlank(operator)) {
                    AuditContext.setOperator("api-key");
                }
            }
            filterChain.doFilter(request, response);
        } finally {
            AuditContext.clear();
        }
    }

    private boolean isProtected(String path) {
        return PROTECTED_PREFIXES.stream().anyMatch(path::startsWith);
    }

}
