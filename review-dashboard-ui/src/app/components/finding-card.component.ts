import { Component, input, signal } from '@angular/core';
import { ReviewFinding } from '../models/review.models';

@Component({
  selector: 'app-finding-card',
  template: `
    <article class="finding-card">
      <div class="finding-header">
        <span class="badge severity" [attr.data-severity]="finding().severity">
          {{ finding().severity }}
        </span>
        <span class="badge category">{{ finding().category }}</span>
        <code class="file-loc">
          {{ finding().filePath }}@if (finding().lineNumber !== null) {:{{ finding().lineNumber }}}
        </code>
      </div>

      <p class="comment">{{ finding().comment }}</p>

      @if (finding().suggestedFix) {
        <div class="code-block">
          <div class="code-toolbar">
            <span>Suggested Fix</span>
            <button type="button" (click)="copyText(finding().suggestedFix!, 'fix')">
              {{ copiedTarget() === 'fix' ? 'Copied' : 'Copy Fix' }}
            </button>
          </div>
          <pre><code>{{ finding().suggestedFix }}</code></pre>
        </div>
      }

      @if (finding().generatedTest) {
        <div class="code-block test-block">
          <div class="code-toolbar">
            <span>Generated JUnit 5 Test</span>
            <button type="button" (click)="copyText(finding().generatedTest!, 'test')">
              {{ copiedTarget() === 'test' ? 'Copied' : 'Copy Test' }}
            </button>
          </div>
          <pre><code>{{ finding().generatedTest }}</code></pre>
        </div>
      }
    </article>
  `,
  styles: [`
    .finding-card {
      background: #141923;
      border: 1px solid #263042;
      border-radius: 10px;
      padding: 16px;
      display: flex;
      flex-direction: column;
      gap: 12px;
    }
    .finding-header {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 8px;
    }
    .badge {
      font-size: 11px;
      font-weight: 700;
      padding: 3px 8px;
      border-radius: 999px;
      text-transform: uppercase;
      letter-spacing: 0.04em;
    }
    .badge.severity[data-severity="CRITICAL"],
    .badge.severity[data-severity="HIGH"] {
      background: rgba(239, 68, 68, 0.16);
      color: #fca5a5;
      border: 1px solid rgba(239, 68, 68, 0.4);
    }
    .badge.severity[data-severity="MEDIUM"] {
      background: rgba(245, 158, 11, 0.16);
      color: #fcd34d;
      border: 1px solid rgba(245, 158, 11, 0.4);
    }
    .badge.severity {
      background: rgba(59, 130, 246, 0.16);
      color: #93c5fd;
      border: 1px solid rgba(59, 130, 246, 0.35);
    }
    .badge.category {
      background: #1e2738;
      color: #cbd5e1;
    }
    .file-loc {
      font-size: 12px;
      color: #94a3b8;
      margin-left: auto;
    }
    .comment {
      margin: 0;
      color: #e2e8f0;
      line-height: 1.5;
    }
    .code-block {
      background: #0c1017;
      border: 1px solid #1f293a;
      border-radius: 8px;
      overflow: hidden;
    }
    .code-toolbar {
      display: flex;
      justify-content: space-between;
      align-items: center;
      padding: 8px 12px;
      background: #182030;
      font-size: 12px;
      color: #cbd5e1;
    }
    .code-toolbar button {
      background: #2563eb;
      color: #fff;
      border: none;
      border-radius: 6px;
      padding: 4px 10px;
      font-size: 12px;
      cursor: pointer;
    }
    pre {
      margin: 0;
      padding: 12px;
      overflow-x: auto;
      font-size: 12.5px;
      color: #e2e8f0;
    }
  `]
})
export class FindingCardComponent {
  readonly finding = input.required<ReviewFinding>();
  readonly copiedTarget = signal<'fix' | 'test' | null>(null);

  copyText(content: string, target: 'fix' | 'test'): void {
    navigator.clipboard?.writeText(content);
    this.copiedTarget.set(target);
    setTimeout(() => this.copiedTarget.set(null), 1500);
  }
}
