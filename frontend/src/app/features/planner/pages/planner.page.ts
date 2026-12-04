import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { ScenarioNameDialogComponent } from '../components/scenario-name-dialog.component';
import { MAX_SCENARIOS, Scenario } from '../data/planner.models';
import { PlannerService } from '../data/planner.service';

type NameDialog =
  | { mode: 'create' }
  | { mode: 'rename'; scenario: Scenario }
  | { mode: 'duplicate'; scenario: Scenario };

const NAME_MAX_LENGTH = 80;

/**
 * The household's scenarios: open, make, rename, duplicate and delete.
 *
 * Smart. A scenario is shared with the household: every member reads every one, and a `VIEWER`
 * gets the list with no control that writes (ADR-0061). The limit of ten is the server's; the page
 * only says so before it refuses.
 */
@Component({
  selector: 'app-planner-page',
  imports: [
    RouterLink,
    TranslatePipe,
    ErrorAlertComponent,
    NoHouseholdComponent,
    ScenarioNameDialogComponent,
    ConfirmDialogComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './planner.page.html',
})
export class PlannerPage {
  private readonly service = inject(PlannerService);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);
  private readonly router = inject(Router);

  protected readonly loading = signal(true);
  protected readonly loadError = signal<ApiError | null>(null);
  protected readonly noHousehold = signal(false);
  protected readonly scenarios = signal<readonly Scenario[]>([]);

  protected readonly dialog = signal<NameDialog | null>(null);
  protected readonly deleting = signal<Scenario | null>(null);
  protected readonly busy = signal(false);
  protected readonly dialogError = signal<ApiError | null>(null);
  protected readonly actionError = signal<ApiError | null>(null);
  protected readonly notice = signal<MessageKey | null>(null);

  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });
  protected readonly atLimit = computed(() => this.scenarios().length >= MAX_SCENARIOS);
  protected readonly limit = MAX_SCENARIOS;

  protected readonly dialogTitle = computed<MessageKey>(() => {
    const open = this.dialog();
    return open?.mode === 'rename'
      ? 'planner.rename.title'
      : open?.mode === 'duplicate'
        ? 'planner.duplicate.title'
        : 'planner.new.title';
  });

  protected readonly dialogName = computed(() => {
    const open = this.dialog();
    if (open?.mode === 'rename') {
      return open.scenario.name;
    }
    return open?.mode === 'duplicate'
      ? this.i18n
          .t('planner.duplicate.name', { name: open.scenario.name })
          .slice(0, NAME_MAX_LENGTH)
      : '';
  });

  constructor() {
    void this.load();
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
      this.scenarios.set((await firstValueFrom(this.service.list())).content);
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

  protected openNew(): void {
    this.open({ mode: 'create' });
  }

  protected openRename(scenario: Scenario): void {
    this.open({ mode: 'rename', scenario });
  }

  protected openDuplicate(scenario: Scenario): void {
    this.open({ mode: 'duplicate', scenario });
  }

  private open(dialog: NameDialog): void {
    this.dialogError.set(null);
    this.actionError.set(null);
    this.notice.set(null);
    this.dialog.set(dialog);
  }

  protected closeDialog(): void {
    this.dialog.set(null);
  }

  protected async submitName(name: string): Promise<void> {
    const open = this.dialog();
    if (!open) {
      return;
    }
    this.busy.set(true);
    this.dialogError.set(null);
    try {
      if (open.mode === 'rename') {
        await firstValueFrom(
          this.service.rename(open.scenario.id, { name, version: open.scenario.version }),
        );
        this.notice.set('planner.rename.done');
      } else if (open.mode === 'duplicate') {
        await firstValueFrom(this.service.create({ name, copyOf: open.scenario.id }));
        this.notice.set('planner.duplicate.done');
      } else {
        // A new scenario is the real plan until something changes: open it to change it.
        const made = await firstValueFrom(this.service.create({ name }));
        this.dialog.set(null);
        await this.router.navigate(['/planner', made.id]);
        return;
      }
      this.dialog.set(null);
      await this.load();
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.busy.set(false);
    }
  }

  protected askDelete(scenario: Scenario): void {
    this.actionError.set(null);
    this.notice.set(null);
    this.deleting.set(scenario);
  }

  protected cancelDelete(): void {
    this.deleting.set(null);
  }

  protected async confirmDelete(): Promise<void> {
    const scenario = this.deleting();
    if (!scenario) {
      return;
    }
    this.busy.set(true);
    try {
      await firstValueFrom(this.service.remove(scenario.id));
      this.deleting.set(null);
      this.notice.set('planner.delete.done');
      await this.load();
    } catch (thrown) {
      this.deleting.set(null);
      this.actionError.set(asApiError(thrown));
    } finally {
      this.busy.set(false);
    }
  }

  protected deleteHeading(scenario: Scenario): string {
    return this.i18n.t('planner.delete.heading', { name: scenario.name });
  }
}
