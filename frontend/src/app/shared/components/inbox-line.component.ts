import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';

/**
 * One quiet line on Home: what the app did or what needs a look, a link to see it, and, when the
 * reader may, a way to hide it. Never one line per item: the caller counts (0.8.0 simplicity rule).
 */
@Component({
  selector: 'app-inbox-line',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="inbox-line" role="status">
      <p class="inbox-line-text">{{ text() }}</p>
      <a class="link" [routerLink]="link()" [queryParams]="query()">{{ linkLabel() }}</a>
      @if (dismissLabel(); as hide) {
        <button
          type="button"
          class="btn btn-ghost btn-small"
          [disabled]="busy()"
          (click)="dismissed.emit()"
        >
          {{ hide }}
        </button>
      }
    </div>
  `,
  styles: `
    .inbox-line {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-2) var(--space-3);
      padding: var(--space-3) var(--space-4);
      border: 1px solid var(--color-divider);
      border-radius: var(--radius-sm);
      background: var(--color-surface);
    }
    .inbox-line-text {
      margin: 0;
      flex: 1 1 12rem;
      overflow-wrap: anywhere;
    }
  `,
})
export class InboxLineComponent {
  readonly text = input.required<string>();
  readonly link = input.required<string>();
  readonly query = input<Record<string, string> | null>(null);
  readonly linkLabel = input.required<string>();
  /** Shown only when set: a `VIEWER` is given none. */
  readonly dismissLabel = input<string | null>(null);
  readonly busy = input(false);

  readonly dismissed = output<void>();
}
