package ink.windlively.dataflow.server.audit;

/**
 * 当前请求的操作人上下文, 由 {@code ApiKeyFilter} 从 X-Operator 请求头写入
 */
public final class AuditContext {

    private static final ThreadLocal<String> OPERATOR = ThreadLocal.withInitial(() -> "anonymous");

    private AuditContext() {
    }

    public static String currentOperator() {
        return OPERATOR.get();
    }

    public static void setOperator(String operator) {
        OPERATOR.set(operator == null || operator.isBlank() ? "anonymous" : operator);
    }

    public static void clear() {
        OPERATOR.remove();
    }

}
