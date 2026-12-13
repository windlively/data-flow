import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { provideHttpClient, HttpClient, withInterceptors, withXhr } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AppComponent } from './app.component';
import { dataFlowInterceptor, RequestState } from './interceptor/data-flow.interceptor';

describe('Data Flow API', () => {
    let http: HttpClient;
    let mock: HttpTestingController;
    let state: RequestState;

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [
                provideRouter([]), provideHttpClient(withXhr(), withInterceptors([dataFlowInterceptor])), provideHttpClientTesting()
            ] });
        http = TestBed.inject(HttpClient);
        mock = TestBed.inject(HttpTestingController);
        state = TestBed.inject(RequestState);
    });
    afterEach(() => mock.verify());

    it('renders navigation and honours read-only mode', () => {
        const fixture = TestBed.createComponent(AppComponent);
        fixture.detectChanges();
        mock.expectOne('/data-flow/flow-config').flush({ success: true, data: [] }, { headers: { 'X-Flow-Read-Only': 'true' } });
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelectorAll('nav a').length).toBe(9);
        expect(fixture.nativeElement.textContent).toContain('数据源管理');
        expect(fixture.nativeElement.textContent).toContain('配置只读');
    });

    it('unwraps payloads and tracks concurrent requests including cancellation', () => {
        const request = http.get('monitor/all-instance').subscribe();
        http.get<string[]>('/monitor/active-instance').subscribe(data => expect(data).toEqual(['demo']));
        expect(state.pending()).toBe(2);
        mock.expectOne('/data-flow/monitor/active-instance').flush({ success: true, data: ['demo'] });
        expect(state.pending()).toBe(1);
        mock.expectOne('/data-flow/monitor/all-instance');
        request.unsubscribe();
        expect(state.pending()).toBe(0);
    });

    it('never retries a write or the reload action', () => {
        for (const [method, path] of [['POST', 'flow-config'], ['DELETE', 'flow-config'], ['GET', 'flow-config/reload']]) {
            const error = vi.fn();
            http.request(method, path).subscribe({ error });
            mock.expectOne('/data-flow/' + path).flush(null, { status: 503, statusText: 'Unavailable' });
            expect(error).toHaveBeenCalledTimes(1);
            expect(state.pending()).toBe(0);
        }
    });

    it('reports a failed API result and leaves static assets alone', () => {
        http.get('flow-config').subscribe({ error: err => expect(err.message).toBe('拒绝访问') });
        mock.expectOne('/data-flow/flow-config').flush({ success: false, msg: '拒绝访问' });
        http.get('/assets/example.json').subscribe(value => expect(value).toEqual({ test: 1 }));
        mock.expectOne('/assets/example.json').flush({ test: 1 });
    });
});
