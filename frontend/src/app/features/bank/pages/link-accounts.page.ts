import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { firstValueFrom, merge } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { DateOnlyPipe, DateTimePipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { BankLinkCardComponent } from '../components/link-card.component';
import {
  BankLink,
  InvestmentLink,
  LinkChoice,
  LinkableAccount,
  LinkableDebt,
  LinkableInvestment,
  LoanLink,
  NotMovedRow,
  ProviderAccount,
} from '../data/bank.models';
import { BankService } from '../data/bank.service';
import { LinkForm, choiceFor, enableFor, linkForm } from '../data/link-form';

const NOT_MOVED_KEY: Readonly<Record<NotMovedRow['reason'], MessageKey>> = {
  CURRENCY: 'bank.notMoved.CURRENCY',
  TRANSFER: 'bank.notMoved.TRANSFER',
  RECONCILED: 'bank.notMoved.RECONCILED',
  ATTACHED: 'bank.notMoved.ATTACHED',
};

interface Row {
  account: ProviderAccount;
  form: LinkForm;
  createdLink: boolean;
  elsewhereLinked: boolean;
}

/**
 * Link accounts (rules 5 to 12). The list comes from SimpleFIN through the server, which checks a
 * save against the list it kept (rule 7a). One to one is also held here: an account chosen on one
 * card is not offered on another.
 */
@Component({
  selector: 'app-link-accounts-page',
  imports: [
    RouterLink,
    TranslatePipe,
    MoneyPipe,
    DateOnlyPipe,
    DateTimePipe,
    ErrorAlertComponent,
    BankLinkCardComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './link-accounts.page.html',
})
export class LinkAccountsPage {
  private readonly service = inject(BankService);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly connectionId = inject(ActivatedRoute).snapshot.paramMap.get('id') ?? '';

  protected readonly isOwner = this.auth.isOwner;
  protected readonly loading = signal(true);
  protected readonly loadError = signal<ApiError | null>(null);
  protected readonly rows = signal<readonly Row[]>([]);
  protected readonly messages = signal<readonly string[]>([]);
  /** When SimpleFIN gave the list on screen. */
  protected readonly listedAt = signal<string | null>(null);
  private readonly linkable = signal<readonly LinkableAccount[]>([]);
  private readonly links = signal<readonly BankLink[]>([]);
  private readonly investable = signal<readonly LinkableInvestment[]>([]);
  private readonly debtable = signal<readonly LinkableDebt[]>([]);
  private readonly tracked = signal<readonly InvestmentLink[]>([]);
  private readonly kept = signal<readonly LoanLink[]>([]);
  /** Accounts linked by something this screen does not list: another connection, a lost account. */
  private readonly taken = signal<ReadonlySet<string>>(new Set());

  protected readonly saving = signal(false);
  protected readonly saveError = signal<ApiError | null>(null);
  protected readonly incomplete = signal(false);
  /** Set once a save left rows behind; the page then shows them instead of the choices. */
  protected readonly notMoved = signal<readonly NotMovedRow[]>([]);
  protected readonly reasonKey = NOT_MOVED_KEY;
  /** Bumped on every form change, so the computed views below are read again. */
  private readonly tick = signal(0);

  protected readonly views = computed(() => {
    this.tick();
    const rows = this.rows();
    return rows.map((row) => {
      const value = row.form.getRawValue();
      return {
        row,
        action: value.action,
        chosen: value.accountId,
        chosenDate: value.syncFrom,
        type: value.type,
        /** The server's earliest date, when it refused this one. */
        tooEarly:
          (row.form.controls.syncFrom.errors?.['beforeOpening'] as string | undefined) ?? '',
        options: this.optionsFor(row, rows),
        investments: this.investmentsFor(row, rows),
        debts: this.debtsFor(row, rows),
      };
    });
  });

  protected readonly choices = computed<readonly LinkChoice[]>(() => {
    this.tick();
    return this.rows()
      .filter((row) => !row.elsewhereLinked)
      .map((row) => choiceFor(row.account, row.form, row.createdLink))
      .filter((choice): choice is LinkChoice => choice !== null);
  });

  constructor() {
    void this.load();
  }

  /** Asks SimpleFIN again, even with a list from the last 15 minutes. */
  protected refresh(): Promise<void> {
    return this.load(true);
  }

  protected async load(refresh = false): Promise<void> {
    this.loading.set(true);
    this.loadError.set(null);
    this.saveError.set(null);
    this.incomplete.set(false);
    await this.auth.ensureLoaded();
    if (!this.isOwner()) {
      this.loading.set(false);
      return;
    }
    try {
      const page = await firstValueFrom(this.service.connections());
      const list = await firstValueFrom(this.service.providerAccounts(this.connectionId, refresh));
      const mine = page.content.find((one) => one.id === this.connectionId);
      const own = mine?.links ?? [];
      this.tracked.set(mine?.investments ?? []);
      this.kept.set(mine?.loans ?? []);
      this.investable.set(list.linkableInvestments ?? []);
      this.debtable.set(list.linkableDebts ?? []);
      const listed = new Set(list.accounts.map((account) => account.linkId));
      this.links.set(own);
      this.linkable.set(list.linkableAccounts);
      this.messages.set(list.messages);
      this.listedAt.set(list.listedAt ?? null);
      this.taken.set(
        new Set(
          page.content
            .flatMap((connection) => connection.links)
            .filter((link) => !listed.has(link.id))
            .map((link) => link.accountId),
        ),
      );
      this.rows.set(list.accounts.map((account) => this.row(account, own)));
    } catch (thrown) {
      this.loadError.set(asApiError(thrown));
    } finally {
      this.loading.set(false);
    }
  }

  private row(account: ProviderAccount, own: readonly BankLink[]): Row {
    const link = own.find((one) => one.id === account.linkId);
    const form = linkForm(account);
    const controls = form.controls;
    const dateFor = (id: string): string => {
      if (id === account.linkedAccountId) {
        return account.syncFrom ?? '';
      }
      const option = this.linkable().find((one) => one.accountId === id);
      const usual = option?.defaultSyncFrom ?? '';
      // Never before the balance the account opened with, where the bank set it.
      const opened = option?.openedFromBankOn ?? '';
      return opened > usual ? opened : usual;
    };
    controls.syncFrom.setValue(dateFor(controls.accountId.value));
    enableFor(form);
    controls.accountId.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((id) => {
      controls.syncFrom.setValue(dateFor(id));
      // A choice to move rows was about the account chosen before.
      controls.move.setValue(false);
    });
    merge(controls.action.valueChanges, controls.assetId.valueChanges, controls.debtId.valueChanges)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => enableFor(form));
    merge(form.valueChanges, controls.action.valueChanges)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => this.tick.update((n) => n + 1));
    return {
      account,
      form,
      createdLink: account.createdAccount,
      elsewhereLinked:
        (account.linkId !== null && link === undefined) ||
        (account.investmentLinkId != null &&
          !this.tracked().some((one) => one.id === account.investmentLinkId)) ||
        (account.loanLinkId != null && !this.kept().some((one) => one.id === account.loanLinkId)),
    };
  }

  /** Debts in the bank account's currency, not chosen on another card (#165). */
  private debtsFor(row: Row, rows: readonly Row[]): readonly LinkableDebt[] {
    const chosen = new Set(
      rows
        .filter((other) => other !== row && other.form.controls.action.value === 'LOAN')
        .map((other) => other.form.controls.debtId.value)
        .filter((id) => id !== ''),
    );
    return this.debtable().filter(
      (one) => one.currency === row.account.currency && !chosen.has(one.debtId),
    );
  }

  /** Investments in the bank account's currency, not chosen on another card (#99). */
  private investmentsFor(row: Row, rows: readonly Row[]): readonly LinkableInvestment[] {
    const chosen = new Set(
      rows
        .filter((other) => other !== row && other.form.controls.action.value === 'INVEST')
        .map((other) => other.form.controls.assetId.value)
        .filter((id) => id !== ''),
    );
    const options = this.investable().filter(
      (one) => one.currency === row.account.currency && !chosen.has(one.assetId),
    );
    // The investment this bank account already tracks is not "linkable", but is its choice.
    const own = this.tracked().find((one) => one.id === row.account.investmentLinkId);
    if (own && !options.some((one) => one.assetId === own.assetId)) {
      options.push({ assetId: own.assetId, name: own.assetName, currency: own.currency });
    }
    return options;
  }

  /** Same currency, and not chosen on another card or linked somewhere this screen does not show. */
  private optionsFor(row: Row, rows: readonly Row[]): readonly LinkableAccount[] {
    const chosen = new Set(
      rows
        .filter((other) => other !== row && other.form.controls.action.value === 'LINK')
        .map((other) => other.form.controls.accountId.value),
    );
    const options = this.linkable().filter(
      (one) =>
        one.currency === row.account.currency &&
        !chosen.has(one.accountId) &&
        !this.taken().has(one.accountId),
    );
    // An archived account is not linkable, but a link it already has must still be shown.
    const link = this.links().find((one) => one.id === row.account.linkId);
    if (link && !options.some((one) => one.accountId === link.accountId)) {
      options.push({
        accountId: link.accountId,
        name: link.accountName,
        currency: link.currency ?? row.account.currency ?? '',
        defaultSyncFrom: link.syncFrom,
      });
    }
    return options;
  }

  /**
   * `422`/`400 sync-from-before-opening` names the date, not the card: every Sync from before it on
   * a link is marked under its field. False when none is, so the alert says it instead.
   */
  private markTooEarly(error: ApiError): boolean {
    const earliest = error.params['openedFromBankOn'];
    if (error.code !== 'sync-from-before-opening' || typeof earliest !== 'string') {
      return false;
    }
    const early = this.rows().filter((row) => {
      const value = row.form.getRawValue();
      return value.action === 'LINK' && value.syncFrom !== '' && value.syncFrom < earliest;
    });
    early.forEach((row) => row.form.controls.syncFrom.setErrors({ beforeOpening: earliest }));
    this.tick.update((n) => n + 1);
    return early.length > 0;
  }

  protected async save(): Promise<void> {
    if (this.saving()) {
      return;
    }
    const invalid = this.rows().filter((row) => !row.elsewhereLinked && row.form.invalid);
    invalid.forEach((row) => row.form.markAllAsTouched());
    this.incomplete.set(invalid.length > 0);
    const choices = this.choices();
    if (invalid.length > 0 || choices.length === 0) {
      return;
    }
    this.saving.set(true);
    this.saveError.set(null);
    try {
      const saved = await firstValueFrom(this.service.saveLinks(this.connectionId, choices));
      if (saved.notMovedRows.length > 0) {
        // Stay, and list them: they are fixed by hand. Nothing about them is kept elsewhere.
        this.notMoved.set(saved.notMovedRows);
        return;
      }
      await this.router.navigate(['/bank-connections'], { queryParams: { saved: 1 } });
    } catch (thrown) {
      const error = asApiError(thrown);
      if (!this.markTooEarly(error)) {
        this.saveError.set(error);
      }
    } finally {
      this.saving.set(false);
    }
  }
}
