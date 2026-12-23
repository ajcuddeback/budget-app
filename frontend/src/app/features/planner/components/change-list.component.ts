import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { DateOnlyPipe, MoneyPipe, PeriodPipe } from '../../../core/i18n/format.pipes';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { canApply, pausesGoal, payloadAmount } from '../data/planner-logic';
import { ChangeStatus, ScenarioChange } from '../data/planner.models';

export type ChangeAction = 'edit' | 'undo' | 'apply';

export interface ChangeEvent {
  action: ChangeAction;
  change: ScenarioChange;
}

/** A status that needs a look says why, in a few words. `APPLIES` says nothing. */
const STATUS_KEY: Readonly<Record<ChangeStatus, MessageKey | null>> = {
  APPLIES: null,
  TARGET_CHANGED: 'planner.status.TARGET_CHANGED',
  TARGET_GONE: 'planner.status.TARGET_GONE',
  UNREADABLE: 'planner.status.UNREADABLE',
};

/**
 * The scenario's changes, in the order made: what each does, to what, and whether it still
 * applies. Presentational. A viewer gets the list and no buttons.
 */
@Component({
  selector: 'app-change-list',
  imports: [TranslatePipe, MoneyPipe, PeriodPipe, DateOnlyPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './change-list.component.html',
})
export class ChangeListComponent {
  readonly changes = input.required<readonly ScenarioChange[]>();
  readonly currency = input.required<string>();
  readonly canWrite = input(false);

  readonly acted = output<ChangeEvent>();

  protected readonly rows = computed(() =>
    this.changes().map((change) => ({
      change,
      name:
        change.targetType === 'DEBT_PLAN' ? null : (change.targetName ?? change.payload.name ?? ''),
      kindKey: (pausesGoal(change)
        ? 'planner.kind.PAUSE.GOAL'
        : `planner.kind.${change.kind}.${change.targetType}`) as MessageKey,
      fromMonth: change.targetType === 'GOAL' ? (change.payload.fromPeriod ?? null) : null,
      // A bill's dated amount and its end (#85): when the change starts, so a month before it
      // that looks unchanged reads as it should.
      fromDate:
        change.targetType === 'BILL' && change.payload.expectedAmount !== undefined
          ? (change.payload.effectiveFrom ?? null)
          : null,
      endsOn: change.targetType === 'BILL' ? (change.payload.endDate ?? null) : null,
      amount: payloadAmount(change.payload),
      statusKey: STATUS_KEY[change.status],
      // Removing a bill or an envelope has nothing to edit; retiring income has a last pay date.
      canEdit:
        (change.status === 'APPLIES' || change.status === 'TARGET_CHANGED') &&
        (change.kind !== 'REMOVE' || change.targetType === 'INCOME'),
      canApply: canApply(change),
      undoKey: (change.status === 'TARGET_CHANGED'
        ? 'planner.change.useReal'
        : change.status === 'TARGET_GONE' || change.status === 'UNREADABLE'
          ? 'planner.change.remove'
          : 'planner.change.undo') as MessageKey,
    })),
  );
}
