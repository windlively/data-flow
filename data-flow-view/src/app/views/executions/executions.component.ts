import {DatePipe} from '@angular/common';
import {Component, computed, inject, signal, ChangeDetectionStrategy} from '@angular/core';
import {ActivatedRoute, Router} from '@angular/router';
import {takeUntilDestroyed} from '@angular/core/rxjs-interop';
import {FormsModule} from '@angular/forms';
import {AppService} from '../../service/app.service';
import {diagnostics} from '../../service/diagnostics';
import {ExecutionResults} from '../../model/execution';
import {IconComponent} from '../../icon.component';
import {ExecutionTableComponent} from './execution-table.component';

@Component({
  imports: [DatePipe, FormsModule, IconComponent, ExecutionTableComponent],
  template: `
    <div class="heading">
      <div><h1>执行记录</h1>
        <p>当前实例 · 最近 {{journal.data()?.retained ?? 0}} 条 · 最多保留 1,000 条</p>
      </div>
      <div class="actions">
        <button (click)="togglePause()">
          <flow-icon [name]="journal.paused() ? 'play' : 'pause'"/>{{journal.paused() ? '恢复更新' : '暂停更新'}}</button>
        <button class="icon" aria-label="刷新记录" (click)="page.set(0); journal.refresh()"><flow-icon name="refresh"/></button>
      </div>
    </div>
    @if (journal.error()) { <div class="notice" role="alert">{{journal.error()}}</div> }
    <section class="panel">
      <form class="actions" (ngSubmit)="apply()">
        <input class="search" type="search" placeholder="数据流、节点、异常或 Trace ID" aria-label="搜索执行记录"
               [(ngModel)]="term" name="q" (search)="apply()">
        <select class="search" aria-label="数据流" [(ngModel)]="flow" name="flow" (change)="apply()">
          <option value="">全部数据流</option>
          @for (item of app.flows(); track item._id) { <option [value]="item._id">{{item._id}}</option> }
        </select>
        <select class="search" aria-label="执行状态" [(ngModel)]="outcome" name="outcome" (change)="apply()">
          <option value="">全部状态</option><option value="SUCCESS">成功</option>
          <option value="FILTERED">已过滤</option><option value="FAILED">失败</option>
        </select>
        <button class="primary">查询</button>
        <button type="button" (click)="reset()">重置</button>
      </form>
      @if (journal.data(); as result) {
        <execution-table [rows]="pageRows()"/>
        <footer>
          <p>共 {{result.matches}} 条 · {{result.timestamp | date:'HH:mm:ss'}} 更新</p>
          @if (result.matches > size) {
            <div class="actions">
              <button [disabled]="!page()" (click)="page.set(page()-1)">上一页</button>
              <span>第 {{page()+1}} 页</span>
              <button [disabled]="(page()+1)*size >= result.matches" (click)="next()">下一页</button>
            </div>
          }
        </footer>
      }
    </section>
  `,
  changeDetection: ChangeDetectionStrategy.Eager,
  styles: [`
    form, footer { padding:18px 22px; }
    footer { border-top:1px solid var(--line); display:flex; flex-wrap:wrap; gap:10px; align-items:center; justify-content:space-between; font-size:12.5px; color:var(--muted); }
    input { flex:1; min-width:190px; }
    select { max-width:220px; }
    @media(max-width:560px) {
      form.actions { display:grid; grid-template-columns:repeat(2,minmax(0,1fr)); padding:14px; }
      input.search { grid-column:1/-1; width:100%; }
      select.search { width:100%; }
    }
  `]
})
export class ExecutionsComponent {
  private readonly router = inject(Router);
  readonly app = inject(AppService);
  term = '';
  flow = '';
  outcome = '';
  readonly page = signal(0);
  readonly size = 50;
  private readonly limit = signal(this.size);
  private readonly filters = signal({q: '', flow: '', outcome: ''});
  readonly journal = diagnostics<ExecutionResults>('executions', () => ({...this.filters(), limit: this.limit()}));

  readonly pageRows = computed(() => {
    const rows = this.journal.data()?.items ?? [];
    const offset = this.page() * this.size;
    return rows.slice(offset, offset + this.size);
  });

  togglePause() {
    this.page.set(0);
    this.journal.paused.update(value => !value);
    this.limit.set(this.journal.paused() ? 1000 : this.size);
  }

  next() {
    if (!this.journal.paused()) this.togglePause();
    this.page.update(index => index + 1);
  }

  constructor() {
    inject(ActivatedRoute).queryParamMap.pipe(takeUntilDestroyed()).subscribe(params => {
      this.term = params.get('q') ?? '';
      this.flow = params.get('flow') ?? '';
      this.outcome = params.get('outcome') ?? '';
      this.page.set(0);
      this.filters.set({q: this.term, flow: this.flow, outcome: this.outcome});
    });
  }

  apply() {
    this.router.navigate(['/executions'], {queryParams: {
      q: this.term.trim() || null, flow: this.flow || null, outcome: this.outcome || null
    }});
  }

  reset() {
    this.term = this.flow = this.outcome = '';
    this.apply();
  }
}
