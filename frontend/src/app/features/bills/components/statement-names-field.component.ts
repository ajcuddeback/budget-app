import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  model,
  signal,
} from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { Account } from '../../accounts/data/account.models';
import {
  MatchKind,
  StatementNameDraft,
  StatementNamesService,
  StatementPreview,
} from '../data/statement-names';

const KINDS: readonly MatchKind[] = ['CONTAINS', 'STARTS_WITH', 'EXACT'];

/** The most a bill carries, as the server holds it. */
const MAXIMUM = 10;

let nextId = 0;

/**
 * "How it shows on your statement" on the bill form (#163, ADR-0083): one text box most people
 * need, a live preview of the recent rows it matches, and the match kind, an account and more names
 * behind **More options**. It edits a list; the dialog sends it after the bill is saved.
 */
@Component({
  selector: 'app-statement-names-field',
  imports: [TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="field">
      <label [for]="id + '-0'">{{ 'billMatch.field.label' | t }}</label>
      <input
        [id]="id + '-0'"
        class="input"
        type="text"
        autocomplete="off"
        maxlength="80"
        [placeholder]="'billMatch.field.placeholder' | t: { name: billName() || 'TECO' }"
        [value]="first().matchText"
        [disabled]="disabled()"
        [attr.aria-describedby]="id + '-hint ' + id + '-preview'"
        (input)="setText(0, $any($event.target).value)"
      />
      <p class="field-hint" [id]="id + '-hint'">{{ 'billMatch.field.hint' | t }}</p>
      <p class="field-hint" [id]="id + '-preview'" aria-live="polite">{{ previewText() }}</p>

      <details class="more">
        <summary>{{ 'billMatch.more' | t }}</summary>
        <div class="stack-tight">
          @for (name of names(); track $index; let i = $index) {
            <fieldset class="stack-tight name">
              <legend class="small muted">
                {{ i === 0 ? ('billMatch.field.label' | t) : ('billMatch.others' | t) }}
              </legend>
              @if (i > 0) {
                <label class="small" [for]="id + '-' + i">{{ 'billMatch.field.text' | t }}</label>
                <input
                  [id]="id + '-' + i"
                  class="input"
                  type="text"
                  autocomplete="off"
                  maxlength="80"
                  [value]="name.matchText"
                  [disabled]="disabled()"
                  (input)="setText(i, $any($event.target).value)"
                />
              }
              <label class="small" [for]="id + '-kind-' + i">{{
                'billMatch.kind.label' | t
              }}</label>
              <select
                [id]="id + '-kind-' + i"
                class="input"
                [value]="name.matchKind"
                [disabled]="disabled()"
                (change)="setKind(i, $any($event.target).value)"
              >
                @for (kind of kinds; track kind) {
                  <option [value]="kind">{{ kindKey(kind) | t }}</option>
                }
              </select>
              <label class="small" [for]="id + '-account-' + i">
                {{ 'billMatch.account.label' | t }}
              </label>
              <select
                [id]="id + '-account-' + i"
                class="input"
                [value]="name.accountId ?? ''"
                [disabled]="disabled()"
                (change)="setAccount(i, $any($event.target).value)"
              >
                <option value="">{{ 'billMatch.account.any' | t }}</option>
                @for (account of accounts(); track account.id) {
                  <option [value]="account.id">{{ account.name }}</option>
                }
              </select>
              @if (i > 0) {
                <div>
                  <button
                    type="button"
                    class="btn btn-secondary btn-small"
                    [disabled]="disabled()"
                    (click)="remove(i)"
                  >
                    {{ 'billMatch.remove' | t }}
                  </button>
                </div>
              }
            </fieldset>
          }
          @if (names().length < maximum) {
            <div>
              <button
                type="button"
                class="btn btn-secondary btn-small"
                [disabled]="disabled() || first().matchText.trim() === ''"
                (click)="add()"
              >
                {{ 'billMatch.add' | t }}
              </button>
            </div>
          }
        </div>
      </details>
    </div>
  `,
  styles: `
    .more summary {
      cursor: pointer;
      color: var(--color-accent-text);
      padding-block: var(--space-2);
    }
    .name {
      margin: 0;
      padding: var(--space-3);
      border: 1px solid var(--color-divider);
      border-radius: var(--radius-sm);
    }
  `,
})
export class StatementNamesFieldComponent {
  private readonly service = inject(StatementNamesService);
  private readonly i18n = inject(I18nService);

  /** The names, the first one the text box. Never empty while shown: one blank draft at least. */
  readonly names = model<StatementNameDraft[]>([]);
  readonly billName = input('');
  readonly accounts = input<readonly Account[]>([]);
  readonly currency = input('');
  readonly disabled = input(false);

  protected readonly id = `statement-names-${nextId++}`;
  protected readonly kinds = KINDS;
  protected readonly maximum = MAXIMUM;

  protected readonly first = computed<StatementNameDraft>(
    () => this.names()[0] ?? { matchText: '', matchKind: 'CONTAINS', accountId: null },
  );

  private readonly preview = signal<StatementPreview | null>(null);
  private timer: ReturnType<typeof setTimeout> | null = null;
  private asked = 0;

  protected readonly previewText = computed(() => {
    const found = this.preview();
    if (this.first().matchText.trim() === '' || found === null) {
      return '';
    }
    const row = found.rows[0];
    if (!row) {
      return this.i18n.t('billMatch.preview.none');
    }
    const params = {
      count: found.matched,
      payee: row.payeeName,
      amount: this.i18n.formatMoney(row.amount, this.currency()),
      date: this.i18n.formatDate(row.date),
    };
    return found.matched === 1
      ? this.i18n.t('billMatch.preview.one', params)
      : this.i18n.t('billMatch.preview.some', params);
  });

  constructor() {
    // The preview follows the first name, 300 ms after the last keystroke.
    effect(() => {
      const draft = this.first();
      this.schedule(draft);
    });
    inject(DestroyRef).onDestroy(() => {
      if (this.timer !== null) {
        clearTimeout(this.timer);
      }
    });
  }

  protected kindKey(kind: MatchKind): MessageKey {
    switch (kind) {
      case 'CONTAINS':
        return 'billMatch.kind.CONTAINS';
      case 'STARTS_WITH':
        return 'billMatch.kind.STARTS_WITH';
      case 'EXACT':
        return 'billMatch.kind.EXACT';
    }
  }

  protected setText(index: number, text: string): void {
    this.edit(index, { matchText: text });
  }

  protected setKind(index: number, kind: MatchKind): void {
    this.edit(index, { matchKind: kind });
  }

  protected setAccount(index: number, accountId: string): void {
    this.edit(index, { accountId: accountId === '' ? null : accountId });
  }

  protected add(): void {
    this.names.update((all) => [
      ...(all.length === 0 ? [this.first()] : all),
      { matchText: '', matchKind: 'CONTAINS', accountId: null },
    ]);
  }

  protected remove(index: number): void {
    this.names.update((all) => all.filter((_, at) => at !== index));
  }

  private edit(index: number, change: Partial<StatementNameDraft>): void {
    this.names.update((all) => {
      const next = all.length === 0 ? [this.first()] : [...all];
      next[index] = { ...next[index], ...change };
      return next;
    });
  }

  private schedule(draft: StatementNameDraft): void {
    if (this.timer !== null) {
      clearTimeout(this.timer);
    }
    const asked = ++this.asked;
    if (draft.matchText.trim() === '') {
      this.preview.set(null);
      return;
    }
    this.timer = setTimeout(() => {
      void firstValueFrom(this.service.preview({ ...draft, matchText: draft.matchText.trim() }))
        .then((found) => {
          if (asked === this.asked) {
            this.preview.set(found);
          }
        })
        .catch(() => {
          if (asked === this.asked) {
            this.preview.set(null);
          }
        });
    }, 300);
  }
}
