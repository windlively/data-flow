import {inject, Injectable, signal} from '@angular/core';
import {HttpClient, HttpErrorResponse} from '@angular/common/http';
import {MatSnackBar} from '@angular/material/snack-bar';
import {Subscription} from 'rxjs';
import {FlowConfig} from '../model/flow-config';
import {RequestState} from '../interceptor/data-flow.interceptor';

@Injectable({providedIn: 'root'})
export class AppService {
  private readonly http = inject(HttpClient);
  private readonly snackBar = inject(MatSnackBar);
  private currentRequest?: Subscription;
  readonly flows = signal<FlowConfig[]>([]);
  readonly state = inject(RequestState);
  readonly loadError = signal('');
  readonly loaded = signal(false);

  refreshAllFlowConfigList(): void {
    this.currentRequest?.unsubscribe();
    this.loadError.set('');
    this.currentRequest = this.http.get<FlowConfig[]>('/flow-config').subscribe({
      next: flows => {
        this.flows.set(flows);
        this.loaded.set(true);
      },
      error: error => this.loadError.set(this.errorText(error))
    });
  }

  errorText(error: unknown): string {
    if (error instanceof HttpErrorResponse) {
      return error.error?.msg || '无法连接数据服务，请检查后端及代理设置';
    }
    return error instanceof Error ? error.message : '请求失败，请稍后重试';
  }

  showSnackBar(message: string): void {
    this.snackBar.open(message, '关闭', {duration: 4000});
  }
}
