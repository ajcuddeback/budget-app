import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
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
import { AssetsService } from '../../assets/data/assets.service';
import { AccountsService } from '../../accounts/data/accounts.service';
import { CategoriesService } from '../../categories/data/categories.service';
import { Category } from '../../categories/data/category.models';
import { RuleDialogComponent } from '../components/rule-dialog.component';
import {
  ApplyPreview,
  Rule,
  RuleDraft,
  RuleFormValue,
  buildRuleRequest,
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

/**
 * The household's rules (`docs/features/transaction-rules.md`): in the order they are tried, with
 * Edit, Delete, Move up and down, and *Apply to past rows*.
 *
 * Smart: it fetches and holds the state; the dialog takes inputs and emits outputs. A `VIEWER` sees
 * the list and no buttons; the server refuses their writes regardless.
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
    RouterLink,
    ErrorAlertComponent,
    NoHouseholdComponent,
    ConfirmDialogComponent,
    ModalDirective,
    RuleDialogComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './rules.page.html',
  styleUrl: './rules.page.css',
})
export class RulesPage {
  private readonly service = inject(RulesService);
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
  protected readonly rules = signal<readonly Rule[]>([]);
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
      const [rules, categories, accounts] = await Promise.all([
        firstValueFrom(this.service.list()),
        firstValueFrom(this.categoriesService.list()),
        firstValueFrom(this.accountsService.list()),
      ]);
      this.rules.set(rules.content);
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

  private async reloadRules(): Promise<void> {
    const rules = await firstValueFrom(this.service.list());
    this.rules.set(rules.content);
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
      const page = await firstValueFrom(this.service.reorder(moved(this.rules(), index, delta)));
      this.rules.set(page.content);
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
