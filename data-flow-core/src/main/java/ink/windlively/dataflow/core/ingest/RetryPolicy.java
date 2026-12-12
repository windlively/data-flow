package ink.windlively.dataflow.core.ingest;

/** 固定间隔重试策略 */
public record RetryPolicy(int maxAttempts, long backoffMillis) {

    public RetryPolicy {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be positive");
        }
        if (backoffMillis < 0) {
            throw new IllegalArgumentException("backoffMillis must not be negative");
        }
    }

    public static RetryPolicy noRetry() {
        return new RetryPolicy(1, 0);
    }

    public void run(CheckedRunnable action) throws Exception {
        for (int attempt = 1; ; attempt++) {
            try {
                action.run();
                return;
            } catch (Exception ex) {
                if (attempt >= maxAttempts || ex instanceof InterruptedException) {
                    throw ex;
                }
                if (backoffMillis > 0) {
                    try {
                        Thread.sleep(backoffMillis);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        interrupted.addSuppressed(ex);
                        throw interrupted;
                    }
                }
            }
        }
    }

    @FunctionalInterface
    public interface CheckedRunnable {
        void run() throws Exception;
    }
}
