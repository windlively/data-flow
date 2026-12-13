import {Component, computed, inject, Input, OnDestroy, OnChanges, ChangeDetectionStrategy} from '@angular/core';
import {HttpClient} from '@angular/common/http';
import {defer, repeat, retry, Subscription, timer} from 'rxjs';
import {webSocket} from 'rxjs/webSocket';
import {NgxEchartsDirective} from 'ngx-echarts';
import type {EChartsOption} from 'echarts';
import {AppStatusData, Counts, rate, total} from '../../model/app-status-data';
import {ThemeService} from '../../service/theme.service';

function chart(labels: string[], line = false, dark = false): EChartsOption {
  const label = dark ? '#9ca0aa' : '#858892';
  const gridLine = dark ? '#25272e' : '#ededf2';
  const hatch = {
    symbol: 'rect',
    dashArrayX: [1, 0],
    dashArrayY: [2, 3],
    rotation: Math.PI / 4,
    color: dark ? 'rgba(255,255,255,0.2)' : 'rgba(255,255,255,0.5)'
  };
  return {
    color: ['#2563eb', '#0f9162', '#dc2626'],
    animation: false,
    tooltip: {
      trigger: 'axis',
      confine: true,
      backgroundColor: dark ? '#18191e' : '#ffffff',
      borderColor: dark ? '#343741' : '#e5e5ec',
      borderWidth: 1,
      textStyle: {color: dark ? '#f3f4f6' : '#141417', fontSize: 12}
    },
    legend: {
      top: 4,
      left: 16,
      icon: 'circle',
      itemWidth: 7,
      itemHeight: 7,
      itemGap: 16,
      textStyle: {color: dark ? '#9ca0aa' : '#686b74', fontSize: 12}
    },
    toolbox: {right: 16, feature: {saveAsImage: {title: '保存图片'}}},
    grid: {left: 48, right: 24, top: 46, bottom: 42},
    xAxis: line
      ? {type: 'time', axisLine: {show: false}, axisTick: {show: false}, axisLabel: {color: label, fontSize: 11}}
      : {type: 'category', axisLine: {show: false}, axisTick: {show: false}, axisLabel: {color: label, fontSize: 11, width: 145, overflow: 'truncate'}},
    yAxis: {
      type: 'value',
      min: 0,
      axisLabel: {color: label, fontSize: 11},
      splitLine: {lineStyle: {color: gridLine, type: 'dashed'}}
    },
    series: labels.map(name => line
      ? {name, type: 'line', smooth: 0.25, showSymbol: false, lineStyle: {width: 2}, data: []}
      : {name, type: 'bar', barMaxWidth: 26, itemStyle: {borderRadius: [6, 6, 0, 0], decal: hatch}, data: []})
  };
}

function bars(...counts: Counts[]): EChartsOption {
  const keys = [...new Set(counts.flatMap(item => Object.keys(item)))].sort();
  return {
    xAxis: {data: keys},
    series: counts.map(item => ({data: keys.map(key => item[key] ?? 0)}))
  };
}

@Component({
  selector: 'statistics-template',
  imports: [NgxEchartsDirective],
  template: `
    <div class="status" role="status">{{status}}</div>
    @if (data && !emptyData) {
      <div class="metrics">
        <div class="panel"><span>已接收消息</span><strong>{{total(data.msgReceivedCount)}}</strong></div>
        <div class="panel"><span>已处理消息</span><strong>{{total(data.msgProcessedCount)}}</strong></div>
        <div class="panel"><span>数据流成功</span><strong class="ok">{{total(data.successfulCount)}}</strong></div>
        <div class="panel"><span>数据流失败</span><strong [class.failed]="total(data.failureCount)">{{total(data.failureCount)}}</strong></div>
      </div>
      <div class="charts">
        @if (instance.active) {
          <section class="panel wide">
            <div class="panel-head"><h2>处理速率 <small>次 / 秒</small></h2></div>
            <div echarts [options]="speed()" [merge]="speedData"></div>
          </section>
        }
        <section class="panel">
          <div class="panel-head"><h2>源表消息量</h2></div>
          <div echarts [options]="messages()" [merge]="messageData"></div>
        </section>
        <section class="panel">
          <div class="panel-head"><h2>数据流执行量</h2></div>
          <div echarts [options]="flows()" [merge]="flowData"></div>
        </section>
      </div>
    } @else if (emptyData) { <div class="panel empty">暂无消费记录</div> }
  `,
  changeDetection: ChangeDetectionStrategy.Eager,
  styles: [`
    .status { color: var(--muted); margin: 0 0 14px; font-size: 12px; display: inline-flex; align-items: center; gap: 6px; padding: 4px 11px; border-radius: 999px; background: var(--surface); border: 1px solid var(--line); }
    .metrics, .charts { display: grid; gap: 14px; grid-template-columns: repeat(4, minmax(0, 1fr)); }
    .metrics .panel { color: var(--muted); padding: 18px 20px; font-size: 12.5px; font-weight: 500; }
    strong { display: block; color: var(--ink); font-size: 30px; font-weight: 600; letter-spacing: -0.035em; line-height: 1.1; margin-top: 10px; font-variant-numeric: tabular-nums; }
    .ok { color: var(--green); }
    .failed { color: var(--red); }
    .charts { grid-template-columns: repeat(2, minmax(0, 1fr)); margin-top: 16px; }
    .wide { grid-column: 1 / -1; }
    .panel-head { padding-bottom: 6px; }
    small { font-weight: 400; color: var(--faint); font-size: 12px; margin-left: 4px; }
    [echarts] { height: 280px; }
    @media (max-width: 800px) {
      .metrics { grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; }
      .charts { grid-template-columns: minmax(0, 1fr); }
      strong { font-size: 24px; }
    }
  `]
})
export class StatisticsTemplateComponent implements OnChanges, OnDestroy {
  @Input({required: true}) instance!: {name: string; active: boolean};
  private readonly http = inject(HttpClient);
  private readonly theme = inject(ThemeService);
  private subscription?: Subscription;
  private samples: number[][] = [];
  readonly total = total;
  private readonly dark = computed(() => this.theme.theme() === 'dark');
  readonly speed = computed(() => chart(['数据流成功', '已处理消息'], true, this.dark()));
  readonly messages = computed(() => chart(['接收', '处理'], false, this.dark()));
  readonly flows = computed(() => chart(['流入', '成功', '失败'], false, this.dark()));
  speedData: EChartsOption = {};
  messageData: EChartsOption = {};
  flowData: EChartsOption = {};
  data?: AppStatusData;
  status = '';
  emptyData = false;

  ngOnChanges(): void {
    this.subscription?.unsubscribe();
    this.samples = [];
    this.speedData = {};
    this.data = undefined;
    this.emptyData = false;
    this.status = '正在获取监控数据…';
    const name = encodeURIComponent(this.instance.name);
    const protocol = location.protocol === 'https:' ? 'wss:' : 'ws:';
    const url = `${protocol}//${location.host}/data-flow/ws/monitor/status-data/${name}`;
    const reconnect = () => {
      this.status = '实时连接已断开，正在重连…';
      return timer(3000);
    };
    const stream = this.instance.active
      ? defer(() => webSocket<AppStatusData>(url)).pipe(retry({delay: reconnect}), repeat({delay: reconnect}))
      : this.http.get<AppStatusData>('/monitor/status-data/' + name);
    this.subscription = stream.subscribe({
      next: data => this.refresh(data),
      error: () => this.status = '读取监控数据失败，请刷新实例'
    });
  }

  refresh(data: AppStatusData): void {
    const previous = this.data;
    this.data = data;
    this.emptyData = !data || !Object.keys(data.msgReceivedCount).length;
    if (!data) {
      this.status = '未找到实例数据';
      return;
    }
    this.status = (this.instance.active ? '实时更新' : '离线快照') + ' · ' + new Date(data.timestamp).toLocaleTimeString();
    if (previous && data.timestamp > previous.timestamp) {
      const elapsed = data.timestamp - previous.timestamp;
      this.samples.push([data.timestamp, rate(data.successfulCount, previous.successfulCount, elapsed),
        rate(data.msgProcessedCount, previous.msgProcessedCount, elapsed)]);
      if (this.samples.length > 60) this.samples.shift();
      this.speedData = {
        xAxis: {min: data.timestamp - 60000, max: data.timestamp, axisLabel: {formatter: '{HH}:{mm}:{ss}', hideOverlap: true}},
        series: [1, 2].map(i => ({data: this.samples.map(row => [row[0], row[i]])}))
      };
    }
    this.messageData = bars(data.msgReceivedCount, data.msgProcessedCount);
    this.flowData = bars(data.inflowCount, data.successfulCount, data.failureCount);
  }

  ngOnDestroy(): void {
    this.subscription?.unsubscribe();
  }
}
