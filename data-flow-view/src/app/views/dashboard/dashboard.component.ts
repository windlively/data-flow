import {DatePipe, DecimalPipe} from '@angular/common';
import {HttpClient} from '@angular/common/http';
import {Component, computed, HostListener, inject, OnInit, signal, ChangeDetectionStrategy} from '@angular/core';
import {RouterLink} from '@angular/router';
import {catchError, forkJoin, of} from 'rxjs';
import {IconComponent} from '../../icon.component';
import {DataSourceList} from '../../model/datasource';
import {Execution, Overview, Sample, summarize} from '../../model/execution';
import {AppService} from '../../service/app.service';
import {diagnostics} from '../../service/diagnostics';

interface PulseColumn {
  label: string;
  count: number;
  failed: number;
  filtered: number;
  latencyMs: number | null;
  dots: number;
  isLatest: boolean;
}

interface FlowCard {
  name: string;
  count: number;
  share: number;
  color: string;
  namespace: string;
  avgMs: number | null;
  failed: number;
  tag: string;
  tagTone: 'good' | 'warn' | 'bad' | 'neutral';
  sparkPath: string;
  sparkArea: string;
}

const palette = ['#2563eb', '#0f9162', '#6d28d9', '#d97706', '#dc2626', '#6b7280'];
const DOT_ROWS = 10;
const PULSE_COLS = 28;

function buildSparkline(values: number[]): {path: string; area: string} {
  if (values.length < 2) {
    return {path: 'M 2 22 L 86 22', area: 'M 2 22 L 86 22 L 86 34 L 2 34 Z'};
  }
  const w = 88;
  const h = 34;
  const padY = 4;
  const min = Math.min(...values);
  const max = Math.max(...values);
  const span = max - min || 1;
  const step = (w - 4) / (values.length - 1);
  const pts = values.map((v, i) => {
    const x = +(2 + i * step).toFixed(1);
    const y = +(h - padY - ((v - min) / span) * (h - padY * 2)).toFixed(1);
    return [x, y] as const;
  });
  const path = pts.map(([x, y], i) => `${i === 0 ? 'M' : 'L'} ${x} ${y}`).join(' ');
  const area = `${path} L ${pts[pts.length - 1][0]} ${h} L ${pts[0][0]} ${h} Z`;
  return {path, area};
}

function buildPulse(samples: Sample[]): PulseColumn[] {
  if (!samples.length) return [];
  const bucketSize = Math.max(1, Math.ceil(samples.length / PULSE_COLS));
  const raw: {label: string; count: number; failed: number; filtered: number; durationMicros: number}[] = [];
  for (let i = 0; i < samples.length; i += bucketSize) {
    const slice = samples.slice(i, i + bucketSize);
    let count = 0, failed = 0, filtered = 0, durationMicros = 0;
    for (const s of slice) {
      count += s.success + s.filtered + s.failed;
      failed += s.failed;
      filtered += s.filtered;
      durationMicros += s.durationMicros;
    }
    const ts = slice[slice.length - 1].timestamp;
    raw.push({
      label: new Date(ts).toTimeString().slice(0, 8),
      count,
      failed,
      filtered,
      durationMicros
    });
  }
  const maxCount = Math.max(1, ...raw.map(r => r.count));
  return raw.map((r, idx) => ({
    label: r.label,
    count: r.count,
    failed: r.failed,
    filtered: r.filtered,
    latencyMs: r.count ? r.durationMicros / r.count / 1000 : null,
    dots: r.count ? Math.max(1, Math.round((r.count / maxCount) * DOT_ROWS)) : 0,
    isLatest: idx === raw.length - 1
  }));
}

@Component({
  selector: 'app-dashboard',
  imports: [DatePipe, DecimalPipe, RouterLink, IconComponent],
  templateUrl: './dashboard.component.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './dashboard.component.css'
})
export class DashboardComponent implements OnInit {
  private readonly http = inject(HttpClient);
  readonly app = inject(AppService);

  readonly windows = [1, 5, 15];
  readonly minutes = signal(1);
  readonly dotRows = Array.from({length: DOT_ROWS}, (_, i) => DOT_ROWS - i);
  readonly immersive = signal(false);

  readonly source = diagnostics<Overview>('overview', () => ({seconds: this.minutes() * 60}));
  readonly samples = computed(() => this.source.data()?.samples ?? []);
  readonly stats = computed(() => summarize(this.samples()));
  readonly recent = computed<Execution[]>(() => this.source.data()?.recent ?? []);

  readonly instances = signal<{name: string; active: boolean}[]>([]);
  readonly datasources = signal<DataSourceList | null>(null);

  readonly onlineInstances = computed(() => this.instances().filter(i => i.active).length);
  readonly totalInstances = computed(() => this.instances().length);
  readonly runningDatasources = computed(() => {
    const ds = this.datasources();
    if (!ds) return 0;
    return ds.managed.filter(m => m.enabled && m.applied && !m.error).length + ds.builtIn.length;
  });

  readonly successCount = computed(() => Math.max(0, this.stats().count - this.stats().failed - this.stats().filtered));
  readonly peakThroughput = computed(() =>
    this.samples().reduce((max, s) => Math.max(max, s.success + s.filtered + s.failed), 0));

  readonly latestThroughput = computed(() => {
    const list = this.samples();
    if (!list.length) return 0;
    const last = list[list.length - 1];
    return last.success + last.filtered + last.failed;
  });

  readonly throughputDelta = computed(() => {
    const avg = this.stats().throughput;
    const cur = this.latestThroughput();
    if (avg <= 0) return {text: '待采样', tone: 'neutral' as const};
    const pct = ((cur - avg) / avg) * 100;
    if (Math.abs(pct) < 3) return {text: '与均值持平', tone: 'good' as const};
    return {
      text: `${pct > 0 ? '+' : ''}${pct.toFixed(0)}% 较均值`,
      tone: pct > 0 ? 'good' as const : 'warn' as const
    };
  });

  readonly p95Latency = computed(() => {
    const rows = this.recent();
    if (!rows.length) return null;
    const sorted = rows.map(r => r.durationMicros / 1000).sort((a, b) => a - b);
    const idx = Math.min(sorted.length - 1, Math.floor(sorted.length * 0.95));
    return sorted[idx];
  });

  readonly pulseColumns = computed(() => buildPulse(this.samples()));
  readonly midPulseLabel = computed(() => {
    const cols = this.pulseColumns();
    return cols.length > 2 ? cols[Math.floor(cols.length / 2)].label : '';
  });

  readonly flowDrivers = computed(() => {
    const flows = this.source.data()?.flows ?? {};
    const total = this.stats().count;
    const flowMeta = new Map(this.app.flows().map(f => [f._id, `${f.schema}.${f.name}`]));
    return Object.entries(flows)
      .sort(([a, x], [b, y]) => y - x || a.localeCompare(b))
      .slice(0, 5)
      .map(([name, value], index) => ({
        name,
        value,
        share: total ? (value / total) * 100 : 0,
        namespace: flowMeta.get(name) ?? '实时数据流',
        color: palette[index % palette.length]
      }));
  });

  readonly flowCards = computed<FlowCard[]>(() => {
    const drivers = this.flowDrivers().slice(0, 4);
    const recent = this.recent();
    return drivers.map((d, idx) => {
      const matched = recent.filter(r => r.flow === d.name).slice(0, 14).reverse();
      const latencies = matched.map(r => r.durationMicros / 1000);
      const avgMs = latencies.length ? latencies.reduce((a, b) => a + b, 0) / latencies.length : null;
      const failed = matched.filter(r => r.outcome === 'FAILED').length;
      const spark = buildSparkline(latencies.length >= 2 ? latencies : [avgMs ?? 0, avgMs ?? 0]);
      let tag = '平稳';
      let tagTone: FlowCard['tagTone'] = 'good';
      if (failed > 0) {
        tag = `${failed} 失败`;
        tagTone = 'bad';
      } else if (d.share >= 35) {
        tag = '主力流量';
        tagTone = 'warn';
      } else if (!matched.length) {
        tag = '低频';
        tagTone = 'neutral';
      }
      return {
        name: d.name,
        count: d.value,
        share: d.share,
        color: palette[idx % palette.length],
        namespace: d.namespace,
        avgMs,
        failed,
        tag,
        tagTone,
        sparkPath: spark.path,
        sparkArea: spark.area
      };
    });
  });

  readonly recentSlice = computed(() => this.recent().slice(0, 6));

  ngOnInit(): void {
    this.loadMeta();
  }

  loadMeta(): void {
    forkJoin({
      all: this.http.get<string[]>('/monitor/all-instance').pipe(catchError(() => of([] as string[]))),
      active: this.http.get<string[]>('/monitor/active-instance').pipe(catchError(() => of([] as string[]))),
      ds: this.http.get<DataSourceList>('/datasources').pipe(catchError(() => of(null)))
    }).subscribe(({all, active, ds}) => {
      const online = new Set(active);
      this.instances.set([...new Set([...active, ...all])].map(name => ({name, active: online.has(name)})));
      this.datasources.set(ds);
    });
  }

  refreshAll(): void {
    this.source.refresh();
    this.loadMeta();
  }

  togglePause(): void {
    this.source.paused.update(v => !v);
  }

  toggleImmersive(): void {
    const next = !this.immersive();
    this.immersive.set(next);
    if (next && document.documentElement.requestFullscreen && !document.fullscreenElement) {
      document.documentElement.requestFullscreen().catch(() => {});
    } else if (!next && document.fullscreenElement) {
      document.exitFullscreen().catch(() => {});
    }
  }

  @HostListener('document:fullscreenchange')
  onFullscreenChange(): void {
    if (!document.fullscreenElement && this.immersive()) {
      this.immersive.set(false);
    }
  }

  @HostListener('document:keydown.escape')
  onEscape(): void {
    if (this.immersive()) this.immersive.set(false);
  }
}
