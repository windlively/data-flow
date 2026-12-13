import {Component, inject, ChangeDetectionStrategy} from '@angular/core';
import {MAT_DIALOG_DATA, MatDialogModule} from '@angular/material/dialog';

@Component({
  selector: 'app-confirm-dialog',
  imports: [MatDialogModule],
  changeDetection: ChangeDetectionStrategy.Eager,
  template: `
    <h2 mat-dialog-title>{{data.title}}</h2>
    <div mat-dialog-content><pre>{{data.msg}}</pre></div>
    <div mat-dialog-actions class="actions">
      <button [mat-dialog-close]="false">取消</button>
      <button class="primary" [mat-dialog-close]="true">确认</button>
    </div>
  `
})
export class ConfirmDialogComponent {
  readonly data = inject<{title: string; msg: string}>(MAT_DIALOG_DATA);
}
