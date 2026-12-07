import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { Direction, directionOf, magnitude } from '../data/planner-logic';
import { Comparison, Figures } from '../data/planner.models';

type FigureName = keyof Figures;

interface FigureRow {
  name: FigureName;
  labelKey: MessageKey;
  /** A part of Committed, drawn smaller and indented. */
  part: boolean;
  headline: boolean;
}

const ROWS: readonly FigureRow[] = [
  { name: 'income', labelKey: 'planner.figures.income', part: false, headline: false },
  { name: 'committed', labelKey: 'planner.figures.committed', part: false, headline: false },
  { name: 'billsExcludingDebts', labelKey: 'planner.figures.bills', part: true, headline: false },
  {
    name: 'envelopesAllocated',
    labelKey: 'planner.figures.envelopes',
    part: true,
    headline: false,
  },
  { name: 'debtPayments', labelKey: 'planner.figures.debt', part: true, headline: false },
  { name: 'goalsSetAside', labelKey: 'planner.figures.goals', part: true, headline: false },
  { name: 'overPlan', labelKey: 'planner.figures.overPlan', part: true, headline: false },
  { name: 'notInPlan', labelKey: 'planner.figures.notInPlan', part: true, headline: false },
  { name: 'left', labelKey: 'planner.figures.left', part: false, headline: true },
];

/** How a difference reads on What's left: more money in, less committed and more left are good. */
type Tone = 'good' | 'worse' | 'none';

function toneOf(name: FigureName, direction: Direction): Tone {
  if (direction === 'same') {
    return 'none';
  }
  const raisesLeft = name === 'income' || name === 'left';
  return raisesLeft === (direction === 'more') ? 'good' : 'worse';
}

/**
 * One month, real beside scenario, with the server's difference. Presentational.
 *
 * A difference is said in words and with a sign ("+$120.00 more left"), so it never rests on
 * colour alone (planner.md, UI). Nothing here adds or subtracts money: every cell is a figure
 * the server worked out.
 */
@Component({
  selector: 'app-comparison-figures',
  imports: [TranslatePipe, MoneyPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './comparison-figures.component.html',
  styleUrl: './comparison-figures.component.css',
})
export class ComparisonFiguresComponent {
  readonly comparison = input.required<Comparison>();
  /** The month, named, for the table's caption. */
  readonly monthName = input('');

  protected readonly rows = computed(() => {
    const comparison = this.comparison();
    return ROWS.filter((row) => shown(comparison, row.name)).map((row) => {
      const difference = comparison.difference[row.name] ?? '0';
      const direction = directionOf(difference);
      return {
        ...row,
        real: comparison.real[row.name] ?? '0',
        scenario: comparison.scenario[row.name] ?? '0',
        amount: magnitude(difference),
        direction,
        tone: toneOf(row.name, direction),
        diffKey: diffKey(row.name, direction),
        negative: row.headline && directionOf(comparison.scenario[row.name] ?? '0') === 'less',
        realNegative: row.headline && directionOf(comparison.real[row.name] ?? '0') === 'less',
      };
    });
  });
}

/**
 * The two ADR-0064 terms show only when the server sent them and one side is not zero, so an old
 * server, or a month that spent within its plan, renders exactly as before.
 */
function shown(comparison: Comparison, name: FigureName): boolean {
  if (name !== 'overPlan' && name !== 'notInPlan') {
    return true;
  }
  const sides = [comparison.real[name], comparison.scenario[name]];
  return sides.some((side) => side !== undefined && directionOf(side) !== 'same');
}

function diffKey(name: FigureName, direction: Direction): MessageKey {
  if (direction === 'same') {
    return 'planner.diff.same';
  }
  if (name === 'left') {
    return direction === 'more' ? 'planner.diff.moreLeft' : 'planner.diff.lessLeft';
  }
  return direction === 'more' ? 'planner.diff.more' : 'planner.diff.less';
}
