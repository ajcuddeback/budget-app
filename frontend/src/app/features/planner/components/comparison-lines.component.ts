import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { MoneyPipe, PeriodPipe } from '../../../core/i18n/format.pipes';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ChipComponent } from '../../../shared/components/chip.component';
import { ComparisonLine, LineMark } from '../data/planner.models';

export type LineAction = 'edit' | 'remove' | 'undo';

export interface LineEvent {
  action: LineAction;
  line: ComparisonLine;
}

const MARK_KEY: Readonly<Record<LineMark, MessageKey>> = {
  ADDED: 'planner.mark.ADDED',
  EDITED: 'planner.mark.EDITED',
  REMOVED: 'planner.mark.REMOVED',
  STALE: 'planner.mark.STALE',
};

/**
 * The month's bills, income sources or envelopes, one row each: the real amount, the scenario's,
 * and a word for what changed. Presentational; a row's buttons say what they act on.
 *
 * A removed line offers only to put it back, and an added one can be changed or taken out again.
 */
@Component({
  selector: 'app-comparison-lines',
  imports: [TranslatePipe, MoneyPipe, PeriodPipe, ChipComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './comparison-lines.component.html',
  styleUrl: './comparison-lines.component.css',
})
export class ComparisonLinesComponent {
  readonly heading = input.required<string>();
  readonly lines = input.required<readonly ComparisonLine[]>();
  readonly currency = input.required<string>();
  readonly canWrite = input(false);
  /** A line under the heading, e.g. that a goal's plan moves no money; none when empty. */
  readonly hint = input('');
  /** The "Add ..." button's label; no button when empty. */
  readonly addLabel = input('');
  /** Whether the scenario is at its 100 changes. */
  readonly full = input(false);
  /** The debt plan's extra can be changed and undone, never removed. */
  readonly removable = input(true);

  readonly added = output<void>();
  readonly acted = output<LineEvent>();

  protected readonly rows = computed(() =>
    this.lines().map((line) => ({
      line,
      // The Changes list's word for a change that no longer applies as written (#91).
      markKey: line.needsLook ? MARK_KEY.STALE : line.mark && MARK_KEY[line.mark],
      canEdit: line.mark !== 'REMOVED' && line.mark !== 'STALE',
      canRemove: this.removable() && (line.mark === null || line.mark === 'EDITED'),
      canUndo: line.mark !== null,
      undoKey: (line.mark === 'REMOVED'
        ? 'planner.line.putBack'
        : 'planner.line.undo') as MessageKey,
      undoNamedKey: (line.mark === 'REMOVED'
        ? 'planner.line.putBackNamed'
        : 'planner.line.undoNamed') as MessageKey,
    })),
  );
}
