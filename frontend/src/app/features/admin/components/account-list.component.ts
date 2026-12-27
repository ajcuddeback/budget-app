import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { DateOnlyPipe } from '../../../core/i18n/format.pipes';
import { ChipComponent } from '../../../shared/components/chip.component';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { AdminAccount, accountStatusKey } from '../data/admin.models';

/**
 * Who can sign in to this instance, their status, and when they joined. Presentational and
 * read-only: suspending or deleting an account is out of scope for this slice (admin-console.md),
 * and what happens to a person's financial records when their account goes is a real decision
 * nobody has made yet.
 *
 * The administrator is marked, because exactly one account is and it is useful to see which
 * (ADR-0029). It is not a household role — `OWNER` governs the money, this governs the instance.
 */
@Component({
  selector: 'app-admin-account-list',
  imports: [TranslatePipe, DateOnlyPipe, ChipComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './account-list.component.html',
  styles: `
    .table-scroll {
      overflow-x: auto;
      container-type: inline-size;
    }
    .people {
      inline-size: 100%;
      border-collapse: collapse;
      font-variant-numeric: var(--numeric);
    }
    th,
    td {
      padding: var(--space-3) var(--space-2);
      text-align: start;
      vertical-align: top;
      border-block-end: 1px solid var(--line);
    }
    tbody tr:last-child > * {
      border-block-end: 0;
    }
    thead th {
      font-size: var(--text-small);
      font-weight: var(--weight-bold);
      color: var(--ink-3);
    }
    tbody th {
      font-weight: var(--weight-bold);
    }
    td {
      color: var(--ink-2);
      overflow-wrap: anywhere;
    }
    .joined {
      white-space: nowrap;
    }
    .person {
      display: block;
    }
    /* Shown only where the Email column is not: one copy is ever in the page's reading order. */
    .email-line {
      display: none;
      font-weight: var(--weight-regular);
      font-size: var(--text-small);
      color: var(--ink-2);
      overflow-wrap: anywhere;
    }
    @container (width < 30rem) {
      .email {
        display: none;
      }
      .email-line {
        display: block;
      }
    }
    .you {
      font-weight: var(--weight-regular);
      color: var(--ink-3);
    }
    .chips {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-1);
      margin-block-start: var(--space-1);
      font-weight: var(--weight-regular);
    }
  `,
})
export class AdminAccountListComponent {
  readonly accounts = input.required<readonly AdminAccount[]>();
  /** The signed-in administrator's own user id, so their own row says so. */
  readonly myUserId = input('');

  protected readonly statusKey = accountStatusKey;
}
