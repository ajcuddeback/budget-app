import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  afterNextRender,
  computed,
  inject,
  Injector,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { firstValueFrom, map } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { currentDate, currentPeriod } from '../../../core/period';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { scheduleSaid } from '../../bills/data/schedule-text';
import { ApplyDialogComponent, ApplyRow } from '../components/apply-dialog.component';
import { ChangeDialogComponent } from '../components/change-dialog.component';
import { ChangeEvent, ChangeListComponent } from '../components/change-list.component';
import { ComparisonFiguresComponent } from '../components/comparison-figures.component';
import { ComparisonLinesComponent, LineEvent } from '../components/comparison-lines.component';
import { ComparisonRunComponent } from '../components/comparison-run.component';
import { ScenarioNameDialogComponent } from '../components/scenario-name-dialog.component';
import { SideBySideComponent } from '../components/side-by-side.component';
import { PlannerListStore } from '../data/planner-list.store';
import {
  ChangeFormValue,
  addBase,
  buildPayload,
  clearingDates,
  defaultMonth,
  editBase,
  monthOptions,
  needsVersion,
  goalChangesAfter,
  pausesGoal,
  previewRows,
  requestAsSchedule,
} from '../data/planner-logic';
import {
  ChangeKind,
  Comparison,
  ComparisonLine,
  ComparisonRun,
  MAX_CHANGES,
  MAX_SCENARIOS,
  RealItem,
  Scenario,
  ScenarioChange,
  TargetType,
} from '../data/planner.models';
import { PlannerService } from '../data/planner.service';
import { RealItemsService } from '../data/real-items.service';

/** What the change dialog is open on. */
interface ChangeTarget {
  targetType: TargetType;
  kind: ChangeKind;
  /** The line it was opened from, or null for an add. */
  targetId: string | null;
  /** A change that already exists for this item: saving replaces it. */
  existing: ScenarioChange | null;
  /** What the form starts from. */
  base: RealItem | null;
  /** The real item, to send only what differs. Null for an add. */
  real: RealItem | null;
  subject: string;
}

/** What the apply confirmation is open on. */
interface ApplyTarget {
  change: ScenarioChange;
  live: RealItem | null;
  /** A short reason to look again, once one is known. */
  notice: MessageKey | null;
  canConfirm: boolean;
}

/** The longest name a scenario keeps; a duplicate's suggested name is cut to it. */
const NAME_MAX_LENGTH = 80;

/** The debt plan's extra is one line with no id of its own. */
const DEBT_PLAN_LINE = 'debt-plan';

/**
 * One scenario: its changes, one month real beside scenario, and the next 12 months of What's left.
 *
 * Smart. Every figure is the server's; this page never adds or subtracts money. Nothing here
 * writes to the real budget except **apply**, which is one change at a time, confirmed, and
 * carries the real item's `version` so a view that has gone stale is refused (ADR-0061).
 *
 * The comparison is rate limited (30 reads a minute per person). A `429` keeps what is on screen
 * and says when to try again; it is never a blank page.
 */
@Component({
  selector: 'app-scenario-page',
  imports: [
    RouterLink,
    TranslatePipe,
    ErrorAlertComponent,
    NoHouseholdComponent,
    ComparisonFiguresComponent,
    ComparisonLinesComponent,
    ComparisonRunComponent,
    ChangeListComponent,
    ChangeDialogComponent,
    ApplyDialogComponent,
    ScenarioNameDialogComponent,
    ConfirmDialogComponent,
    SideBySideComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './scenario.page.html',
  styleUrl: './scenario.page.css',
})
export class ScenarioPage {
  private readonly service = inject(PlannerService);
  private readonly real = inject(RealItemsService);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);
  private readonly list = inject(PlannerListStore);
  private readonly router = inject(Router);
  private readonly host = inject(ElementRef<HTMLElement>);
  private readonly injector = inject(Injector);
  /** Set from the URL; the page is reused when another scenario opens beside the list. */
  private id = '';

  protected readonly loading = signal(true);
  protected readonly loadError = signal<ApiError | null>(null);
  protected readonly noHousehold = signal(false);
  protected readonly notFound = signal(false);
  protected readonly scenario = signal<Scenario | null>(null);
  protected readonly comparison = signal<Comparison | null>(null);
  /** A failed comparison read (a `429` among them) beside whatever is already shown. */
  protected readonly comparisonError = signal<ApiError | null>(null);
  protected readonly refreshing = signal(false);
  /** The next 12 months (#86), read beside the month and kept on screen when a re-read fails. */
  protected readonly run = signal<ComparisonRun | null>(null);
  protected readonly runError = signal<ApiError | null>(null);

  private readonly thisMonth = currentPeriod();
  protected readonly months = monthOptions(this.thisMonth);
  protected readonly month = signal(defaultMonth(this.thisMonth));
  protected readonly monthName = computed(() => this.i18n.formatMonth(this.month()));
  protected readonly monthChoices = computed(() =>
    this.months.map((value) => ({ value, name: this.i18n.formatMonth(value) })),
  );

  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });
  protected readonly currency = computed(
    () => this.comparison()?.currency ?? this.auth.membership()?.baseCurrency ?? '',
  );
  protected readonly changes = computed(() => this.comparison()?.changes ?? []);
  protected readonly goalLines = computed<ComparisonLine[]>(() => {
    const later = goalChangesAfter(this.changes(), this.month());
    return (this.comparison()?.goals ?? []).map((line) => ({
      ...line,
      startsLater: line.pausedFrom ? null : (later.get(line.id) ?? null),
    }));
  });

  /** The months a goal's plan can change from: the picker's, plus the one a change already has. */
  protected readonly goalMonths = computed(() => {
    const choices = this.monthChoices();
    const held = this.changeTarget()?.base?.period;
    return held && !choices.some((choice) => choice.value === held)
      ? [{ value: held, name: this.i18n.formatMonth(held) }, ...choices]
      : choices;
  });
  protected readonly full = computed(() => this.changes().length >= MAX_CHANGES);
  protected readonly maxChanges = MAX_CHANGES;

  protected readonly noteText = computed(() => {
    const code = this.comparison()?.note?.code;
    const key = `planner.note.${code}`;
    return code && this.i18n.has(key) ? this.i18n.t(key) : null;
  });

  /** The debt plan's extra, as a line the lines list can draw. */
  protected readonly debtLines = computed<ComparisonLine[]>(() => {
    const line = this.comparison()?.debtPlanExtra;
    return line
      ? [
          {
            id: DEBT_PLAN_LINE,
            name: this.i18n.t('planner.debtExtra'),
            real: line.real,
            scenario: line.scenario,
            mark: line.mark,
            needsLook: line.needsLook,
          },
        ]
      : [];
  });

  protected readonly changeTarget = signal<ChangeTarget | null>(null);
  protected readonly changeBusy = signal(false);
  protected readonly changeError = signal<ApiError | null>(null);
  protected readonly nothingChanged = signal(false);
  protected readonly actionError = signal<ApiError | null>(null);
  protected readonly notice = signal<string | null>(null);

  protected readonly applying = signal<ApplyTarget | null>(null);
  protected readonly applyBusy = signal(false);
  protected readonly applyError = signal<ApiError | null>(null);

  protected readonly today = currentDate();
  private latest = 0;
  private latestRun = 0;

  /** Whether *Every figure for {month}* is open: **Add a change** opens it. */
  protected readonly allOpen = signal(false);
  protected readonly naming = signal<'rename' | 'duplicate' | null>(null);
  protected readonly deleting = signal(false);
  protected readonly atLimit = computed(() => this.list.scenarios().length >= MAX_SCENARIOS);
  protected readonly namingStart = computed(() => {
    const name = this.scenario()?.name ?? '';
    return this.naming() === 'duplicate'
      ? this.i18n.t('planner.duplicate.name', { name }).slice(0, NAME_MAX_LENGTH)
      : name;
  });

  constructor() {
    inject(ActivatedRoute)
      .paramMap.pipe(
        map((params) => params.get('id') ?? ''),
        takeUntilDestroyed(inject(DestroyRef)),
      )
      .subscribe((id) => {
        if (id !== this.id) {
          this.id = id;
          this.reset();
          void this.load();
        }
      });
  }

  /** Forgets the scenario on screen before another one is read. */
  private reset(): void {
    this.loading.set(true);
    this.notFound.set(false);
    this.scenario.set(null);
    this.comparison.set(null);
    this.comparisonError.set(null);
    this.run.set(null);
    this.runError.set(null);
    this.notice.set(null);
    this.actionError.set(null);
    this.allOpen.set(false);
    this.deleting.set(false);
    this.naming.set(null);
    this.applying.set(null);
    this.changeTarget.set(null);
  }

  /** **Add a change**: every item of the month is where a change is made, so open them. */
  protected showAll(): void {
    this.allOpen.set(true);
    afterNextRender(
      () => {
        const summary = this.host.nativeElement.querySelector('#all-figures') as HTMLElement | null;
        summary?.scrollIntoView?.({ block: 'start' });
        summary?.focus();
      },
      { injector: this.injector },
    );
  }

  protected allToggled(event: Event): void {
    this.allOpen.set((event.target as HTMLDetailsElement).open);
  }

  protected async load(): Promise<void> {
    const id = this.id;
    this.loading.set(true);
    this.loadError.set(null);
    await this.auth.ensureLoaded();
    if (!this.auth.membership()) {
      this.noHousehold.set(true);
      this.loading.set(false);
      return;
    }
    try {
      const [scenario, comparison] = await Promise.all([
        firstValueFrom(this.service.get(id)),
        firstValueFrom(this.service.comparison(id, this.month())),
      ]);
      // Another scenario was picked while this one was read: its own load() fills the page.
      if (id !== this.id) {
        return;
      }
      this.scenario.set(scenario);
      this.comparison.set(comparison);
      this.comparisonError.set(null);
      void this.refreshRun();
    } catch (thrown) {
      if (id !== this.id) {
        return;
      }
      const error = asApiError(thrown);
      if (error.status === 403) {
        this.noHousehold.set(true);
      } else if (error.status === 404) {
        this.notFound.set(true);
      } else {
        this.loadError.set(error);
      }
    } finally {
      if (id === this.id) {
        this.loading.set(false);
      }
    }
  }

  /** Re-reads the month, the 12 months and the list's counts after a change. */
  protected async refresh(): Promise<void> {
    await Promise.all([this.refreshMonth(), this.refreshRun(), this.list.load()]);
  }

  /** A failure leaves the last good run on screen. */
  protected async refreshRun(): Promise<void> {
    const ticket = ++this.latestRun;
    try {
      const run = await firstValueFrom(this.service.run(this.id));
      if (ticket === this.latestRun) {
        this.run.set(run);
        this.runError.set(null);
      }
    } catch (thrown) {
      if (ticket === this.latestRun) {
        this.runError.set(asApiError(thrown));
      }
    }
  }

  /** Re-reads the month. A failure leaves the last good comparison on screen. */
  private async refreshMonth(): Promise<void> {
    const ticket = ++this.latest;
    this.refreshing.set(true);
    try {
      const comparison = await firstValueFrom(this.service.comparison(this.id, this.month()));
      if (ticket === this.latest) {
        this.comparison.set(comparison);
        this.comparisonError.set(null);
      }
    } catch (thrown) {
      if (ticket === this.latest) {
        this.comparisonError.set(asApiError(thrown));
      }
    } finally {
      if (ticket === this.latest) {
        this.refreshing.set(false);
      }
    }
  }

  protected async pickMonth(event: Event): Promise<void> {
    const value = (event.target as HTMLSelectElement).value;
    if (!this.months.includes(value)) {
      return;
    }
    this.month.set(value);
    await this.refreshMonth();
  }

  // ------------------------------------------------------------------------------ rename

  protected openRename(): void {
    this.openNaming('rename');
  }

  protected openDuplicate(): void {
    this.openNaming('duplicate');
  }

  private openNaming(mode: 'rename' | 'duplicate'): void {
    this.actionError.set(null);
    this.changeError.set(null);
    this.naming.set(mode);
  }

  protected async submitName(name: string): Promise<void> {
    const scenario = this.scenario();
    const mode = this.naming();
    if (!scenario || !mode) {
      return;
    }
    this.changeBusy.set(true);
    this.changeError.set(null);
    try {
      if (mode === 'rename') {
        this.scenario.set(
          await firstValueFrom(
            this.service.rename(scenario.id, { name, version: scenario.version }),
          ),
        );
        this.list.notice.set('planner.rename.done');
      } else {
        const made = await firstValueFrom(this.service.create({ name, copyOf: scenario.id }));
        this.list.notice.set('planner.duplicate.done');
        await this.router.navigate(['/planner', made.id]);
      }
      this.naming.set(null);
      await this.list.load();
    } catch (thrown) {
      this.changeError.set(asApiError(thrown));
    } finally {
      this.changeBusy.set(false);
    }
  }

  protected async confirmDelete(): Promise<void> {
    const scenario = this.scenario();
    if (!scenario) {
      return;
    }
    this.changeBusy.set(true);
    try {
      await firstValueFrom(this.service.remove(scenario.id));
      this.deleting.set(false);
      this.list.notice.set('planner.delete.done');
      await this.list.load();
      await this.router.navigate(['/planner']);
    } catch (thrown) {
      this.deleting.set(false);
      this.actionError.set(asApiError(thrown));
    } finally {
      this.changeBusy.set(false);
    }
  }

  // ----------------------------------------------------------------------- change dialogs

  protected openAdd(targetType: TargetType): void {
    this.open({
      targetType,
      kind: 'ADD',
      targetId: null,
      existing: null,
      base: null,
      real: null,
      subject: '',
    });
  }

  protected async onLine(type: TargetType, event: LineEvent): Promise<void> {
    const id = event.line.id === DEBT_PLAN_LINE ? null : event.line.id;
    const existing = this.findChange(type, id);
    if (event.action === 'undo') {
      if (existing) {
        await this.undo(existing);
      }
    } else if (event.action === 'remove') {
      await this.remove(type, event.line, existing);
    } else {
      await this.edit(type, id, event.line.name, existing);
    }
  }

  protected async onChange(event: ChangeEvent): Promise<void> {
    const { change } = event;
    if (event.action === 'undo') {
      await this.undo(change);
    } else if (event.action === 'apply') {
      await this.openApply(change);
    } else {
      await this.edit(change.targetType, change.targetId, change.targetName ?? '', change);
    }
  }

  private findChange(type: TargetType, id: string | null): ScenarioChange | null {
    return (
      this.changes().find(
        (change) => change.targetType === type && (type === 'DEBT_PLAN' || change.targetId === id),
      ) ?? null
    );
  }

  private open(target: ChangeTarget): void {
    this.changeError.set(null);
    this.nothingChanged.set(false);
    this.actionError.set(null);
    this.notice.set(null);
    this.changeTarget.set(target);
  }

  private async edit(
    type: TargetType,
    id: string | null,
    name: string,
    existing: ScenarioChange | null,
  ): Promise<void> {
    if (existing?.kind === 'ADD') {
      // An item the scenario added has no real twin: its form starts from what the change sets.
      this.open({
        targetType: type,
        kind: 'ADD',
        targetId: id,
        existing,
        base: addBase(existing.payload),
        real: null,
        subject: '',
      });
      return;
    }
    // A goal's plan is read for the month its change starts from, so "real" is what is in force then.
    const real = await this.readReal(
      type,
      id,
      type === 'GOAL' ? (existing?.payload.fromPeriod ?? this.month()) : undefined,
    );
    if (!real) {
      return;
    }
    const retiring = existing?.kind === 'REMOVE';
    this.open({
      targetType: type,
      kind: retiring ? 'REMOVE' : 'EDIT',
      targetId: id,
      existing,
      base: retiring ? real : editBase(real, existing?.payload ?? null),
      real,
      subject: name,
    });
  }

  private async remove(
    type: TargetType,
    line: ComparisonLine,
    existing: ScenarioChange | null,
  ): Promise<void> {
    if (type === 'INCOME') {
      const real = await this.readReal(type, line.id);
      if (real) {
        this.open({
          targetType: type,
          kind: 'REMOVE',
          targetId: line.id,
          existing,
          base: real,
          real,
          subject: line.name,
        });
      }
      return;
    }
    // Read once: a route switch between the two writes must not land the second elsewhere (#186).
    const scenarioId = this.id;
    await this.write(async () => {
      if (existing) {
        // One change per item: taking the earlier one out first lets the removal stand alone.
        await firstValueFrom(this.service.removeChange(scenarioId, existing.id));
      }
      await firstValueFrom(
        this.service.addChange(scenarioId, {
          kind: 'REMOVE',
          targetType: type,
          targetId: line.id,
          payload: {},
        }),
      );
    });
  }

  private async undo(change: ScenarioChange): Promise<void> {
    await this.write(() => firstValueFrom(this.service.removeChange(this.id, change.id)));
  }

  protected closeChange(): void {
    this.changeTarget.set(null);
  }

  protected async submitChange(form: ChangeFormValue): Promise<void> {
    const target = this.changeTarget();
    if (!target) {
      return;
    }
    const payload = buildPayload(target.targetType, target.kind, form, target.real, this.month());
    if (payload === null) {
      this.nothingChanged.set(true);
      return;
    }
    this.nothingChanged.set(false);
    this.changeBusy.set(true);
    this.changeError.set(null);
    // Read once: a route switch between the two writes must not land the second elsewhere (#186).
    const scenarioId = this.id;
    try {
      const { existing } = target;
      if (existing && target.kind !== 'REMOVE') {
        // A date the change had and the form now leaves empty is cleared out loud (#85).
        await firstValueFrom(
          this.service.replaceChange(
            scenarioId,
            existing.id,
            clearingDates(payload, existing, form),
          ),
        );
      } else {
        if (existing) {
          await firstValueFrom(this.service.removeChange(scenarioId, existing.id));
        }
        await firstValueFrom(
          this.service.addChange(scenarioId, {
            kind: target.kind,
            targetType: target.targetType,
            ...(target.targetType !== 'DEBT_PLAN' && target.targetId !== null
              ? { targetId: target.targetId }
              : {}),
            payload,
          }),
        );
      }
      this.changeTarget.set(null);
      await this.refresh();
    } catch (thrown) {
      this.changeError.set(asApiError(thrown));
    } finally {
      this.changeBusy.set(false);
    }
  }

  /** A change with no dialog: runs it, then re-reads the month. */
  private async write(run: () => Promise<unknown>): Promise<void> {
    this.actionError.set(null);
    this.notice.set(null);
    try {
      await run();
    } catch (thrown) {
      this.actionError.set(asApiError(thrown));
    }
    await this.refresh();
  }

  private async readReal(
    type: TargetType,
    id: string | null,
    month: string = this.month(),
  ): Promise<RealItem | null> {
    this.actionError.set(null);
    this.notice.set(null);
    try {
      return await firstValueFrom(this.real.read(type, id, month));
    } catch (thrown) {
      this.actionError.set(asApiError(thrown));
      return null;
    }
  }

  // --------------------------------------------------------------------------------- apply

  protected async openApply(change: ScenarioChange): Promise<void> {
    this.applyError.set(null);
    this.actionError.set(null);
    this.notice.set(null);
    if (!needsVersion(change)) {
      this.applying.set({ change, live: null, notice: null, canConfirm: true });
      return;
    }
    try {
      const live = await firstValueFrom(
        this.real.read(change.targetType, change.targetId, this.readMonth(change)),
      );
      this.applying.set({ change, live, notice: null, canConfirm: true });
    } catch (thrown) {
      const error = asApiError(thrown);
      if (error.status === 404) {
        this.applying.set({ change, live: null, notice: 'planner.apply.gone', canConfirm: false });
      } else {
        this.actionError.set(error);
      }
    }
  }

  /** The month a real item is read for: the chosen one, or for a goal the one its change starts. */
  private readMonth(change: ScenarioChange): string {
    return change.targetType === 'GOAL'
      ? (change.payload.fromPeriod ?? this.month())
      : this.month();
  }

  protected closeApply(): void {
    this.applying.set(null);
  }

  protected async confirmApply(): Promise<void> {
    const target = this.applying();
    if (!target) {
      return;
    }
    const { change, live } = target;
    this.applyBusy.set(true);
    this.applyError.set(null);
    try {
      await firstValueFrom(
        this.service.apply(this.id, change.id, {
          ...(needsVersion(change) && live ? { targetVersion: live.version } : {}),
          today: this.today,
        }),
      );
      this.applying.set(null);
      this.notice.set(this.appliedText(change));
      await this.refresh();
    } catch (thrown) {
      await this.refuseApply(change, asApiError(thrown));
    } finally {
      this.applyBusy.set(false);
    }
  }

  /**
   * Says why the apply did not happen, in a few words, and keeps the confirmation honest: a stale
   * version re-reads the real item so the person confirms what is there now.
   */
  private async refuseApply(change: ScenarioChange, error: ApiError): Promise<void> {
    if (error.status === 409 && error.code === 'stale-version') {
      try {
        const live = await firstValueFrom(
          this.real.read(change.targetType, change.targetId, this.readMonth(change)),
        );
        this.applying.set({ change, live, notice: 'planner.apply.stale', canConfirm: true });
      } catch {
        this.applying.set({ change, live: null, notice: 'planner.apply.gone', canConfirm: false });
      }
    } else if (error.status === 422 && error.code === 'scenario-change-not-applicable') {
      this.applying.set({ change, live: null, notice: 'planner.apply.gone', canConfirm: false });
      await this.refresh();
    } else if (error.status === 404) {
      // Already applied or removed: a retry must not write twice.
      this.applying.set(null);
      this.notice.set(this.i18n.t('planner.apply.already'));
      await this.refresh();
    } else {
      this.applyError.set(error);
    }
  }

  private appliedText(change: ScenarioChange): string {
    const name = this.subjectOf(change);
    if (change.targetType === 'GOAL') {
      return this.i18n.t(
        pausesGoal(change) ? 'planner.apply.donePause' : 'planner.apply.doneGoal',
        {
          name,
          amount: this.i18n.formatMoney(change.payload.monthlyAmount ?? '0', this.currency()),
          month: this.i18n.formatMonth(change.payload.fromPeriod ?? this.month()),
        },
      );
    }
    const amount =
      change.payload.expectedAmount ?? change.payload.amount ?? change.payload.extraAmount;
    return amount
      ? this.i18n.t('planner.apply.doneAmount', {
          name,
          amount: this.i18n.formatMoney(amount, this.currency()),
        })
      : this.i18n.t('planner.apply.done', { name });
  }

  private subjectOf(change: ScenarioChange): string {
    return change.targetType === 'DEBT_PLAN'
      ? this.i18n.t('planner.debtExtra')
      : (change.targetName ?? change.payload.name ?? '');
  }

  protected readonly applyHeading = computed(() => {
    const target = this.applying();
    return target ? this.i18n.t('planner.apply.heading') : '';
  });

  protected readonly applySummary = computed(() => {
    const target = this.applying();
    if (!target) {
      return '';
    }
    const { change } = target;
    const key = (
      pausesGoal(change)
        ? 'planner.apply.sum.PAUSE.GOAL'
        : `planner.apply.sum.${change.kind}.${change.targetType}`
    ) as MessageKey;
    return this.i18n.t(key, {
      name: this.subjectOf(change),
      month: this.i18n.formatMonth(
        change.payload.month ?? change.payload.fromPeriod ?? this.month(),
      ),
    });
  });

  /** Removing a bill that pays a debt only retires the bill: the real budget keeps the minimum. */
  protected readonly applyWarning = computed<string | null>(() => {
    const debt = this.applying()?.change.debtRemoved;
    return debt ? this.i18n.t('planner.apply.debtStays', { debt: debt.debtName }) : null;
  });

  /** Each field the apply writes, the real value now beside the new one, in words. */
  protected readonly applyRows = computed<ApplyRow[]>(() => {
    const target = this.applying();
    if (!target) {
      return [];
    }
    const { change, live } = target;
    const currency = this.currency();
    return previewRows(change, live).map((row): ApplyRow => {
      const label = this.i18n.t(`planner.apply.field.${row.field}` as MessageKey);
      switch (row.field) {
        case 'amount':
          return {
            label,
            from: row.from === null ? null : this.i18n.formatMoney(row.from, currency),
            to: this.i18n.formatMoney(row.to, currency),
          };
        case 'schedule': {
          const next = change.payload.schedule;
          return {
            label,
            from: live?.schedule ? scheduleSaid(live.schedule, this.i18n, this.today) : null,
            to: next ? scheduleSaid(requestAsSchedule(next), this.i18n, this.today) : '',
          };
        }
        case 'month':
        case 'fromPeriod':
          return { label, from: null, to: this.i18n.formatMonth(row.to) };
        case 'startDate':
        case 'effectiveFrom':
        case 'endDate':
        case 'endsOn':
          return {
            label,
            from: row.from === null ? null : this.i18n.formatDate(row.from),
            to: this.i18n.formatDate(row.to),
          };
        default:
          return { label, from: row.from, to: row.to };
      }
    });
  });
}
