import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

/** One entry as the list shows it: every word already chosen by the page. */
export interface LogRowView {
  id: string;
  time: string;
  /** When, to the second, for a screen reader and a hover. */
  dateTime: string;
  level: string;
  loud: boolean;
  area: string;
  message: string;
}

/**
 * The entries, newest first: time, a level tag, the area and the message on one line. Each is a
 * button that opens the entry. Presentational.
 *
 * The message is the server's text and is interpolated, never bound as HTML. It can be 2,000
 * characters with no space in it, so it is clipped to one line here and shown whole in the entry.
 */
@Component({
  selector: 'app-log-entry-list',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ul class="entries">
      @for (row of rows(); track row.id) {
        <li>
          <button type="button" class="entry" (click)="opened.emit(row.id)">
            <span class="entry-head">
              <time class="entry-time" [attr.datetime]="row.dateTime">{{ row.time }}</time>
              <span class="tag" [class.tag-neutral]="!row.loud">{{ row.level }}</span>
              <span class="entry-area">{{ row.area }}</span>
            </span>
            <span class="entry-message" dir="auto">{{ row.message }}</span>
          </button>
        </li>
      }
    </ul>
  `,
  styles: `
    .entries {
      list-style: none;
      margin: 0;
      padding: 0;
    }

    .entries li + li {
      border-block-start: 1px solid var(--color-divider);
    }

    .entry {
      display: flex;
      flex-wrap: wrap;
      align-items: baseline;
      gap: var(--space-1) var(--space-3);
      inline-size: 100%;
      min-inline-size: 0;
      padding: var(--space-3) var(--space-2);
      font: inherit;
      color: inherit;
      text-align: start;
      background: none;
      border: 0;
      border-radius: var(--radius-sm);
      cursor: pointer;
    }

    /* Underlined rather than tinted: a tint under the muted time took it below 4.5:1. */
    .entry:hover .entry-message {
      text-decoration: underline;
    }

    .entry-head {
      display: inline-flex;
      flex-wrap: wrap;
      align-items: baseline;
      gap: var(--space-1) var(--space-3);
      flex: none;
    }

    .entry-time {
      font-variant-numeric: tabular-nums;
      color: var(--color-muted);
      font-size: 0.875rem;
      white-space: nowrap;
    }

    .entry-area {
      color: var(--color-muted);
      font-size: 0.875rem;
    }

    /* One line, clipped: the whole message is in the entry. min-inline-size lets it shrink. */
    .entry-message {
      flex: 1 1 16rem;
      min-inline-size: 0;
      overflow: hidden;
      white-space: nowrap;
      text-overflow: ellipsis;
    }
  `,
})
export class LogEntryListComponent {
  readonly rows = input.required<readonly LogRowView[]>();
  readonly opened = output<string>();
}
