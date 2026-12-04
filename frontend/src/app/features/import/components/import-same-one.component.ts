import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ImportAttention, LikelyMatch, SameOne } from '../data/import.models';

/**
 * One likely match (#57): the statement's line, the recorded row it resembles, and three answers.
 *
 * Presentational. Skip is the default and is chosen by the host, so an unanswered question is the
 * same as today's left-out row. **Same one is offered only when the server says it may be**
 * (`sameOffered`): a row that is itself a statement line never takes another over.
 */
@Component({
  selector: 'app-import-same-one',
  imports: [TranslatePipe, MoneyPipe, DateOnlyPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './import-same-one.component.html',
  styleUrl: './import-choice.css',
})
export class ImportSameOneComponent {
  readonly item = input.required<ImportAttention>();
  readonly answer = input.required<SameOne>();
  readonly currency = input.required<string>();

  readonly answered = output<SameOne>();

  protected readonly match = computed<LikelyMatch | null>(() => this.item().likelyMatch ?? null);

  protected readonly choices = computed<readonly { value: SameOne; label: MessageKey }[]>(() => {
    const all: { value: SameOne; label: MessageKey }[] = [
      { value: 'SAME', label: 'import.same.SAME' },
      { value: 'NEW', label: 'import.same.NEW' },
      { value: 'SKIP', label: 'import.same.SKIP' },
    ];
    return this.match()?.sameOffered === false ? all.filter((c) => c.value !== 'SAME') : all;
  });

  protected pick(choice: SameOne): void {
    this.answered.emit(choice);
  }
}
