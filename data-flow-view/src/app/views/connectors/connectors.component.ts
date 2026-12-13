import {Component, inject, OnInit, signal, ChangeDetectionStrategy} from '@angular/core';
import {HttpClient} from '@angular/common/http';
import {AppService} from '../../service/app.service';
import {IconComponent} from '../../icon.component';
import {ConnectorCatalog} from '../../model/connector';

@Component({
  selector: 'app-connectors',
  imports: [IconComponent],
  template: `
    <section class="heading">
      <div><h1>接入管理</h1><p>查看当前可用的数据源、消息队列与数据出口</p></div>
      <div class="actions"><button (click)="load()" [disabled]="loading()">刷新目录</button></div>
    </section>
    @if (error()) { <div class="notice" role="alert">{{error()}}</div> }
    <section class="cards">
      <article class="panel">
        <div class="panel-head"><h2><flow-icon name="database"/>数据源</h2><span>{{catalog()?.dataSources?.length || 0}}</span></div>
        @for (name of catalog()?.dataSources || []; track name) {
          <div class="item"><b>{{name}}</b><small>JDBC 连接池</small></div>
        } @empty { <div class="empty">{{loading() ? '正在读取…' : '未配置数据源'}}</div> }
      </article>
      <article class="panel">
        <div class="panel-head"><h2><flow-icon name="server"/>消息队列</h2><span>{{catalog()?.mqInstances?.length || 0}}</span></div>
        @for (mq of catalog()?.mqInstances || []; track mq.name) {
          <div class="item"><b>{{mq.name}}</b><small>{{mq.type}}</small></div>
        } @empty { <div class="empty">{{loading() ? '正在读取…' : '未配置 MQ 实例'}}</div> }
      </article>
      <article class="panel">
        <div class="panel-head"><h2><flow-icon name="bolt"/>数据出口</h2><span>{{catalog()?.sinks?.length || 0}}</span></div>
        @for (sink of catalog()?.sinks || []; track sink) {
          <div class="item"><b>{{sink}}</b><small>可在节点配置中引用</small></div>
        } @empty { <div class="empty">{{loading() ? '正在读取…' : '暂无出口'}}</div> }
      </article>
    </section>
    <section class="panel resolvers">
      <div class="panel-head"><h2><flow-icon name="code"/>节点处理器</h2><p>按 resolve_order 顺序执行</p></div>
      <div class="chips">
        @for (name of catalog()?.resolvers || []; track name) { <span>{{name}}</span> }
      </div>
    </section>
  `,
  changeDetection: ChangeDetectionStrategy.Eager,
  styles: [`
    .cards { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 14px; margin-bottom: 16px; }
    .panel-head h2 { display: flex; align-items: center; gap: 8px; }
    .panel-head flow-icon { color: var(--blue); width: 16px; height: 16px; }
    .panel-head span { color: var(--muted); font-size: 11px; font-weight: 600; padding: 2px 8px; border-radius: 999px; background: var(--surface-2); border: 1px solid var(--line); font-variant-numeric: tabular-nums; }
    .item { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 13px 20px; border-top: 1px solid var(--line); transition: background 0.12s ease; }
    .item:hover { background: var(--surface-2); }
    .item b { overflow-wrap: anywhere; font-weight: 550; color: var(--ink); }
    small { color: var(--muted); font-size: 12px; white-space: nowrap; }
    .resolvers .panel-head p { font-size: 12px; }
    .chips { display: flex; flex-wrap: wrap; gap: 8px; padding: 0 20px 20px; }
    .chips span { padding: 5px 11px; border-radius: 8px; background: var(--surface-2); border: 1px solid var(--line); font: 11.5px ui-monospace, SFMono-Regular, Menlo, monospace; color: var(--ink); }
    @media (max-width: 900px) { .cards { grid-template-columns: 1fr; } }
  `]
})
export class ConnectorsComponent implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly app = inject(AppService);
  readonly catalog = signal<ConnectorCatalog | null>(null);
  readonly loading = signal(false);
  readonly error = signal('');

  ngOnInit() {
    this.load();
  }

  load() {
    if (this.loading()) return;
    this.loading.set(true);
    this.error.set('');
    this.http.get<ConnectorCatalog>('/connectors').subscribe({
      next: value => {
        this.catalog.set(value);
        this.loading.set(false);
      },
      error: reason => {
        this.error.set(this.app.errorText(reason));
        this.loading.set(false);
      }
    });
  }
}
