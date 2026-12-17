import { Component, computed, inject, OnDestroy, OnInit, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { Subscription, switchMap, takeWhile, tap, timer } from 'rxjs';
import { FindingCardComponent } from './components/finding-card.component';
import { PrReviewSummary } from './models/review.models';
import { ReviewApiService } from './services/review-api.service';

@Component({
  selector: 'app-root',
  imports: [DatePipe, FindingCardComponent],
  templateUrl: './app.html',
  styleUrl: './app.css'
})
export class App implements OnInit, OnDestroy {
  private readonly api = inject(ReviewApiService);
  private reviewPoll?: Subscription;
  private activePollId: number | null = null;

  readonly reviews = signal<PrReviewSummary[]>([]);
  readonly selectedReviewId = signal<number | null>(null);
  readonly severityFilter = signal<string>('ALL');
  readonly loading = signal<boolean>(false);
  readonly error = signal<string | null>(null);
  readonly prUrlInput = signal('');
  readonly postCommentsChoice = signal<'default' | 'true' | 'false'>('default');
  readonly submitting = signal<boolean>(false);

  readonly selectedReview = computed(() => {
    const id = this.selectedReviewId();
    return this.reviews().find(review => review.id === id)
      ?? this.reviews()[0]
      ?? null;
  });

  readonly filteredFindings = computed(() => {
    const review = this.selectedReview();
    if (!review) return [];
    const filter = this.severityFilter();
    if (filter === 'ALL') return review.findings;
    return review.findings.filter(
      finding => finding.severity.toUpperCase() === filter
    );
  });

  ngOnInit(): void {
    this.refreshReviews();
  }

  refreshReviews(): void {
    this.loading.set(true);
    this.error.set(null);

    this.api.getReviews().subscribe({
      next: data => {
        this.reviews.set(data);
        if (data.length > 0 && this.selectedReviewId() === null) {
          this.selectedReviewId.set(data[0].id);
        }
        const selected = this.selectedReview();
        if (selected && this.isRunning(selected.status)) {
          this.startPolling(selected.id);
        } else {
          this.stopPolling();
        }
        this.loading.set(false);
      },
      error: err => {
        this.error.set(
          err?.message
          ?? 'Failed to load PR reviews from http://localhost:8080/api/reviews'
        );
        this.loading.set(false);
      }
    });
  }

  selectReview(id: number): void {
    this.selectedReviewId.set(id);
    this.severityFilter.set('ALL');
    const review = this.reviews().find(item => item.id === id);
    if (review && this.isRunning(review.status)) {
      this.startPolling(id);
    } else {
      this.stopPolling();
    }
  }

  submitPr(): void {
    const prUrl = this.prUrlInput().trim();
    if (!prUrl || this.submitting()) return;

    const postComments = this.postCommentsChoice() === 'default'
      ? undefined
      : this.postCommentsChoice() === 'true';
    this.submitting.set(true);
    this.error.set(null);

    this.api.submitPrUrl(prUrl, postComments).subscribe({
      next: review => {
        this.reviews.update(current => [
          review,
          ...current.filter(item => item.id !== review.id)
        ]);
        this.selectedReviewId.set(review.id);
        this.prUrlInput.set('');
        this.submitting.set(false);
        this.startPolling(review.id);
      },
      error: err => {
        this.error.set(
          err?.error?.error
          ?? err?.error?.message
          ?? err?.message
          ?? 'Failed to submit Pull Request URL.'
        );
        this.submitting.set(false);
      }
    });
  }

  updatePrUrlInput(event: Event): void {
    this.prUrlInput.set((event.target as HTMLInputElement).value);
  }

  updatePostCommentsChoice(event: Event): void {
    const value = (event.target as HTMLSelectElement).value;
    if (value === 'true' || value === 'false' || value === 'default') {
      this.postCommentsChoice.set(value);
    }
  }

  ngOnDestroy(): void {
    this.stopPolling();
  }

  private startPolling(id: number): void {
    if (this.activePollId === id && this.reviewPoll && !this.reviewPoll.closed) {
      return;
    }
    this.stopPolling();
    this.activePollId = id;
    this.reviewPoll = timer(0, 3000).pipe(
      switchMap(() => this.api.getReviewById(id)),
      tap(review => this.updateReview(review)),
      takeWhile(review => this.isRunning(review.status), true)
    ).subscribe({
      error: err => {
        this.error.set(
          err?.error?.error
          ?? err?.error?.message
          ?? err?.message
          ?? `Failed to refresh review ${id}.`
        );
        this.stopPolling();
      },
      complete: () => {
        if (this.activePollId === id) {
          this.activePollId = null;
          this.reviewPoll = undefined;
        }
      }
    });
  }

  private updateReview(review: PrReviewSummary): void {
    this.reviews.update(current => {
      const exists = current.some(item => item.id === review.id);
      return exists
        ? current.map(item => item.id === review.id ? review : item)
        : [review, ...current];
    });
  }

  private isRunning(status: PrReviewSummary['status']): boolean {
    return status === 'PENDING' || status === 'IN_PROGRESS';
  }

  private stopPolling(): void {
    this.reviewPoll?.unsubscribe();
    this.reviewPoll = undefined;
    this.activePollId = null;
  }
}
