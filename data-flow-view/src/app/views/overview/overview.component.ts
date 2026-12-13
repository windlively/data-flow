import {DatePipe, DecimalPipe} from '@angular/common';
import {Component, computed, inject, signal, ChangeDetectionStrategy} from '@angular/core';
import {RouterLink} from '@angular/router';
import {NgxEchartsDirective, provideEchartsCore} from 'ngx-echarts';
import type {EChartsOption} from 'echarts';
import {IconComponent} from '../../icon.component';
import {Overview, Sample, summarize} from '../../model/execution';
import {AppService} from '../../service/app.service';
import {diagnostics} from '../../service/diagnostics';
import {ThemeService} from '../../service/theme.service';
import {ExecutionTableComponent} from '../executions/execution-table.component';

const colors = ['#2563eb', '#0f9162', '#60a5fa', '#e5922b', '#db5c83', '#9ca3af'];

function distribution(flows: Record<string, number>, count: number) {
  if (!count) return [];
  const entries = Object.entries(flows).sort(([a, x], [b, y]) => y - x || a.localeCompare(b));
  const groups = entries.filter(([key]) => key !== '其他').slice(0, 5);
  const remaining = count - groups.reduce((sum, [, n]) => sum + n, 0);
  if (remaining > 0) groups.push(['其他', remaining]);
  let offset = 0;
  return groups.map(([name, value], index) => {
    const share = value / count;
    const arc = {name, value, share, color: colors[index], offset};
    offset += share * 100;
    return arc;
  });
}

function trends(samples: Sample[], dark: boolean): EChartsOption {
  const points = samples.map(sample => summarize([sample]));
  const label = dark ? '#9ca0aa' : '#858892';
  const gridLine = dark ? '#25272e' : '#ededf2';
  const primary = dark ? '#60a5fa' : '#2563eb';
  const secondary = dark ? '#34d399' : '#0f9162';

  return {
    animation: false,
    grid: {left: 40, right: 44, top: 44, bottom: 30},
    color: [primary, secondary],
    legend: {
      top: 0,
      left: 4,
      icon: 'circle',
      itemGap: 18,
      itemHeight: 7,
      itemWidth: 7,
      textStyle: {color: dark ? '#9ca0aa' : '#686b74', fontSize: 12}
    },
    tooltip: {
      trigger: 'axis',
      confine: true,
      backgroundColor: dark ? '#18191e' : '#ffffff',
      borderColor: dark ? '#343741' : '#e5e5ec',
      borderWidth: 1,
      textStyle: {color: dark ? '#f3f4f6' : '#141417', fontSize: 12},
      axisPointer: {
        type: 'line',
        lineStyle: {color: dark ? '#4b5563' : '#d1d5db', width: 1, type: 'dashed'}
      }
    },
    xAxis: {
      type: 'category',
      boundaryGap: false,
      axisLine: {show: false},
      axisTick: {show: false},
      axisLabel: {color: label, fontSize: 11, margin: 14, hideOverlap: true, interval: Math.max(0, Math.ceil(samples.length / 5) - 1)},
      data: samples.map(sample => new Date(sample.timestamp).toTimeString().slice(0, 8))
    },
    yAxis: [
      {
        type: 'value',
        min: 0,
        max: ({max}) => Math.max(4, Math.ceil(max * 1.25)),
        minInterval: 1,
        splitNumber: 4,
        axisLabel: {color: label, fontSize: 11},
        splitLine: {lineStyle: {color: gridLine, type: 'dashed'}}
      },
      {
        type: 'value',
        min: 0,
        max: ({max}) => max > 0 ? +(max * 1.25).toFixed(2) : 1,
        splitNumber: 4,
        axisLabel: {color: label, fontSize: 11},
        splitLine: {show: false},
        alignTicks: true
      }
    ],
    series: [
      {
        name: '吞吐量 (次/s)',
        type: 'line',
        smooth: 0.28,
        showSymbol: false,
        symbolSize: 6,
        lineStyle: {width: 2, color: primary},
        areaStyle: {
          color: {
            type: 'linear',
            x: 0, y: 0, x2: 0, y2: 1,
            colorStops: [
              {offset: 0, color: dark ? 'rgba(96, 165, 250, 0.20)' : 'rgba(37, 99, 235, 0.12)'},
              {offset: 1, color: dark ? 'rgba(96, 165, 250, 0.0)' : 'rgba(37, 99, 235, 0.0)'}
            ]
          }
        },
        data: points.map(p => p.count)
      },
      {
        name: '平均耗时 (ms)',
        type: 'line',
        yAxisIndex: 1,
        smooth: 0.28,
        showSymbol: false,
        symbolSize: 6,
        lineStyle: {width: 2, color: secondary},
        areaStyle: {
          color: {
            type: 'linear',
            x: 0, y: 0, x2: 0, y2: 1,
            colorStops: [
              {offset: 0, color: dark ? 'rgba(52, 211, 153, 0.14)' : 'rgba(15, 145, 98, 0.08)'},
              {offset: 1, color: dark ? 'rgba(52, 211, 153, 0.0)' : 'rgba(15, 145, 98, 0.0)'}
            ]
          }
        },
        data: points.map(p => p.latency === null ? null : +p.latency.toFixed(3))
      }
    ]
  };
}

@Component({
  imports: [DatePipe, DecimalPipe, RouterLink, NgxEchartsDirective, ExecutionTableComponent, IconComponent],
  providers: [provideEchartsCore({echarts: () => import('../monitor/charts')})],
  templateUrl: './overview.component.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './overview.component.css'
})
export class OverviewComponent {
  private readonly theme = inject(ThemeService);
  readonly app = inject(AppService);
  readonly windows = [1, 5, 15];
  readonly minutes = signal(1);
  readonly source = diagnostics<Overview>('overview', () => ({seconds: this.minutes() * 60}));
  readonly samples = computed(() => this.source.data()?.samples ?? []);
  readonly stats = computed(() => summarize(this.samples()));
  readonly dark = computed(() => this.theme.theme() === 'dark');
  readonly baseChart = computed(() => trends([], this.dark()));
  readonly graph = computed(() => {
    const {series, xAxis} = trends(this.samples(), this.dark());
    return {series, xAxis};
  });
  readonly parts = computed(() => distribution(this.source.data()?.flows ?? {}, this.stats().count));
  readonly activeFlowCount = computed(() => Object.keys(this.source.data()?.flows ?? {}).length);
  readonly peakThroughput = computed(() =>
    this.samples().reduce((max, s) => Math.max(max, s.success + s.filtered + s.failed), 0));
  readonly topFlow = computed(() => this.parts().find(p => p.name !== '其他') ?? this.parts()[0] ?? null);
  readonly latencyTone = computed(() => {
    const ms = this.stats().latency;
    if (ms === null) return {label: '待采样', cls: 'neutral'};
    if (ms < 20) return {label: '低延迟', cls: 'good'};
    if (ms < 100) return {label: '正常', cls: 'warn'};
    return {label: '偏高', cls: 'bad'};
  });
  readonly healthTone = computed(() => {
    const rate = this.stats().successRate;
    if (rate === null) return {label: '空闲', cls: 'neutral'};
    if (rate >= 99) return {label: '健康', cls: 'good'};
    if (rate >= 95) return {label: '波动', cls: 'warn'};
    return {label: '告警', cls: 'bad'};
  });
  readonly spotlight = computed(() => {
    const s = this.stats();
    const top = this.topFlow();
    if (s.failed > 0) {
      return {
        badge: '发现异常',
        hero: `${s.failed}`,
        unit: '次失败',
        title: `近 ${this.minutes()} 分钟内检测到执行失败`,
        desc: `当前成功率 ${s.successRate === null ? '—' : s.successRate.toFixed(1) + '%'}，建议立即排查异常链路与目标连接状态。`,
        cta: '查看失败记录',
        link: '/executions',
        params: {outcome: 'FAILED'}
      };
    }
    if (top && s.count > 0) {
      return {
        badge: '流量聚焦',
        hero: `${(top.share * 100).toFixed(1)}%`,
        unit: '流量占比',
        title: `${top.name} 为当前最活跃数据流`,
        desc: `窗口内累计处理 ${top.value.toLocaleString()} 次，整体平均耗时 ${s.latency === null ? '—' : s.latency.toFixed(2) + ' ms'}，零失败运行。`,
        cta: '查看执行明细',
        link: '/executions',
        params: {flow: top.name}
      };
    }
    return {
      badge: '运行状态',
      hero: `${this.app.flows().length}`,
      unit: '条已配置',
      title: '当前窗口暂无新的数据流执行',
      desc: '实例已就绪，可通过拓扑视图检查源表链路或配置新的数据流规则。',
      cta: '查看数据流拓扑',
      link: '/flow-list',
      params: {}
    };
  });
}
