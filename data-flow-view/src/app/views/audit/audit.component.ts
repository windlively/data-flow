import {DatePipe} from '@angular/common';
import {Component, computed, inject, OnInit, signal, ChangeDetectionStrategy} from '@angular/core';
import {HttpClient} from '@angular/common/http';
import {AppService} from '../../service/app.service';
import {AuditEntry} from '../../model/audit';

@Component({
  selector: 'app-audit',
  imports: [DatePipe],
  template: `
    <section class="heading">
      <div><h1>操作审计</h1><p>配置变更与重载记录，保留最近 {{limit()}} 条</p></div>
      <div class="actions">
        <input type="search" class="search" placeholder="搜索操作、目标或操作人" aria-label="搜索审计"
               [value]="query()" (input)="query.set(search.value)" #search>
        <select class="search" [value]="limit()" (change)="changeLimit($event)" aria-label="审计条数">
          <option value="50">50 条</option><option value="100">100 条</option><option value="200">200 条</option>
        </select>
        <button (click)="load()" [disabled]="loading()">刷新</button>
      </div>
    </section>
    @if (error()) { <div class="notice" role="alert">{{error()}}</div> }
    <section class="panel">
      <div class="scroll">
        <table>
          <thead><tr><th>时间</th><th>操作人</th><th>动作</th><th>目标</th><th>详情</th></tr></thead>
          <tbody>
            @for (row of rows(); track $index) {
              <tr>
                <td>{{row.time | date:'yyyy-MM-dd HH:mm:ss'}}</td>
                <td>{{row.operator || '-'}}</td>
                <td><span class="badge" [attr.data-action]="row.action">{{row.action}}</span></td>
                <td class="target">{{row.target || '-'}}</td>
                <td class="detail">{{row.detail || '-'}}</td>
              </tr>
            }
          </tbody>
        </table>
      </div>
      @if (!rows().length) { <div class="empty">{{loading() ? '正在加载…' : query() ? '没有匹配的审计记录' : '暂无审计记录'}}</div> }
    </section>
  `,
  changeDetection: ChangeDetectionStrategy.Eager,
  styles: [`
    .scroll { overflow: auto; }
    table { width: 100%; border-collapse: collapse; font-size: 13px; font-variant-numeric: tabular-nums; }
    th, td { text-align: left; padding: 13px 20px; border-bottom: 1px solid var(--line); white-space: nowrap; }
    th { font-size: 11.5px; color: var(--faint); font-weight: 500; letter-spacing: 0.02em; background: transparent; padding-block: 11px; }
    tbody tr { transition: background 0.12s ease; }
    tbody tr:hover td { background: var(--surface-2); }
    tbody tr:last-child td { border-bottom: none; }
    td:first-child { color: var(--muted); }
    .target, .detail { max-width: 320px; overflow: hidden; text-overflow: ellipsis; }
    .badge { display: inline-flex; align-items: center; padding: 3px 10px; border-radius: 999px; background: var(--surface-3); color: var(--muted); font-size: 11px; font-weight: 600; }
    [data-action=UPDATE], [data-action=ROLLBACK] { background: var(--amber-soft); color: var(--amber); }
    [data-action=CREATE] { background: var(--green-soft); color: var(--green); }
    [data-action=DELETE] { background: var(--red-soft); color: var(--red); }
    [data-action=RELOAD] { background: var(--blue-soft); color: var(--blue); }
  `]
})
export class AuditComponent implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly app = inject(AppService);
  readonly entries = signal<AuditEntry[]>([]);
  readonly query = signal('');
  readonly limit = signal(100);
  readonly loading = signal(false);
  readonly error = signal('');
  readonly rows = computed(() => {
    const term = this.query().trim().toLowerCase();
    return term ? this.entries().filter(row =>
      [row.operator, row.action, row.target, row.detail].some(value => value?.toLowerCase().includes(term))) : this.entries();
  });

  ngOnInit() {
    this.load();
  }

  changeLimit(event: Event) {
    this.limit.set(Number((event.target as HTMLSelectElement).value));
    this.load();
  }

  load() {
    if (this.loading()) return;
    this.loading.set(true);
    this.error.set('');
    this.http.get<AuditEntry[]>('/audit', {params: {limit: this.limit()}}).subscribe({
      next: value => {
        this.entries.set(value);
        this.loading.set(false);
      },
      error: reason => {
        this.error.set(this.app.errorText(reason));
        this.loading.set(false);
      }
    });
  }
}
