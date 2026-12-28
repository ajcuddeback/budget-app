import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { TranslatePipe } from '../../../../core/i18n/t.pipe';

/** One change to logging, every word already chosen by the page. */
export interface LogChangeRowView {
  /** "Bank sync set to Debug". */
  what: string;
  /** "You · Dec 27, 14:30". */
  by: string;
  /** The instant, for the list's `<time>`. */
  at: string;
}

/**
 * "Changes to logging": who raised a level, changed how long logs are kept, or downloaded them,
 * newest first (docs/features/logs.md rule 10). The server keeps these apart from the log itself,
 * for a year, so they are here whatever the settings above say. Presentational and quiet: a plain
 * list, no colour.
 */
@Component({
  selector: 'app-log-changes',
  imports: [TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h3 class="subsection-title" id="logs-changes-heading">
      {{ 'logs.changes.heading' | t }}
    </h3>
    <p class="card-note">{{ 'logs.changes.lede' | t }}</p>
    @if (changes().length === 0) {
      <p class="empty">{{ 'logs.changes.empty' | t }}</p>
    } @else {
      <ul class="changes" aria-labelledby="logs-changes-heading">
        @for (change of changes(); track $index) {
          <li>
            <span class="row-title">{{ change.what }}</span>
            <time class="row-sub" [attr.datetime]="change.at">{{ change.by }}</time>
          </li>
        }
      </ul>
    }
  `,
  styles: `
    :host {
      display: block;
    }

    .subsection-title {
      font-size: 1.125rem;
      margin-block-end: var(--space-2);
    }

    .changes {
      list-style: none;
      margin: var(--space-3) 0 0;
      padding: 0;
      border-block-start: 1px solid var(--color-divider);
    }

    .changes li {
      display: flex;
      flex-direction: column;
      gap: var(--space-1);
      padding-block: var(--space-3);
      border-block-end: 1px solid var(--color-divider);
    }

    .changes li:last-child {
      border-block-end: 0;
    }

    .empty {
      color: var(--color-muted);
      margin: var(--space-2) 0 0;
    }
  `,
})
export class LogChangesComponent {
  readonly changes = input.required<readonly LogChangeRowView[]>();
}
