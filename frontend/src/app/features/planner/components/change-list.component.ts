import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { I18nService } from '../../../core/i18n/i18n.service';
import { AvatarComponent } from '../../../shared/components/avatar.component';
import { ChipComponent } from '../../../shared/components/chip.component';
import { IconName } from '../../../shared/components/icons.generated';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { LineValue, canApply, changeLine } from '../data/planner-logic';
import { ChangeKind, ChangeStatus, Comparison, ScenarioChange } from '../data/planner.models';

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

const KIND_CHIP: Readonly<Record<ChangeKind, MessageKey>> = {
  ADD: 'planner.mark.ADDED',
  EDIT: 'planner.mark.EDITED',
  REMOVE: 'planner.mark.REMOVED',
};

/**
 * The scenario's changes, in the order made: what each does, to what, and whether it still
 * applies. Presentational. A viewer gets the list and no buttons.
 */
@Component({
  selector: 'app-change-list',
  imports: [TranslatePipe, ChipComponent, AvatarComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './change-list.component.html',
  styleUrl: './change-list.component.css',
})
export class ChangeListComponent {
  private readonly i18n = inject(I18nService);

  readonly changes = input.required<readonly ScenarioChange[]>();
  readonly currency = input.required<string>();
  /** The month shown, for each edit's real figure. */
  readonly comparison = input<Comparison | null>(null);
  readonly canWrite = input(false);

  readonly acted = output<ChangeEvent>();

  protected readonly rows = computed(() =>
    this.changes().map((change) => ({
      change,
      name:
        change.targetType === 'DEBT_PLAN'
          ? this.i18n.t('planner.debtExtra')
          : (change.targetName ?? change.payload.name ?? ''),
      // An item's own name picks its icon from the keyword table (Rent → house), else initials.
      category:
        change.targetType === 'DEBT_PLAN'
          ? null
          : (change.targetName ?? change.payload.name ?? null),
      icon: (change.targetType === 'DEBT_PLAN' ? 'card' : null) as IconName | null,
      chipKey: KIND_CHIP[change.kind],
      line: this.lineText(change),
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

  private lineText(change: ScenarioChange): string | null {
    const line = changeLine(change, this.comparison());
    if (!line) {
      return null;
    }
    const params = Object.fromEntries(
      Object.entries(line.params).map(([name, value]) => [name, this.format(value)]),
    );
    return this.i18n.t(line.key, params);
  }

  private format(value: LineValue): string {
    return 'money' in value
      ? this.i18n.formatMoney(value.money, this.currency())
      : 'month' in value
        ? this.i18n.formatMonth(value.month)
        : this.i18n.formatDate(value.date);
  }
}
