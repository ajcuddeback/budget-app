import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  input,
  signal,
  untracked,
} from '@angular/core';
import { FormControl } from '@angular/forms';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import {
  LedgerNegative,
  fromLedger,
  isZeroFigure,
  readTypedSign,
  startingNegative,
  toLedger,
} from '../data/signed-balance';

/**
 * A balance field that works on any keyboard (#147): the figure, unsigned, and a two-way choice
 * for which side of zero it is on. A card is asked what is **owed** (*I owe this* / *Card owes
 * me*); anything else what it **holds** (*Money in it* / *Below zero (overdrawn)*).
 *
 * The form control it is given holds the **ledger's signed string**, exactly as the API takes it,
 * so the form, its validators, its patch and a prefilled figure from the bank all work as before.
 * The sign is put on and taken off here (`signed-balance.ts`) and nowhere else. A minus typed at
 * the front, where a keyboard has one, is the app's own sign (owed on a card, overdrawn on anything
 * else): it moves to the choice and leaves the box.
 *
 * Until the person picks a side, or the form opens on a figure that has one, the side follows the
 * type: switching a new account to a card turns its figure into what is owed.
 */
@Component({
  selector: 'app-balance-field',
  imports: [TranslatePipe, FieldErrorComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="field">
      <label [for]="fieldId()" [id]="fieldId() + '-label'">{{ label() }}</label>
      <!-- Deliberately type="text": a number input hands back a double (ADR-0006). -->
      <input
        class="input"
        type="text"
        inputmode="decimal"
        autocomplete="off"
        spellcheck="false"
        dir="ltr"
        [id]="fieldId()"
        [value]="figure()"
        [disabled]="disabled()"
        [attr.aria-describedby]="
          hint() ? fieldId() + '-hint ' + fieldId() + '-error' : fieldId() + '-error'
        "
        [attr.aria-invalid]="control().invalid && control().touched ? 'true' : null"
        (input)="typed($any($event.target))"
        (blur)="control().markAsTouched()"
      />
      <div class="sides" role="radiogroup" [attr.aria-label]="sidesLabel() | t">
        @for (side of sides(); track side.key) {
          <label class="side" [class.is-chosen]="negative() === side.negative">
            <input
              type="radio"
              [name]="fieldId() + '-side'"
              [checked]="negative() === side.negative"
              [disabled]="disabled()"
              (change)="choose(side.negative)"
            />
            {{ side.key | t }}
          </label>
        }
      </div>
      @if (hint()) {
        <p class="field-hint" [id]="fieldId() + '-hint'">{{ hint() }}</p>
      }
      <app-field-error [control]="control()" [errorId]="fieldId() + '-error'" />
    </div>
  `,
  styles: `
    .sides {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-2);
    }

    .side {
      display: inline-flex;
      align-items: center;
      gap: var(--space-2);
      min-block-size: 2.75rem;
      padding-block: var(--space-1);
      padding-inline: var(--space-3);
      border: 1px solid var(--field-border);
      border-radius: 999px;
      cursor: pointer;
    }

    .side.is-chosen {
      border-color: var(--color-primary);
      background: color-mix(in srgb, var(--color-primary) 14%, var(--color-surface));
      font-weight: 600;
    }

    .side input {
      margin: 0;
      accent-color: var(--color-primary);
    }
  `,
})
export class BalanceFieldComponent {
  /** Holds the ledger's signed string: `-523.10` for a card owing 523.10. */
  readonly control = input.required<FormControl<string>>();
  readonly fieldId = input.required<string>();
  /** Already translated by the form that owns it, and different for a card. */
  readonly label = input.required<string>();
  readonly hint = input('');
  /** A card is asked what is owed; everything else what it holds. */
  readonly card = input(false);

  protected readonly figure = signal('');
  protected readonly negative = signal<LedgerNegative>(false);
  protected readonly disabled = signal(false);

  /** The person picked a side, or the figure came with one: the type no longer decides it. */
  private chosen = false;
  /** What this field last wrote, so its own write is not read back as a new figure. */
  private written: string | null = null;

  protected readonly sidesLabel = computed(() =>
    this.card() ? 'accounts.sign.cardLabel' : 'accounts.sign.label',
  );
  protected readonly sides = computed(() =>
    this.card()
      ? [
          { key: 'accounts.sign.owed' as const, negative: true },
          { key: 'accounts.sign.inCredit' as const, negative: false },
        ]
      : [
          { key: 'accounts.sign.held' as const, negative: false },
          { key: 'accounts.sign.overdrawn' as const, negative: true },
        ],
  );

  constructor() {
    effect((onCleanup) => {
      const control = this.control();
      untracked(() => this.adopt(control.value));
      const changes = control.valueChanges.subscribe((value) => this.adopt(value));
      const status = control.statusChanges.subscribe(() => this.disabled.set(control.disabled));
      this.disabled.set(control.disabled);
      onCleanup(() => {
        changes.unsubscribe();
        status.unsubscribe();
      });
    });
    effect(() => {
      const card = this.card();
      untracked(() => {
        if (!this.chosen) {
          this.negative.set(startingNegative(card));
          this.write();
        }
      });
    });
  }

  protected typed(box: HTMLInputElement): void {
    const read = readTypedSign(box.value);
    if (read.negative !== null) {
      // The sign leaves the box: the choice beside it now says it, in words.
      box.value = read.figure;
      this.negative.set(read.negative);
      this.chosen = true;
    }
    this.figure.set(read.figure);
    this.write();
  }

  protected choose(negative: LedgerNegative): void {
    this.negative.set(negative);
    this.chosen = true;
    this.write();
  }

  /** A figure from outside: the form opened, was reset, or was prefilled. */
  private adopt(value: string): void {
    if (value === this.written) {
      return;
    }
    const split = fromLedger(value ?? '', untracked(this.card));
    this.figure.set(split.figure);
    this.negative.set(split.negative);
    this.chosen = !isZeroFigure(split.figure);
    this.written = null;
  }

  private write(): void {
    const control = this.control();
    const ledger = toLedger(this.figure(), this.negative());
    if (ledger === control.value) {
      return;
    }
    this.written = ledger;
    control.setValue(ledger);
    control.markAsDirty();
  }
}
