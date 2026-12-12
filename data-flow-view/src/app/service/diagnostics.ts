import {effect, inject, signal} from '@angular/core';
import {HttpClient} from '@angular/common/http';
import {EMPTY, catchError, exhaustMap, of, timer} from 'rxjs';
import {AppService} from './app.service';

// Own the request for the lifetime of a view and cancel any outdated filter or time range.
export function diagnostics<T>(path: string, params: () => Record<string, string | number>) {
  const http = inject(HttpClient);
  const app = inject(AppService);
  const data = signal<T | null>(null);
  const error = signal('');
  const paused = signal(false);
  const revision = signal(0);
  effect(onCleanup => {
    const query = params();
    revision();
    const ticks = paused() ? of(0) : timer(0, 3000);
    const subscription = ticks.pipe(exhaustMap(() => http.get<T>('/monitor/' + path, {params: query}).pipe(
      catchError(reason => {
        error.set(app.errorText(reason));
        return EMPTY;
      })
    ))).subscribe(value => {
      error.set('');
      data.set(value);
    });
    onCleanup(() => subscription.unsubscribe());
  });
  return {data, error, paused, refresh: () => revision.update(i => i + 1)};
}
