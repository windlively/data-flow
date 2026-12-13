import { provideZoneChangeDetection } from "@angular/core";
import {provideHttpClient, withInterceptors, withXhr} from '@angular/common/http';
import {bootstrapApplication} from '@angular/platform-browser';
import {provideRouter} from '@angular/router';
import {AppComponent} from './app/app.component';
import {routes} from './app/app-routing.module';
import {dataFlowInterceptor} from './app/interceptor/data-flow.interceptor';

bootstrapApplication(AppComponent, {
  providers: [provideZoneChangeDetection(),provideRouter(routes), provideHttpClient(withXhr(), withInterceptors([dataFlowInterceptor]))]
}).catch(error => console.error(error));
