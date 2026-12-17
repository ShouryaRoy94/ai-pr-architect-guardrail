import { HttpClient } from '@angular/common/http';
import { Injectable, inject, isDevMode } from '@angular/core';
import { Observable } from 'rxjs';
import { PrReviewSummary } from '../models/review.models';

declare global {
  interface Window {
    __GUARDRAIL_CONFIG__?: {
      apiBaseUrl?: string;
    };
  }
}

@Injectable({ providedIn: 'root' })
export class ReviewApiService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = this.resolveBaseUrl();

  private resolveBaseUrl(): string {
    const apiBaseUrl = window.__GUARDRAIL_CONFIG__?.apiBaseUrl;
    if (!apiBaseUrl) {
      if (isDevMode()) {
        return '/api/reviews';
      }
      throw new Error('Review API base URL is not configured.');
    }
    return apiBaseUrl;
  }

  getReviews(): Observable<PrReviewSummary[]> {
    return this.http.get<PrReviewSummary[]>(this.baseUrl);
  }

  getReviewById(id: number): Observable<PrReviewSummary> {
    return this.http.get<PrReviewSummary>(`${this.baseUrl}/${id}`);
  }

  submitPrUrl(prUrl: string, postComments?: boolean): Observable<PrReviewSummary> {
    return this.http.post<PrReviewSummary>(this.baseUrl, {
      prUrl,
      ...(postComments === undefined ? {} : { postComments })
    });
  }
}
