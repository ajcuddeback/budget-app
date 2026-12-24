import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { MoneyPipe, PeriodPipe } from '../../../core/i18n/format.pipes';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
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
  imports: [TranslatePipe, MoneyPipe, PeriodPipe],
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
  /**
   * Ids of the lines whose change needs a look (its status is not `APPLIES`). Such a line says
   * *Needs a look*, the word the Changes list uses, rather than *Changed* (#91).
   */
  readonly needsLook = input<ReadonlySet<string>>(new Set());

  readonly added = output<void>();
  readonly acted = output<LineEvent>();

  protected readonly rows = computed(() =>
    this.lines().map((line) => ({
      line,
      markKey: this.needsLook().has(line.id)
        ? MARK_KEY.STALE
        : line.mark === null
          ? null
          : MARK_KEY[line.mark],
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
