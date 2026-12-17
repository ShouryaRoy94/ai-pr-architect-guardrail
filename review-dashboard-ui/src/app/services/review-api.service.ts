import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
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
  private readonly baseUrl =
    window.__GUARDRAIL_CONFIG__?.apiBaseUrl ?? 'http://localhost:8080/api/reviews';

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
