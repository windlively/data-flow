import {HttpErrorResponse, HttpInterceptorFn, HttpResponse} from '@angular/common/http';
import {inject, Injectable, signal} from '@angular/core';
import {defer, finalize, map, retry, throwError, timer} from 'rxjs';

@Injectable({providedIn: 'root'})
export class RequestState {
  readonly pending = signal(0);
  readonly readOnly = signal(true);
}

interface ApiResult {
  success: boolean;
  data: unknown;
  msg?: string;
}

export const dataFlowInterceptor: HttpInterceptorFn = (req, next) => {
  const path = req.url.replace(/^\//, '');
  if (!/^(flow-config|monitor|connectors|audit|datasources)(\/|$)/.test(path)) return next(req);
  const state = inject(RequestState);
  const canRetry = req.method === 'GET' && path !== 'flow-config/reload';
  return defer(() => {
    state.pending.update(count => count + 1);
    return next(req.clone({url: '/data-flow/' + path}));
  }).pipe(
    finalize(() => state.pending.update(count => count - 1)),
    retry({
      count: canRetry ? 2 : 0,
      delay: (error, attempt) => error instanceof HttpErrorResponse && [0, 502, 503, 504].includes(error.status)
        ? timer(300 * attempt) : throwError(() => error)
    }),
    map(event => {
      if (!(event instanceof HttpResponse)) return event;
      const body = event.body as ApiResult | null;
      if (!body?.success) throw new Error(body?.msg || '服务端返回了无效响应');
      if (path === 'flow-config' && req.method === 'GET') {
        state.readOnly.set(event.headers.get('X-Flow-Read-Only') === 'true');
      }
      return event.clone({body: body.data});
    })
  );
};
