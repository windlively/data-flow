export interface AuditEntry {
  time: number;
  operator?: string;
  action: string;
  target?: string;
  detail?: string;
}
