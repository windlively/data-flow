import {DatePipe, DecimalPipe} from '@angular/common';
import {Component, inject, input, ChangeDetectionStrategy} from '@angular/core';
import {MAT_DIALOG_DATA, MatDialog, MatDialogClose} from '@angular/material/dialog';
import {RouterLink} from '@angular/router';
import {Execution, outcomes} from '../../model/execution';
import {IconComponent} from '../../icon.component';

@Component({
  imports: [DatePipe, DecimalPipe, RouterLink, MatDialogClose, IconComponent],
  styleUrl: './execution-table.component.css',
  changeDetection: ChangeDetectionStrategy.Eager,
  template: `
    <section class="dialog-body">
      <div class="heading"><h2>执行详情</h2>
        <button class="icon" mat-dialog-close aria-label="关闭"><flow-icon name="close" /></button>
      </div>
      <div class="heading">
        <strong>{{row.flow}}</strong>
        <span class="badge" [attr.data-state]="row.outcome">{{outcomes[row.outcome]}}</span>
      </div>
      <dl>
        <dt>源表</dt><dd>{{row.namespace}}</dd>
        <dt>完成时间</dt><dd>{{row.timestamp | date:'yyyy-MM-dd HH:mm:ss.SSS'}}</dd>
        <dt>执行耗时</dt><dd>{{row.durationMicros / 1000 | number:'1.2-3'}} ms</dd>
        <dt>Trace ID</dt><dd><code>{{row.traceId}}</code></dd>
      </dl>
      @if (row.errorType) { <p class="error">{{row.errorType}}</p> }
      <h3>节点执行过程</h3>
      @for (step of row.steps; track $index) {
        <div class="step">
          <span class="badge" [attr.data-state]="step.outcome">{{outcomes[step.outcome]}}</span>
          <strong>{{step.node}}</strong>
          <span>{{step.durationMicros / 1000 | number:'1.2-3'}} ms</span>
          @if (step.resolver || step.errorType) { <code>{{step.resolver}} {{step.errorType}} {{step.errorCode}}</code> }
        </div>
      } @empty { <p>本次执行未记录节点信息</p> }
      <div class="actions">
        <a class="btn" mat-dialog-close routerLink="/flow-list"
           [queryParams]="{flow:row.flow, node:$safeNavigationMigration(problem?.node), step:$safeNavigationMigration(problem?.resolver)}">
           {{problem?.resolver ? '定位异常步骤' : '查看拓扑'}}</a>
        <a class="btn" mat-dialog-close routerLink="/executions" [queryParams]="{q:row.traceId}">同一链路的执行</a>
      </div>
    </section>`
})
class ExecutionDetail {
  readonly row = inject<Execution>(MAT_DIALOG_DATA);
  readonly problem = this.row.steps.find(step => step.outcome === 'FAILED')
    ?? this.row.steps.find(step => step.outcome === 'SKIPPED');
  readonly outcomes = outcomes;
}

@Component({
  selector: 'execution-table',
  imports: [DatePipe, DecimalPipe, IconComponent],
  styleUrl: './execution-table.component.css',
  changeDetection: ChangeDetectionStrategy.Eager,
  template: `
    <div class="scroll">
      <table>
        <thead><tr><th>数据流</th><th>源表</th><th>执行状态</th><th>耗时</th><th>完成时间</th><th aria-label="查看详情"></th></tr></thead>
        <tbody>
          @for (row of rows(); track $index) {
            <tr (click)="details(row)">
              <td><button class="flow-name" [title]="row.flow"><flow-icon name="topology"/>{{row.flow}}</button></td>
              <td class="source" [title]="row.namespace">{{row.namespace}}</td>
              <td><span class="badge" [attr.data-state]="row.outcome">{{outcomes[row.outcome]}}</span></td>
              <td>{{row.durationMicros / 1000 | number:'1.2-3'}} ms</td>
              <td [title]="(row.timestamp | date:'yyyy-MM-dd HH:mm:ss.SSS') || ''">{{row.timestamp | date:'HH:mm:ss.SSS'}}</td>
              <td><flow-icon name="more"/></td>
            </tr>
          }
        </tbody>
      </table>
    </div>
    @if (!rows().length) { <div class="empty">暂无匹配的执行记录</div> }
  `
})
export class ExecutionTableComponent {
  readonly rows = input.required<Execution[]>();
  readonly outcomes = outcomes;
  private readonly dialog = inject(MatDialog);
  details(row: Execution) {
    this.dialog.open(ExecutionDetail, {data: row, width: '520px', maxWidth: '95vw', ariaLabel: '执行详情'});
  }
}
