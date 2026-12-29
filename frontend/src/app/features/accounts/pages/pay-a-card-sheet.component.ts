import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { I18nService } from '../../../core/i18n/i18n.service';
import { LastAccountService } from '../../../core/last-account.service';
import { PayACardComponent } from '../components/pay-a-card.component';
import { Account } from '../data/account.models';
import { AccountsService } from '../data/accounts.service';
import {
  CardPaymentsRequest,
  NoticeTools,
  lumpSumNotice,
  payableCards,
} from '../data/card-payment.models';
import { localToday } from '../data/card.models';
import { CardsService } from '../data/cards.service';
import { PlannedExtra } from '../../debt/data/planned-extra.models';
import { PlannedExtrasService } from '../../debt/data/planned-extras.service';

/**
 * **Pay a card**, wired up: the one place that reads the accounts and each card's minimum and posts
 * `POST /api/card-payments`, so Transactions and the check-in open the same sheet and say the same
 * thing afterwards. Not routed; the page that opens it owns what happens next.
 *
 * The accounts are read when the sheet opens, not borrowed from the page behind it, so what a card
 * "owes" is as of now. The `paid` output carries the sentences for the toast: the page shows them
 * and reloads what it shows.
 */
@Component({
  selector: 'app-pay-a-card-sheet',
  imports: [PayACardComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (ready()) {
      <app-pay-a-card
        [cards]="cards()"
        [accounts]="accounts()"
        [minimums]="minimums()"
        [paysDebts]="paysDebts()"
        [plannedExtras]="plannedExtras()"
        [countExtra]="countExtra()"
        [pickedExtraId]="pickedExtraId()"
        [initialCardId]="cardId()"
        [defaultAccountId]="defaultSource()"
        [today]="today"
        [busy]="busy()"
        [error]="error()"
        (minimumNeeded)="loadMinimum($event)"
        (extrasNeeded)="loadExtras($event)"
        (submitted)="submit($event)"
        (closed)="closed.emit()"
      />
    }
  `,
})
export class PayACardSheetComponent {
  private readonly accountsService = inject(AccountsService);
  private readonly cardsService = inject(CardsService);
  private readonly plannedExtrasService = inject(PlannedExtrasService);
  private readonly lastAccount = inject(LastAccountService);
  private readonly i18n = inject(I18nService);

  /** The card to open on, or `''` for the one that owes most. */
  readonly cardId = input('');
  /** Opened from *Pay extra* (#172): that card's planned extra starts counted. */
  readonly countExtra = input(false);
  readonly pickedExtraId = input<string | null>(null);

  /** The sentences to tell the person, once the payment is recorded. */
  readonly paid = output<readonly string[]>();
  readonly closed = output<void>();

  protected readonly accounts = signal<readonly Account[]>([]);
  protected readonly ready = signal(false);
  protected readonly minimums = signal<Readonly<Record<string, string | null>>>({});
  /** The debt each card's payment pays down, from the same page as its minimum (#172). */
  protected readonly paysDebts = signal<Readonly<Record<string, string | null>>>({});
  /** The planned extras of each month the sheet has shown, `YYYY-MM` → rows. */
  protected readonly plannedExtras = signal<Readonly<Record<string, readonly PlannedExtra[]>>>({});
  protected readonly busy = signal(false);
  protected readonly error = signal<ApiError | null>(null);
  protected readonly today = localToday();

  protected readonly cards = computed(() => payableCards(this.accounts()));
  protected readonly defaultSource = computed(() =>
    this.lastAccount.pick(
      'card-payment',
      this.accounts().filter((account) => !account.archived && account.type !== 'CREDIT_CARD'),
    ),
  );

  private readonly asked = new Set<string>();
  private readonly monthsAsked = new Set<string>();

  constructor() {
    void this.open();
  }

  private async open(): Promise<void> {
    try {
      this.accounts.set((await firstValueFrom(this.accountsService.list())).content);
    } catch (thrown) {
      this.error.set(asApiError(thrown));
    }
    this.ready.set(true);
  }

  /** The card's page is where its minimum is reported. A failure is "none", never a blocker. */
  protected async loadMinimum(accountId: string): Promise<void> {
    if (this.asked.has(accountId)) {
      return;
    }
    this.asked.add(accountId);
    let minimum: string | null = null;
    let paysDebtId: string | null = null;
    try {
      const card = await firstValueFrom(this.cardsService.get(accountId));
      minimum = card.minimumPayment ?? null;
      paysDebtId = card.paysDebtId ?? null;
    } catch {
      minimum = null;
    }
    this.paysDebts.update((known) => ({ ...known, [accountId]: paysDebtId }));
    this.minimums.update((known) => ({ ...known, [accountId]: minimum }));
  }

  /**
   * A month's planned extras, for *Counts toward {Month}'s planned extra* (#172). A failure, or a
   * server a release behind, is "none": the sheet pays the card as before.
   */
  protected async loadExtras(month: string): Promise<void> {
    if (this.monthsAsked.has(month)) {
      return;
    }
    this.monthsAsked.add(month);
    let rows: readonly PlannedExtra[] = [];
    try {
      rows = (await firstValueFrom(this.plannedExtrasService.list({ month }))).content;
    } catch {
      rows = [];
    }
    this.plannedExtras.update((known) => ({ ...known, [month]: rows }));
  }

  protected async submit(request: CardPaymentsRequest): Promise<void> {
    this.busy.set(true);
    this.error.set(null);
    try {
      const response = await firstValueFrom(this.cardsService.payCards(request));
      this.lastAccount.remember('card-payment', request.fromAccountId);
      const names = new Map(this.accounts().map((account) => [account.id, account.name]));
      const currency =
        this.accounts().find((account) => account.id === request.cards[0]?.accountId)?.currency ??
        '';
      const tools: NoticeTools = {
        t: (key, params) => this.i18n.t(key, params),
        money: (amount, code) => this.i18n.formatMoney(amount, code),
        month: (month) => this.i18n.formatMonth(month),
      };
      this.paid.emit(lumpSumNotice(response, (id) => names.get(id) ?? '', currency, tools));
    } catch (thrown) {
      this.error.set(asApiError(thrown));
    } finally {
      this.busy.set(false);
    }
  }
}
