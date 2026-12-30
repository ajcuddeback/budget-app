import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  OutputEmitterRef,
  inject,
  input,
  output,
} from '@angular/core';
import { RouterLink } from '@angular/router';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey, MessageParams } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { compareAmounts, magnitude, sameAmount } from '../../../core/money';
import { BankBalanceNoteComponent } from '../../bank/components/balance-note.component';
import { ChipComponent } from '../../../shared/components/chip.component';
import { CreditUsageComponent } from '../../../shared/components/credit-usage.component';
import { IconComponent } from '../../../shared/components/icon.component';
import { CreditUsage } from '../../../shared/credit-usage';
import { Account, accountTypeKey, isCard, isKnownToHaveHistory } from '../data/account.models';
import { accountIcon, handActions, shortDay } from '../data/accounts-overview';

/**
 * Which group the rows belong to: it decides the meta line, the chip and the actions. `open` is a
 * type tab (0.9.1): each row is linked or kept by hand by whether the bank sends it.
 */
export type AccountListMode = 'linked' | 'hand' | 'archived' | 'open';

/** What one row is drawn as. */
type RowMode = Exclude<AccountListMode, 'open'>;

interface Said {
  key: MessageKey;
  params?: MessageParams;
}

/**
 * The rows of one Accounts group (accounts.md, *Redesign (A)*). Presentational: the page fetches,
 * decides and writes; this renders and reports what was asked for.
 *
 * A row is the type's icon, the name, one meta fact, the server's balance and a chip saying where the figure comes
 * from. A kept-by-hand row carries its one or two everyday actions as pills; the rarer ones (edit,
 * correct, archive, delete) sit in the row's menu. Nothing here adds two balances together.
 */
@Component({
  selector: 'app-account-list',
  imports: [
    RouterLink,
    TranslatePipe,
    MoneyPipe,
    BankBalanceNoteComponent,
    ChipComponent,
    CreditUsageComponent,
    IconComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './account-list.component.html',
  styleUrl: './account-list.component.css',
  host: {
    '(document:click)': 'closeMenusOutside($event)',
    '(document:keydown.escape)': 'closeMenus(true)',
  },
})
export class AccountListComponent {
  private readonly i18n = inject(I18nService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  readonly accounts = input.required<readonly Account[]>();
  readonly mode = input.required<AccountListMode>();
  /** The household's base currency: an account in another one says it is kept apart. */
  readonly baseCurrency = input('');
  /** The bank behind each linked account, by account id, from `GET /api/bank-connections`. */
  readonly bankNames = input<ReadonlyMap<string, string>>(new Map());
  readonly canWrite = input(false);
  /** The account a request is in flight for, so only its own buttons go quiet. */
  readonly busyId = input<string | null>(null);
  /** Usage of each card with a limit, by account id (#64). */
  readonly usage = input<ReadonlyMap<string, CreditUsage>>(new Map());
  /**
   * A card's hand-kept look-alike in the debt plan, by the card's id (ADR-0092): the row offers
   * **Follow this card**, which opens that debt's page with the dialog on this card.
   */
  readonly follows = input<ReadonlyMap<string, { id: string; name: string }>>(new Map());

  readonly editRequested = output<Account>();
  readonly correctBalanceRequested = output<Account>();
  readonly bankCorrectionRequested = output<Account>();
  readonly archiveRequested = output<Account>();
  readonly unarchiveRequested = output<Account>();
  readonly deleteRequested = output<Account>();

  protected readonly isCard = isCard;
  protected readonly actionsOf = handActions;
  protected readonly iconOf = accountIcon;

  /** A row in a type tab is linked when the bank sends it, else kept by hand. */
  protected rowMode(account: Account): RowMode {
    const mode = this.mode();
    if (mode !== 'open') {
      return mode;
    }
    return account.bank ? 'linked' : 'hand';
  }

  /**
   * A card's terms, when it has any: *"Due on day 28 · 22.9% APR"*, the statement day when no due
   * day is set. Every figure is the account's own; nothing is worked out here.
   */
  protected terms(account: Account): string | null {
    if (!isCard(account)) {
      return null;
    }
    const parts: string[] = [];
    if (account.dueDay != null) {
      parts.push(this.i18n.t('accounts.cards.dueOn', { day: account.dueDay }));
    } else if (account.statementDay != null) {
      parts.push(this.i18n.t('card.statementOn', { day: account.statementDay }));
    }
    if (account.apr) {
      parts.push(this.i18n.t('accounts.cards.apr', { apr: this.i18n.formatRate(account.apr) }));
    }
    return parts.length > 0 ? parts.join(' · ') : null;
  }

  protected title(account: Account): string {
    return account.lastFour
      ? this.i18n.t('accounts.nameWithDigits', { name: account.name, digits: account.lastFour })
      : account.name;
  }

  /** The row's one meta fact. */
  protected meta(account: Account): Said {
    const type = this.i18n.t(accountTypeKey(account.type));
    if (this.rowMode(account) === 'linked') {
      const bank = this.bankNames().get(account.id);
      return bank
        ? { key: 'accounts.linked.meta', params: { type, bank } }
        : { key: accountTypeKey(account.type) };
    }
    if (this.rowMode(account) === 'archived') {
      return {
        key: 'accounts.linked.meta',
        params: { type, bank: this.i18n.t('accounts.archivedTag') },
      };
    }
    const base = this.baseCurrency();
    if (base && account.currency !== base) {
      return {
        key: 'accounts.hand.foreign',
        params: { type, currency: account.currency, base },
      };
    }
    if (isCard(account) && compareAmounts(account.balance, '0') === -1) {
      return {
        key: 'accounts.hand.cardOwe',
        params: { amount: this.i18n.formatMoney(magnitude(account.balance), account.currency) },
      };
    }
    return { key: accountTypeKey(account.type) };
  }

  /** *By hand · Aug 9* once the server sends the newest row's date; else *By hand*. */
  protected handChip(account: Account): string {
    const day = account.lastActivityOn;
    return day
      ? this.i18n.t('accounts.owed.byHandOn', { date: shortDay(day, this.i18n) })
      : this.i18n.t('accounts.hand.chip');
  }

  protected syncedAt(account: Account): string | null {
    const at = account.bank?.lastSyncedAt;
    return at ? this.i18n.formatTime(at) : null;
  }

  /** The bank and Nightjar Budget agree to the cent. Absent figures are not agreement. */
  protected matches(account: Account): boolean {
    const difference = account.bank?.difference;
    return difference !== undefined && sameAmount(difference, '0');
  }

  /** Delete only where the server said there is nothing to lose; it decides again either way. */
  protected deletable(account: Account): boolean {
    return !isKnownToHaveHistory(account);
  }

  /** The menu shuts and focus goes back to its button before the request goes up. */
  protected choose(menu: HTMLDetailsElement, request: OutputEmitterRef<Account>, account: Account) {
    menu.open = false;
    menu.querySelector('summary')?.focus();
    request.emit(account);
  }

  protected closeMenus(refocus: boolean, keep?: Node): void {
    const open = this.host.nativeElement.querySelectorAll<HTMLDetailsElement>('details[open]');
    for (const menu of Array.from(open)) {
      if (keep && menu.contains(keep)) {
        continue;
      }
      const hadFocus = menu.contains(document.activeElement);
      menu.open = false;
      if (refocus && hadFocus) {
        menu.querySelector('summary')?.focus();
      }
    }
  }

  protected closeMenusOutside(event: Event): void {
    this.closeMenus(false, event.target as Node);
  }
}
