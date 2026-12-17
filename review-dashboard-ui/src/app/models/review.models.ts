export type ReviewStatus = 'PENDING' | 'IN_PROGRESS' | 'COMPLETED' | 'FAILED';

export interface ReviewFinding {
  id: number;
  filePath: string;
  lineNumber: number | null;
  severity: string;
  category: string;
  comment: string;
  suggestedFix: string | null;
  generatedTest: string | null;
}

export interface PrReviewSummary {
  id: number;
  deliveryId: string;
  repoFullName: string;
  prNumber: number;
  prTitle: string | null;
  prUrl: string | null;
  headSha: string | null;
  status: ReviewStatus;
  overallSummary: string | null;
  errorMessage: string | null;
  createdAt: string;
  completedAt: string | null;
  findings: ReviewFinding[];
}
