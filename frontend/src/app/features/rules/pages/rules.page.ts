import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { Account } from '../../accounts/data/account.models';
import { BankPairsService } from '../../bank/data/bank-pairs.service';
import { StatementNameDraft, StatementNamesService } from '../../bills/data/statement-names';
import { AssetsService } from '../../assets/data/assets.service';
import { AccountsService } from '../../accounts/data/accounts.service';
import { CategoriesService } from '../../categories/data/categories.service';
import { Category } from '../../categories/data/category.models';
import { RuleDialogComponent } from '../components/rule-dialog.component';
import { StatementNameDialogComponent } from '../components/statement-name-dialog.component';
import {
  ApplyPreview,
  BankRowRule,
  BillRule,
  RecentMatch,
  Rule,
  RuleDraft,
  RuleFormValue,
  buildRuleRequest,
  RulesOverview,
  matchKindKey,
  moved,
} from '../data/rules.models';
import { RulesService } from '../data/rules.service';

/** What the dialog is open for. */
interface DialogTarget {
  rule: Rule | null;
  draft: RuleDraft | null;
}

/** A notice after an action: a message, and an undo when there is one. */
interface Notice {
  text: string;
  undoRunId?: string;
}

/** A row of *It pays a bill*, with its lines worked out once. */
interface BillRow {
  name: BillRule;
  pays: string;
  recent: string;
}

/** A row of *Bank rows*, with its line worked out once. */
interface BankRow {
  row: BankRowRule;
  line: string;
}

/**
 * Rules: every kind of automatic rule in one place (`docs/features/rules.md`, #196), each section
 * shown when it has something in it. *Give it a category* is the rules of
 * `docs/features/transaction-rules.md`, in the order they are tried, with Edit, Delete, Move up and
 * down, and *Apply to past rows*. *It pays a bill* is the bills' statement names, changed through
 * the bill form's own `PUT`. *Bank rows* is the remembered answers, taken back with *Ask again*.
 *
 * Smart: it fetches and holds the state; the dialogs take inputs and emit outputs. A `VIEWER` sees
 * the lists and no buttons; the server refuses their writes regardless.
 *
 * "Create a rule from this row" arrives here with a {@link RuleDraft} in the navigation's state —
 * never in the URL, where a payee would sit in the browser's history.
 */
@Component({
  selector: 'app-rules-page',
  imports: [
    TranslatePipe,
    MoneyPipe,
    DateOnlyPipe,
    ErrorAlertComponent,
    NoHouseholdComponent,
    ConfirmDialogComponent,
    ModalDirective,
    RuleDialogComponent,
    StatementNameDialogComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './rules.page.html',
  styleUrl: './rules.page.css',
})
export class RulesPage {
  private readonly service = inject(RulesService);
  private readonly statementNames = inject(StatementNamesService);
  private readonly bankPairs = inject(BankPairsService);
  private readonly categoriesService = inject(CategoriesService);
  private readonly accountsService = inject(AccountsService);
  private readonly assetsService = inject(AssetsService);
  protected readonly investments = signal<readonly { id: string; name: string }[]>([]);

  /** #161: a server or a list that fails leaves the investment choice off the form. */
  private async loadInvestments(): Promise<void> {
    try {
      const assets = await firstValueFrom(this.assetsService.list('ACTIVE'));
      this.investments.set(
        assets.content
          .filter((asset) => asset.kind === 'INVESTMENT')
          .map((asset) => ({ id: asset.id, name: asset.name })),
      );
    } catch {
      this.investments.set([]);
    }
  }
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);
  private readonly router = inject(Router);

  protected readonly loading = signal(true);
  protected readonly loadError = signal<ApiError | null>(null);
  protected readonly noHousehold = signal(false);
  protected readonly overview = signal<RulesOverview | null>(null);
  protected readonly rules = computed<readonly Rule[]>(
    () => this.overview()?.categorise.map((one) => one.rule) ?? [],
  );
  /** Each categorise rule's recent line, by id. */
  protected readonly recentLines = computed(() => {
    const lines = new Map<string, string>();
    const overview = this.overview();
    for (const one of overview?.categorise ?? []) {
      lines.set(one.rule.id, this.recentLine(one.recent, overview?.recentDays ?? 90));
    }
    return lines;
  });
  protected readonly billRows = computed<readonly BillRow[]>(() => {
    const overview = this.overview();
    return (overview?.bills ?? []).map((name) => ({
      name,
      pays:
        name.amountFrom === name.amountTo
          ? this.i18n.t('rules.bill.pays', {
              bill: name.billName,
              amount: this.i18n.formatMoney(name.amountTo, name.currency),
            })
          : this.i18n.t('rules.bill.paysRange', {
              bill: name.billName,
              from: this.i18n.formatMoney(name.amountFrom, name.currency),
              to: this.i18n.formatMoney(name.amountTo, name.currency),
            }),
      recent: this.recentLine(name.recent, overview?.recentDays ?? 90),
    }));
  });
  protected readonly bankRows = computed<readonly BankRow[]>(() =>
    (this.overview()?.bankRows ?? []).map((row) => ({
      row,
      line: this.i18n.t('rules.bank.row', {
        amount: this.i18n.formatMoney(row.amount, row.currency),
        date: this.i18n.formatDate(row.date),
        account: row.accountName,
      }),
    })),
  );
  protected readonly bankRowsMore = computed(() => this.overview()?.bankRowsMore ?? 0);
  /** Nothing of any kind: one empty state says what rules are. */
  protected readonly nothing = computed(
    () => this.rules().length === 0 && this.billRows().length === 0 && this.bankRows().length === 0,
  );
  protected readonly categories = signal<readonly Category[]>([]);
  protected readonly accounts = signal<readonly Account[]>([]);

  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });
  protected readonly currency = computed(() => this.auth.membership()?.baseCurrency ?? 'USD');
  protected readonly kindKey = matchKindKey;

  protected readonly dialog = signal<DialogTarget | null>(null);
  protected readonly dialogBusy = signal(false);
  protected readonly dialogError = signal<ApiError | null>(null);

  protected readonly busy = signal(false);
  protected readonly actionError = signal<ApiError | null>(null);
  protected readonly notice = signal<Notice | null>(null);
  protected readonly removing = signal<Rule | null>(null);
  /** The statement name being changed, and one being removed. */
  protected readonly editingName = signal<BillRule | null>(null);
  protected readonly removingName = signal<BillRule | null>(null);
  /** The bank row whose answer is being taken back. */
  protected readonly askingAgain = signal<BankRowRule | null>(null);

  /** Apply to past rows: the rule, and what it would do. */
  protected readonly applying = signal<{ rule: Rule; preview: ApplyPreview } | null>(null);

  protected readonly removeText = computed(() => {
    const rule = this.removing();
    return rule
      ? {
          heading: this.i18n.t('rules.removeHeading'),
          message: this.i18n.t('rules.removeMessage'),
          action: this.i18n.t('rules.remove'),
        }
      : null;
  });

  protected readonly removeNameText = computed(() => {
    const name = this.removingName();
    return name
      ? {
          heading: this.i18n.t('rules.bill.removeHeading'),
          message: this.i18n.t('rules.bill.removeMessage', { bill: name.billName }),
          action: this.i18n.t('rules.remove'),
        }
      : null;
  });

  protected readonly askAgainText = computed(() =>
    this.askingAgain()
      ? {
          heading: this.i18n.t('rules.bank.askAgainHeading'),
          message: this.i18n.t('rules.bank.askAgainMessage'),
          action: this.i18n.t('rules.bank.askAgain'),
        }
      : null,
  );

  private readonly accountNames = computed(() => {
    const names = new Map<string, string>();
    for (const account of this.accounts()) {
      names.set(account.id, account.name);
    }
    return names;
  });

  constructor() {
    const state = (this.router.getCurrentNavigation()?.extras.state ?? history.state) as {
      ruleDraft?: RuleDraft;
    } | null;
    const draft = state?.ruleDraft ?? null;
    void this.load().then(() => {
      if (draft && this.canWrite()) {
        this.dialog.set({ rule: null, draft });
      }
    });
  }

  protected accountName(id: string): string {
    return this.accountNames().get(id) ?? '';
  }

  /** *"Matched 4 rows in 90 days. Latest: Kroger, $54.20, Dec 2"*, or that nothing did. */
  private recentLine(recent: RecentMatch, days: number): string {
    const latest = recent.latest;
    if (recent.count === 0 || latest === null) {
      return this.i18n.t('rules.recentNone', { days });
    }
    const params = {
      count: recent.count,
      days,
      payee: latest.payeeName ?? this.i18n.t('rules.bank.noPayee'),
      amount: this.i18n.formatMoney(latest.amount, latest.currency),
      date: this.i18n.formatDate(latest.date),
    };
    return this.i18n.t(recent.count === 1 ? 'rules.recentOne' : 'rules.recent', params);
  }

  protected async load(): Promise<void> {
    this.loading.set(true);
    this.loadError.set(null);
    await this.auth.ensureLoaded();
    if (!this.auth.membership()) {
      this.noHousehold.set(true);
      this.loading.set(false);
      return;
    }
    try {
      const [overview, categories, accounts] = await Promise.all([
        firstValueFrom(this.service.overview()),
        firstValueFrom(this.categoriesService.list()),
        firstValueFrom(this.accountsService.list()),
      ]);
      this.overview.set(overview);
      this.categories.set(categories.content);
      this.accounts.set(accounts.content);
      void this.loadInvestments();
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

  /** After any change: the order, and so what each rule matched, may have moved. */
  private async reloadRules(): Promise<void> {
    this.overview.set(await firstValueFrom(this.service.overview()));
  }

  protected openAdd(): void {
    this.dialogError.set(null);
    this.dialog.set({ rule: null, draft: null });
  }

  protected openEdit(rule: Rule): void {
    this.dialogError.set(null);
    this.dialog.set({ rule, draft: null });
  }

  protected closeDialog(): void {
    this.dialog.set(null);
    this.dialogError.set(null);
  }

  protected async submit(form: RuleFormValue): Promise<void> {
    const target = this.dialog();
    if (!target) {
      return;
    }
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      const request = buildRuleRequest(form);
      if (target.rule === null) {
        await firstValueFrom(this.service.create(request));
        this.notice.set({ text: this.i18n.t('rules.created') });
      } else {
        await firstValueFrom(
          this.service.replace(target.rule.id, { ...request, version: target.rule.version }),
        );
        this.notice.set({ text: this.i18n.t('rules.updated') });
      }
      this.dialog.set(null);
      await this.reloadRules();
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  protected async move(index: number, delta: -1 | 1): Promise<void> {
    await this.act(async () => {
      await firstValueFrom(this.service.reorder(moved(this.rules(), index, delta)));
      await this.reloadRules();
    });
  }

  protected askToRemove(rule: Rule): void {
    this.removing.set(rule);
  }

  protected cancelRemove(): void {
    this.removing.set(null);
  }

  protected async confirmRemove(): Promise<void> {
    const rule = this.removing();
    if (!rule) {
      return;
    }
    await this.act(async () => {
      await firstValueFrom(this.service.remove(rule.id));
      this.notice.set({ text: this.i18n.t('rules.removed') });
      await this.reloadRules();
    });
    this.removing.set(null);
  }

  protected async askToApply(rule: Rule): Promise<void> {
    await this.act(async () => {
      const preview = await firstValueFrom(this.service.previewApply(rule.id));
      if (preview.count === 0) {
        this.notice.set({ text: this.i18n.t('rules.applyNone') });
        return;
      }
      this.applying.set({ rule, preview });
    });
  }

  protected cancelApply(): void {
    this.applying.set(null);
  }

  protected async confirmApply(): Promise<void> {
    const target = this.applying();
    if (!target) {
      return;
    }
    await this.act(async () => {
      const run = await firstValueFrom(this.service.apply(target.rule.id));
      this.notice.set({
        text: this.i18n.t('rules.applied', { count: run.filed }),
        undoRunId: run.filed > 0 ? run.id : undefined,
      });
      await this.reloadRules();
    });
    this.applying.set(null);
  }

  protected async undo(runId: string): Promise<void> {
    await this.act(async () => {
      const result = await firstValueFrom(this.service.undo(runId));
      this.notice.set({
        text:
          result.leftAlone > 0
            ? this.i18n.t('rules.undoneSome', {
                restored: result.restored,
                left: result.leftAlone,
              })
            : this.i18n.t('rules.undone', { count: result.restored }),
      });
      await this.reloadRules();
    });
  }

  protected openNameEdit(name: BillRule): void {
    this.dialogError.set(null);
    this.editingName.set(name);
  }

  protected closeNameEdit(): void {
    this.editingName.set(null);
    this.dialogError.set(null);
  }

  /**
   * The bill form's own write: the bill's names as they stand now, this one changed, sent back
   * with `PUT` (rule 6). Read first, so a name added elsewhere since the page loaded is kept.
   */
  protected async submitName(draft: StatementNameDraft): Promise<void> {
    const name = this.editingName();
    if (!name || this.dialogBusy()) {
      return;
    }
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      const saved = await this.rewriteNames(name, draft);
      this.editingName.set(null);
      this.notice.set({ text: this.i18n.t(saved ? 'rules.bill.saved' : 'rules.bill.gone') });
      await this.reloadRules();
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  protected askToRemoveName(name: BillRule): void {
    this.removingName.set(name);
  }

  protected cancelRemoveName(): void {
    this.removingName.set(null);
  }

  protected async confirmRemoveName(): Promise<void> {
    const name = this.removingName();
    if (!name) {
      return;
    }
    await this.act(async () => {
      const removed = await this.rewriteNames(name, null);
      this.notice.set({ text: this.i18n.t(removed ? 'rules.bill.removed' : 'rules.bill.gone') });
      await this.reloadRules();
    });
    this.removingName.set(null);
  }

  /** Replaces [name] with [draft], or drops it for `null`. False when it is no longer there. */
  private async rewriteNames(name: BillRule, draft: StatementNameDraft | null): Promise<boolean> {
    const current = await firstValueFrom(this.statementNames.list(name.billId));
    if (!current.names.some((one) => one.id === name.id)) {
      return false;
    }
    const names: StatementNameDraft[] = [];
    for (const one of current.names) {
      if (one.id !== name.id) {
        names.push({
          matchKind: one.matchKind,
          matchText: one.matchText,
          accountId: one.accountId,
        });
      } else if (draft) {
        names.push(draft);
      }
    }
    await firstValueFrom(this.statementNames.replace(name.billId, names));
    return true;
  }

  protected askToAskAgain(row: BankRowRule): void {
    this.askingAgain.set(row);
  }

  protected cancelAskAgain(): void {
    this.askingAgain.set(null);
  }

  protected async confirmAskAgain(): Promise<void> {
    const row = this.askingAgain();
    if (!row) {
      return;
    }
    await this.act(async () => {
      await firstValueFrom(this.bankPairs.forget(row.transactionId));
      this.notice.set({ text: this.i18n.t('rules.bank.asked') });
      await this.reloadRules();
    });
    this.askingAgain.set(null);
  }

  /**
   * Shuts a row's *More actions*. From Escape it also gives focus back to its button, so a
   * keyboard user is left where they opened it.
   */
  protected closeMore(more: HTMLDetailsElement, event?: Event): void {
    if (!more.open) {
      return;
    }
    more.open = false;
    if (event) {
      event.stopPropagation();
      more.querySelector('summary')?.focus();
    }
  }

  /** One action at a time; a refusal is said above the list and changes nothing. */
  private async act(action: () => Promise<void>): Promise<void> {
    if (!this.canWrite() || this.busy()) {
      return;
    }
    this.busy.set(true);
    this.actionError.set(null);
    this.notice.set(null);
    try {
      await action();
    } catch (thrown) {
      this.actionError.set(asApiError(thrown));
      await this.reloadRules().catch(() => undefined);
    } finally {
      this.busy.set(false);
    }
  }
}
