import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { map } from 'rxjs/operators';
import { ApiError, asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { DateOnlyPipe, PeriodPipe, MoneyPipe, RatePipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey, MessageParams } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { sameAmount } from '../../../core/money';
import { LastAccountService } from '../../../core/last-account.service';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { TransfersService } from '../../transactions/data/transfers.service';
import { Bill } from '../../bills/data/bills.models';
import { BillsService } from '../../bills/data/bills.service';
import { currentPeriod } from '../../../core/period';
import { ImportCardRule } from '../../import/data/import.models';
import { ImportCardRulesService } from '../../import/data/import-card-rules.service';
import { CardImportRulesComponent } from '../components/card-import-rules.component';
import { CardCashBackComponent } from '../components/cash-back/card-cash-back.component';
import { AddCardToPlanComponent } from '../components/add-card-to-plan.component';
import { CardChargeComponent } from '../components/card-charge.component';
import { CardPaymentNoticeComponent } from '../components/card-payment-notice.component';
import { PayCardComponent } from '../components/pay-card.component';
import { Account } from '../data/account.models';
import { AccountsService } from '../data/accounts.service';
import {
  AddCardToPlanRequest,
  Card,
  CardCharge,
  CardChargeRequest,
  CardItem,
  CardPayment,
  PayCardRequest,
  localToday,
  unpaidAge,
} from '../data/card.models';
import { CardsService } from '../data/cards.service';
import { CreditUsageComponent } from '../../../shared/components/credit-usage.component';
import { UsageThresholds, percentRatio } from '../../../shared/credit-usage';
import { UsageThresholdsComponent } from '../components/usage-thresholds.component';
import { AdviceService } from '../../advice/data/advice.service';
import { MoneyAdvice, Tip, overByLineFor, tipsForCard } from '../../advice/data/advice.models';
import { CardAdviceComponent } from '../../advice/components/card-advice.component';
import { NoticeTools, payFromNotice } from '../data/card-payment.models';
import { BankBalanceNoteComponent } from '../../bank/components/balance-note.component';

interface Said {
  readonly key: MessageKey;
  readonly params?: MessageParams;
}

/**
 * A credit card's page (docs/features/money-flow.md, "Card items"): what it owes against its
 * limit, its unpaid items with their ages, its recent payments, and the four things to do with it.
 * A `VIEWER` sees every figure and none of the actions; the server refuses them a write anyway.
 */
@Component({
  selector: 'app-card-page',
  imports: [
    RouterLink,
    TranslatePipe,
    MoneyPipe,
    RatePipe,
    DateOnlyPipe,
    PeriodPipe,
    ErrorAlertComponent,
    NoHouseholdComponent,
    ConfirmDialogComponent,
    PayCardComponent,
    CardPaymentNoticeComponent,
    CardChargeComponent,
    AddCardToPlanComponent,
    CardImportRulesComponent,
    CardCashBackComponent,
    CreditUsageComponent,
    UsageThresholdsComponent,
    CardAdviceComponent,
    BankBalanceNoteComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './card.page.html',
  styleUrl: './card.page.css',
})
export class CardPage {
  private readonly cards = inject(CardsService);
  private readonly importRules = inject(ImportCardRulesService);
  private readonly accountsService = inject(AccountsService);
  private readonly billsService = inject(BillsService);
  private readonly transfers = inject(TransfersService);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);
  private readonly lastAccount = inject(LastAccountService);
  private readonly adviceService = inject(AdviceService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  /**
   * `?pay=<account id>`, from a tip elsewhere: open Pay from on that account, whole balance —
   * **once**. It is consumed and taken out of the address as soon as it is acted on, so a reload,
   * Back, or the re-read after a payment never reopens a sheet prefilled to pay the card again.
   */
  private payAsked: string | null = this.route.snapshot.queryParamMap.get('pay');

  private readonly id = toSignal(
    inject(ActivatedRoute).paramMap.pipe(map((params) => params.get('id') ?? '')),
    { initialValue: '' },
  );

  protected readonly loading = signal(true);
  protected readonly loadError = signal<ApiError | null>(null);
  protected readonly noHousehold = signal(false);
  protected readonly card = signal<Card | null>(null);
  private readonly accounts = signal<readonly Account[]>([]);
  /** This month's bills whose Paid from is this card, and what they come to. */
  protected readonly bills = signal<readonly Bill[]>([]);
  protected readonly billsTotal = signal<string | null>(null);
  /** The import rules for this card, or `null` when they could not be read (a server behind). */
  protected readonly rules = signal<readonly ImportCardRule[] | null>(null);
  protected readonly rulesBusy = signal(false);
  protected readonly rulesNotice = signal(false);

  protected readonly paying = signal(false);
  protected readonly charging = signal<CardCharge | null>(null);
  protected readonly planning = signal(false);
  protected readonly undoing = signal<CardPayment | null>(null);
  /**
   * The household's usage thresholds (#31), or `null` when they could not be read (a server a
   * release behind): then the summary and **Usage notes** are not offered.
   */
  protected readonly thresholds = signal<UsageThresholds | null>(null);
  protected readonly editingLevels = signal(false);
  protected readonly dialogBusy = signal(false);
  protected readonly dialogError = signal<ApiError | null>(null);
  protected readonly notice = signal<readonly string[]>([]);
  /** A refused undo: the confirmation has nowhere to say it, so the page does. */
  protected readonly pageError = signal<ApiError | null>(null);

  protected readonly today = localToday();

  /** Over by and tips, or `null` when they could not be read: a convenience beside the card. */
  private readonly advice = signal<MoneyAdvice | null>(null);
  protected readonly adviceCurrency = computed(() => this.advice()?.currency ?? '');
  protected readonly cardTips = computed(() => tipsForCard(this.advice()?.tips ?? [], this.id()));
  protected readonly overByLine = computed(() =>
    overByLineFor(this.advice()?.overBy ?? null, this.id()),
  );
  protected readonly tipBusy = signal<string | null>(null);
  /** Set when Pay from was opened from a tip: its account, and the whole balance. */
  protected readonly payFrom = signal<string | null>(null);

  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });

  /** Where a payment may come from: open, in the card's currency, and not the card itself. */
  protected readonly sources = computed(() => {
    const card = this.card();
    return card
      ? this.accounts().filter(
          (account) =>
            !account.archived &&
            account.currency === card.currency &&
            account.id !== card.accountId,
        )
      : [];
  });

  protected readonly defaultSource = computed(() =>
    this.lastAccount.pick('card-payment', this.sources()),
  );

  /** "35% of your £5,000.00 limit", or `null` without a limit. */
  protected readonly limitSaid = computed<Said | null>(() => {
    const card = this.card();
    if (!card?.creditLimit || card.utilization === null) {
      return null;
    }
    return {
      key: 'card.ofLimit',
      params: {
        percent: this.i18n.formatPercent(card.utilization),
        limit: this.i18n.formatMoney(card.creditLimit, card.currency),
      },
    };
  });

  protected readonly unpaidSaid = computed((): Said => {
    const card = this.card();
    const count = card?.unpaidCount ?? 0;
    return count === 1 ? { key: 'card.unpaidOne' } : { key: 'card.unpaidMany', params: { count } };
  });

  constructor() {
    effect(() => {
      const id = this.id();
      if (id !== '') {
        untracked(() => void this.load(id));
      }
    });
  }

  protected age(item: CardItem) {
    return unpaidAge(item.date, this.today);
  }

  /** What an item came to, when a payment has paid part of it; else `null`. */
  protected spent(item: CardItem): string | null {
    const whole = item.amount.startsWith('-') ? item.amount.slice(1) : item.amount;
    return sameAmount(whole, item.owed) ? null : whole;
  }

  protected async load(id = this.id()): Promise<void> {
    this.loading.set(true);
    this.loadError.set(null);
    await this.auth.ensureLoaded();
    if (!this.auth.membership()) {
      this.noHousehold.set(true);
      this.loading.set(false);
      return;
    }
    try {
      await this.read(id);
      this.noHousehold.set(false);
      const asked = this.payAsked;
      if (asked) {
        this.payAsked = null;
        void this.router.navigate([], {
          relativeTo: this.route,
          queryParams: { pay: null },
          queryParamsHandling: 'merge',
          replaceUrl: true,
        });
        if (this.canWrite() && !this.card()?.archived) {
          this.openPayFrom(asked);
        }
      }
    } catch (thrown) {
      const error = asApiError(thrown);
      if (error.status === 403) {
        this.noHousehold.set(true);
      } else {
        this.loadError.set(error);
      }
    } finally {
      this.loading.set(false);
    }
  }

  private async read(id: string): Promise<void> {
    const [card, accounts, bills] = await Promise.all([
      firstValueFrom(this.cards.get(id)),
      firstValueFrom(this.accountsService.list()),
      firstValueFrom(this.billsService.list(currentPeriod(), false)),
    ]);
    this.card.set(card);
    this.accounts.set(accounts.content);
    this.bills.set(bills.content.filter((bill) => bill.paidFromAccountId === id));
    this.billsTotal.set(
      (bills.byAccount ?? []).find((group) => group.accountId === id)?.total ?? null,
    );
    // Not awaited: the rules are a convenience beside the card, and never hold the page up.
    void this.readRules(id);
    if (card.usage) {
      void this.readThresholds();
    }
    void this.readAdvice();
  }

  /** Beside the card, as the rules are: failing to read them never fails the page. */
  private async readThresholds(): Promise<void> {
    try {
      this.thresholds.set((await firstValueFrom(this.cards.usage())).thresholds);
    } catch {
      this.thresholds.set(null);
    }
  }

  protected levelsParams(levels: UsageThresholds): MessageParams {
    return {
      note: this.i18n.formatPercent(percentRatio(levels.notePercent)),
      warning: this.i18n.formatPercent(percentRatio(levels.warningPercent)),
      high: this.i18n.formatPercent(percentRatio(levels.highPercent)),
    };
  }

  protected openLevels(): void {
    this.reset();
    this.editingLevels.set(true);
  }

  protected async saveLevels(levels: UsageThresholds): Promise<void> {
    await this.run(async () => {
      this.thresholds.set(await firstValueFrom(this.cards.setThresholds(levels)));
      return [this.i18n.t('creditUsage.levelsSaved')];
    });
  }

  /** Cash back moved money (#148): what the card owes is read again, quietly. */
  protected refresh(): void {
    void this.read(this.id()).catch(() => undefined);
  }

  /** Over by and tips: failing to read them never fails the page. */
  private async readAdvice(): Promise<void> {
    try {
      this.advice.set(await firstValueFrom(this.adviceService.get(currentPeriod())));
    } catch {
      this.advice.set(null);
    }
  }

  /**
   * Opens Pay from as a tip suggests: from its checking account, the whole balance ticked. The
   * person still chooses and saves; the tip itself records nothing.
   */
  protected payFromTip(tip: Tip): void {
    this.openPayFrom(tip.fromAccountId);
  }

  private openPayFrom(accountId: string | null): void {
    this.reset();
    const source = this.sources().find((account) => account.id === accountId);
    this.payFrom.set(source ? source.id : null);
    this.paying.set(true);
  }

  /** Hides a tip for the household. It moves no money; the tips are read again. */
  protected async dismissTip(key: string): Promise<void> {
    this.tipBusy.set(key);
    this.pageError.set(null);
    try {
      await firstValueFrom(this.adviceService.dismiss(key));
      this.notice.set([this.i18n.t('advice.tips.dismissed')]);
      await this.readAdvice();
    } catch (thrown) {
      this.pageError.set(asApiError(thrown));
    } finally {
      this.tipBusy.set(null);
    }
  }

  /** A convenience beside the card: failing to read it never fails the page. */
  private async readRules(id: string): Promise<void> {
    try {
      this.rules.set((await firstValueFrom(this.importRules.list(id))).content);
    } catch {
      this.rules.set(null);
    }
  }

  protected async removeRule(rule: ImportCardRule): Promise<void> {
    const card = this.card();
    if (!card) {
      return;
    }
    this.rulesBusy.set(true);
    this.rulesNotice.set(false);
    this.pageError.set(null);
    try {
      await firstValueFrom(this.importRules.remove(card.accountId, rule.id));
      await this.readRules(card.accountId);
      this.rulesNotice.set(true);
    } catch (thrown) {
      this.pageError.set(asApiError(thrown));
    } finally {
      this.rulesBusy.set(false);
    }
  }

  // ---------------------------------------------------------------------------- the actions

  protected openPay(): void {
    this.reset();
    this.paying.set(true);
  }

  protected openCharge(kind: CardCharge): void {
    this.reset();
    this.charging.set(kind);
  }

  protected openPlan(): void {
    this.reset();
    this.planning.set(true);
  }

  protected openUndo(payment: CardPayment): void {
    this.reset();
    this.undoing.set(payment);
  }

  protected async pay(request: PayCardRequest): Promise<void> {
    const card = this.card();
    if (!card) {
      return;
    }
    await this.run(async () => {
      const paid = await firstValueFrom(this.cards.pay(card.accountId, request));
      this.lastAccount.remember('card-payment', request.fromAccountId);
      return payFromNotice(paid, this.tools());
    });
  }

  protected async charge(request: CardChargeRequest): Promise<void> {
    const card = this.card();
    if (!card) {
      return;
    }
    await this.run(async () => {
      await firstValueFrom(this.cards.charge(card.accountId, request));
      return [
        this.i18n.t(request.kind === 'INTEREST' ? 'card.interestLogged' : 'card.feeLogged', {
          amount: this.money(request.amount),
        }),
      ];
    });
  }

  protected async addToPlan(request: AddCardToPlanRequest): Promise<void> {
    const card = this.card();
    if (!card) {
      return;
    }
    await this.run(async () => {
      await firstValueFrom(this.cards.addToPlan(card.accountId, request));
      return [this.i18n.t('card.addedToPlan')];
    });
  }

  /** Stop counting this (#172): the payment stays; only what it counted toward the plan goes. */
  protected async stopCounting(payment: CardPayment): Promise<void> {
    await this.run(async () => {
      await firstValueFrom(this.cards.stopCountingExtra(payment.transferGroupId));
      return [this.i18n.t('card.stoppedCounting')];
    });
    const refused = this.dialogError();
    if (refused) {
      this.reset();
      this.pageError.set(refused);
    }
  }

  protected async undo(): Promise<void> {
    const payment = this.undoing();
    if (!payment) {
      return;
    }
    await this.run(async () => {
      await firstValueFrom(this.transfers.remove(payment.transferGroupId));
      return [this.i18n.t('card.undone', { amount: this.money(payment.amount) })];
    });
    const refused = this.dialogError();
    if (refused) {
      this.reset();
      this.pageError.set(refused);
    }
  }

  /** What the bank says about this card's account, when it is linked (rule 33g). */
  protected readonly bank = computed(
    () => this.accounts().find((account) => account.id === this.card()?.accountId)?.bank ?? null,
  );

  /** Whether this card is linked to the bank, so its side of a payment may already be in. */
  protected readonly cardLinked = computed(() =>
    this.accounts().some((account) => account.id === this.card()?.accountId && !!account.bank),
  );

  protected undoMessage(payment: CardPayment): string {
    const body = this.i18n.t('card.undoBody', {
      amount: this.money(payment.amount),
      date: this.i18n.formatDate(payment.date),
    });
    // With a linked bank account, a half the bank brought in is kept (rule 30).
    return this.accounts().some((account) => account.bank)
      ? `${body} ${this.i18n.t('bank.undoKeepsBankRows')}`
      : body;
  }

  protected close(): void {
    this.reset();
  }

  /** One write; its failure stays beside the sheet that caused it, and success reloads. */
  private async run(request: () => Promise<readonly string[]>): Promise<void> {
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      const said = await request();
      this.reset();
      this.notice.set(said);
      await this.read(this.id());
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  private reset(): void {
    this.pageError.set(null);
    this.paying.set(false);
    this.payFrom.set(null);
    this.charging.set(null);
    this.planning.set(false);
    this.undoing.set(null);
    this.editingLevels.set(false);
    this.dialogError.set(null);
  }

  private tools(): NoticeTools {
    return {
      t: (key, params) => this.i18n.t(key, params),
      money: (amount, currency) => this.i18n.formatMoney(amount, currency),
    };
  }

  private money(amount: string | null | undefined): string {
    return this.i18n.formatMoney(amount, this.card()?.currency ?? '');
  }
}
