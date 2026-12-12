export type Outcome = 'SUCCESS' | 'FILTERED' | 'FAILED' | 'SKIPPED';
export const outcomes = {SUCCESS: '成功', FILTERED: '已过滤', FAILED: '失败', SKIPPED: '跳过异常'};

interface Timing {
  durationMicros: number;
  outcome: Outcome;
  errorType?: string;
}
export interface Execution extends Timing {
  traceId: string;
  flow: string;
  namespace: string;
  timestamp: number;
  steps: (Timing & {node: string; resolver?: string; errorCode?: string})[];
}

export interface ExecutionResults {
  timestamp: number;
  retained: number;
  matches: number;
  items: Execution[];
}

export interface Sample {
  timestamp: number;
  success: number;
  filtered: number;
  failed: number;
  durationMicros: number;
}

export interface Overview {
  timestamp: number;
  samples: Sample[];
  flows: Record<string, number>;
  recent: Execution[];
}

export function summarize(samples: Sample[]) {
  let count = 0, failed = 0, filtered = 0, duration = 0;
  for (const sample of samples) {
    count += sample.success + sample.failed + sample.filtered;
    failed += sample.failed;
    filtered += sample.filtered;
    duration += sample.durationMicros;
  }
  return {
    count, failed, filtered,
    throughput: samples.length ? count / samples.length : 0,
    latency: count ? duration / count / 1000 : null,
    successRate: count ? (count - failed - filtered) * 100 / count : null
  };
}
