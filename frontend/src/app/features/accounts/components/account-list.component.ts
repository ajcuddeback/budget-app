import { ChangeDetectionStrategy, Component, inject, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';
import { CurrencyNamePipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageParams } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { BankBalanceNoteComponent } from '../../bank/components/balance-note.component';
import { CreditUsageComponent } from '../../../shared/components/credit-usage.component';
import { CreditUsage } from '../../../shared/credit-usage';
import { CurrencyGroup } from '../data/account-grouping';
import {
  Account,
  accountGroupKey,
  accountTypeKey,
  isCard,
  isKnownToHaveHistory,
} from '../data/account.models';

/** A run of rows under one optional type heading. */
interface Section {
  type: string | null;
  accounts: readonly Account[];
  total: string | null;
}

/**
 * The accounts, grouped by currency.
 *
 * Presentational: it renders what it is given and reports what the person asked for. Every
 * decision about what is *allowed* — and every request — belongs to the page above it, and to the
 * server above that.
 *
 * Two rules are visible in the template and are not incidental. **Balances are never summed across
 * groups** (ADR-0022): each group carries its own subtotal, computed in its own currency, and
 * there is no total row. And the name and the digits are composed through a translated template
 * rather than concatenated, so a right-to-left locale can put them in the other order (ADR-0023).
 */
@Component({
  selector: 'app-account-list',
  imports: [
    RouterLink,
    TranslatePipe,
    MoneyPipe,
    CurrencyNamePipe,
    BankBalanceNoteComponent,
    CreditUsageComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './account-list.component.html',
  styleUrl: './account-list.component.css',
})
export class AccountListComponent {
  private readonly i18n = inject(I18nService);

  readonly groups = input.required<readonly CurrencyGroup[]>();
  /** Only with more than one currency present: with one group a subtotal would be a household
   * total, and whether this screen shows one is still an open question in the feature doc. */
  readonly showSubtotals = input(false);
  /** Archived rows: muted, labelled, and offered un-archiving rather than archiving. */
  readonly archived = input(false);
  readonly canWrite = input(false);
  /** The account a request is in flight for, so only its own buttons go quiet. */
  readonly busyId = input<string | null>(null);
  /** Usage of each card with a limit, by account id (#64). A card not in it shows nothing new. */
  readonly usage = input<ReadonlyMap<string, CreditUsage>>(new Map());
  /** Per currency, the household's cards with a limit taken together. Never summed across. */
  readonly usageTotals = input<readonly { usage: CreditUsage; cardCount: number }[]>([]);

  readonly editRequested = output<Account>();
  readonly correctBalanceRequested = output<Account>();
  readonly bankCorrectionRequested = output<Account>();
  readonly archiveRequested = output<Account>();
  readonly unarchiveRequested = output<Account>();
  readonly deleteRequested = output<Account>();

  protected readonly typeKey = accountTypeKey;
  protected readonly typeGroupKey = accountGroupKey;

  /**
   * What the list draws under a currency: the accounts by type, or, for archived ones, a single
   * unheaded run — they are a separate section, and grouping them would only repeat the headings.
   * A total shows only where it adds something: a type with one account would repeat the row, and
   * a currency with one type would repeat the currency's subtotal.
   */
  protected sectionsOf(group: CurrencyGroup): readonly Section[] {
    return this.archived() ? [{ type: null, accounts: group.accounts, total: null }] : group.types;
  }
  protected readonly isCard = isCard;

  /** The cards' total in this currency, shown under *Credit cards* when two or more make it. */
  protected totalFor(currency: string, type: string | null): CreditUsage | null {
    if (type !== 'CREDIT_CARD' || this.archived()) {
      return null;
    }
    const total = this.usageTotals().find((one) => one.usage.currency === currency);
    return total && total.cardCount > 1 ? total.usage : null;
  }

  protected totalParams(total: CreditUsage): MessageParams {
    return {
      percent: this.i18n.formatPercent(total.utilization),
      limit: this.i18n.formatMoney(total.creditLimit, total.currency),
      available: this.i18n.formatMoney(total.available, total.currency),
    };
  }

  /**
   * Delete is offered only for an account with nothing to lose. The server decides again, and
   * answers `409 account-not-empty` naming archiving as the alternative if the UI offered it
   * wrongly — see {@link isKnownToHaveHistory} for why absent information is not a yes.
   */
  protected deletable(account: Account): boolean {
    return !isKnownToHaveHistory(account);
  }
}
