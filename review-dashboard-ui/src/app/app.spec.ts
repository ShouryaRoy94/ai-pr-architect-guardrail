import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { fakeAsync, TestBed, tick } from '@angular/core/testing';
import { App } from './app';

describe('App', () => {
  let http: HttpTestingController;

  beforeEach(async () => {
    window.__GUARDRAIL_CONFIG__ = {
      apiBaseUrl: 'http://localhost:8080/api/reviews'
    };
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [provideHttpClient(), provideHttpClientTesting()]
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
  });

  it('renders the dashboard title', () => {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    http.expectOne('http://localhost:8080/api/reviews').flush([]);

    const heading = fixture.nativeElement.querySelector('h1');
    expect(heading?.textContent).toContain('PR Architectural Guardrail');
  });

  it('submits a PR URL and polls until the review completes', fakeAsync(() => {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    http.expectOne('http://localhost:8080/api/reviews').flush([]);

    const app = fixture.componentInstance;
    app.prUrlInput.set('https://github.com/acme/payments/pull/42');
    app.postCommentsChoice.set('true');
    app.submitPr();

    const submit = http.expectOne('http://localhost:8080/api/reviews');
    expect(submit.request.method).toBe('POST');
    expect(submit.request.body).toEqual({
      prUrl: 'https://github.com/acme/payments/pull/42',
      postComments: true
    });
    submit.flush(review('PENDING'));

    tick();
    http.expectOne('http://localhost:8080/api/reviews/7').flush(review('IN_PROGRESS'));
    tick(3000);
    http.expectOne('http://localhost:8080/api/reviews/7').flush(review('COMPLETED'));

    expect(app.reviews()[0].status).toBe('COMPLETED');
    expect(app.selectedReviewId()).toBe(7);
    fixture.destroy();
  }));

  it('displays a persisted failure message and stops polling', fakeAsync(() => {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    http.expectOne('http://localhost:8080/api/reviews').flush([]);

    const app = fixture.componentInstance;
    app.prUrlInput.set('https://github.com/acme/payments/pull/42');
    app.submitPr();
    http.expectOne('http://localhost:8080/api/reviews')
      .flush(review('PENDING'));

    tick();
    http.expectOne('http://localhost:8080/api/reviews/7')
      .flush(review('FAILED', 'GitHub token was rejected.'));
    fixture.detectChanges();

    expect(fixture.nativeElement.textContent)
      .toContain('GitHub token was rejected.');
    tick(6000);
    http.expectNone('http://localhost:8080/api/reviews/7');
    fixture.destroy();
  }));

  function review(
    status: 'PENDING' | 'IN_PROGRESS' | 'COMPLETED' | 'FAILED',
    errorMessage: string | null = null
  ) {
    return {
      id: 7,
      deliveryId: 'manual-test',
      repoFullName: 'acme/payments',
      prNumber: 42,
      prTitle: 'Improve payment processing',
      prUrl: 'https://github.com/acme/payments/pull/42',
      headSha: null,
      status,
      overallSummary: null,
      errorMessage,
      createdAt: '2026-12-17T00:00:00Z',
      completedAt: null,
      findings: []
    };
  }
});
