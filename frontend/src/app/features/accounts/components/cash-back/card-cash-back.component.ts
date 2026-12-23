import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../../core/api-error';
import { AuthService } from '../../../../core/auth.service';
import { DateOnlyPipe, MoneyPipe, RatePipe } from '../../../../core/i18n/format.pipes';
import { I18nService } from '../../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../../core/i18n/t.pipe';
import { ConfirmDialogComponent } from '../../../../shared/components/confirm-dialog.component';
import { ErrorAlertComponent } from '../../../../shared/components/error-alert.component';
import { Account } from '../../data/account.models';
import { AccountsService } from '../../data/accounts.service';
import { CashBack, CashBackSummary, RecordCashBackRequest } from '../../data/cash-back.models';
import { CashBackService } from '../../data/cash-back.service';
import { localToday } from '../../data/card.models';
import { CashBackRateComponent } from './cash-back-rate.component';
import { RecordCashBackComponent } from './record-cash-back.component';

/** What the section needs of the card page's card. */
export interface CashBackCard {
  accountId: string;
  name: string;
  currency: string;
  archived: boolean;
}

/**
 * A card's **Cash back** section (#148, docs/features/money-flow.md "Cash back"): what it earned
 * this year and last, its reward rate and the estimate it gives, the recent cash back with Undo,
 * and **Record cash back**. Every figure is the server's.
 *
 * Self-contained, beside the card's other sections: it reads its own figures and accounts, and
 * says `changed` after a write so the page re-reads what the card owes. A server a release behind
 * has no cash back (`404`): the section then draws nothing. A `VIEWER` sees the figures only.
 */
@Component({
  selector: 'app-card-cash-back',
  imports: [
    TranslatePipe,
    MoneyPipe,
    DateOnlyPipe,
    RatePipe,
    ErrorAlertComponent,
    ConfirmDialogComponent,
    RecordCashBackComponent,
    CashBackRateComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './card-cash-back.component.html',
  styleUrl: './card-cash-back.component.css',
})
export class CardCashBackComponent {
  private readonly service = inject(CashBackService);
  private readonly accountsService = inject(AccountsService);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);

  readonly card = input.required<CashBackCard>();
  /** A write moved money: the page re-reads what the card owes. */
  readonly changed = output<void>();

  protected readonly summary = signal<CashBackSummary | null>(null);
  protected readonly loadError = signal<ApiError | null>(null);
  private readonly accounts = signal<readonly Account[]>([]);

  protected readonly recording = signal(false);
  protected readonly rating = signal(false);
  protected readonly undoing = signal<CashBack | null>(null);
  protected readonly busy = signal(false);
  protected readonly dialogError = signal<ApiError | null>(null);
  protected readonly notice = signal('');
  protected readonly pageError = signal<ApiError | null>(null);

  protected readonly today = localToday();

  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return (role === 'OWNER' || role === 'MEMBER') && !this.card().archived;
  });

  /** Where a deposit may go: open, in the card's currency, and not the card itself. */
  protected readonly depositAccounts = computed(() => {
    const card = this.card();
    return this.accounts().filter(
      (account) =>
        !account.archived && account.currency === card.currency && account.id !== card.accountId,
    );
  });

  /** The card as the bank offer asks about it: linked or not. */
  protected readonly cardEnd = computed(() => {
    const card = this.card();
    const account = this.accounts().find((one) => one.id === card.accountId);
    return { id: card.accountId, name: card.name, bank: account?.bank ?? null };
  });

  /** Only a different card reads again; the page re-reading the same card does not. */
  private readonly cardId = computed(() => this.card().accountId);

  constructor() {
    effect(() => {
      const id = this.cardId();
      untracked(() => void this.load(id));
    });
  }

  private async load(id: string): Promise<void> {
    this.loadError.set(null);
    try {
      this.summary.set(await firstValueFrom(this.service.summary(id)));
    } catch (thrown) {
      const error = asApiError(thrown);
      // A server a release behind has no cash back: say nothing at all.
      this.summary.set(null);
      if (error.status !== 404) {
        this.loadError.set(error);
      }
    }
    try {
      this.accounts.set((await firstValueFrom(this.accountsService.list(false))).content);
    } catch {
      this.accounts.set([]);
    }
  }

  protected openRecord(): void {
    this.reset();
    this.recording.set(true);
  }

  protected openRate(): void {
    this.reset();
    this.rating.set(true);
  }

  protected openUndo(cashBack: CashBack): void {
    this.reset();
    this.undoing.set(cashBack);
  }

  protected close(): void {
    this.reset();
  }

  protected async record(request: RecordCashBackRequest): Promise<void> {
    const card = this.card();
    await this.run(async () => {
      await firstValueFrom(this.service.record(card.accountId, request));
      this.changed.emit();
      return this.i18n.t('card.cashBack.recorded', { amount: this.money(request.amount) });
    });
  }

  protected async saveRate(rate: string | null): Promise<void> {
    const card = this.card();
    await this.run(async () => {
      this.summary.set(await firstValueFrom(this.service.rate(card.accountId, rate)));
      return this.i18n.t(rate === null ? 'card.cashBack.rateRemoved' : 'card.cashBack.rateSaved');
    });
  }

  protected async undo(): Promise<void> {
    const cashBack = this.undoing();
    if (!cashBack) {
      return;
    }
    await this.run(async () => {
      await firstValueFrom(this.service.remove(this.card().accountId, cashBack.id));
      this.changed.emit();
      return this.i18n.t('card.cashBack.undone', { amount: this.money(cashBack.amount) });
    });
    const refused = this.dialogError();
    if (refused) {
      this.reset();
      this.pageError.set(refused);
    }
  }

  protected undoMessage(cashBack: CashBack): string {
    const params = {
      amount: this.money(cashBack.amount),
      date: this.i18n.formatDate(cashBack.date),
      account: cashBack.accountName,
    };
    // A cash back that used the bank's row lets go of it; one that recorded its row deletes it
    // (or, once the bank has matched that row, the server refuses and says why).
    return cashBack.recordedTransaction
      ? this.i18n.t('card.cashBack.undoBody', params)
      : this.i18n.t('card.cashBack.undoBodyBank', params);
  }

  /** One write; its failure stays beside the dialog that caused it, and success re-reads. */
  private async run(request: () => Promise<string>): Promise<void> {
    this.busy.set(true);
    this.dialogError.set(null);
    try {
      const said = await request();
      this.reset();
      this.notice.set(said);
      await this.load(this.card().accountId);
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.busy.set(false);
    }
  }

  private reset(): void {
    this.pageError.set(null);
    this.recording.set(false);
    this.rating.set(false);
    this.undoing.set(null);
    this.dialogError.set(null);
  }

  private money(amount: string): string {
    return this.i18n.formatMoney(amount, this.card().currency);
  }
}
