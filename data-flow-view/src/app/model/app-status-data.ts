export type Counts = Record<string, number>;

export interface AppStatusData {
  msgReceivedCount: Counts;
  msgProcessedCount: Counts;
  inflowCount: Counts;
  successfulCount: Counts;
  failureCount: Counts;
  timestamp: number;
}

export function total(counts: Counts): number {
  return Object.values(counts).reduce((sum, value) => sum + value, 0);
}

export function rate(current: Counts, previous: Counts, elapsedMs: number): number {
  if (elapsedMs <= 0) return 0;
  const delta = Object.entries(current).reduce((sum, [key, value]) =>
    sum + Math.max(0, value - (previous[key] ?? 0)), 0);
  return Math.round(delta * 100000 / elapsedMs) / 100;
}
