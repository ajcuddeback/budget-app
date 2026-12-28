import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  input,
  output,
  untracked,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { map } from 'rxjs';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { MessageKey } from '../../../../core/i18n/messages';
import { TranslatePipe } from '../../../../core/i18n/t.pipe';
import {
  LogLevelSetting,
  SETTABLE_LOG_LEVELS,
  SetLogLevelRequest,
  SettableLogLevel,
  isSettableLogLevel,
  takesDuration,
} from '../data/logs.models';

/** One area's level, with every word already chosen by the page. */
export interface LogLevelRowView {
  setting: LogLevelSetting;
  label: string;
  /** "Info", or "Debug until 14:30, then back to normal". */
  state: string;
  /** Not at its default: "Back to normal" is offered. */
  changed: boolean;
}

/**
 * The app overall or one area: its level now, a level select with a duration for Debug and Trace,
 * Apply, and Back to normal. Presentational — it emits what was chosen and the page sends it.
 */
@Component({
  selector: 'app-log-level-row',
  imports: [ReactiveFormsModule, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  // A group named by its area, so "Apply" and "Back to normal" are heard as this area's.
  host: { role: 'group', '[attr.aria-labelledby]': 'titleId()' },
  template: `
    <div class="level-main">
      <span class="row-title" [attr.id]="titleId()">{{ row().label }}</span>
      <span class="row-sub" [attr.id]="stateId()">{{ row().state }}</span>
    </div>
    <form class="level-form" [formGroup]="form" (ngSubmit)="submit()">
      <div class="field">
        <label class="visually-hidden" [attr.for]="levelId()">{{
          'logs.settings.detail.levelFor' | t: { area: row().label }
        }}</label>
        <select
          class="input"
          formControlName="level"
          [attr.id]="levelId()"
          [attr.aria-describedby]="stateId()"
        >
          @for (level of levels; track level.value) {
            <option [value]="level.value">{{ level.key | t }}</option>
          }
        </select>
      </div>
      @if (needsDuration()) {
        <div class="field">
          <!-- Named with its area too ("For how long, Bank sync"): one shows per Debug row. -->
          <span class="visually-hidden" [attr.id]="durationId() + '-label'">{{
            'logs.settings.detail.duration' | t
          }}</span>
          <select
            class="input"
            formControlName="durationHours"
            [attr.id]="durationId()"
            [attr.aria-labelledby]="durationId() + '-label ' + titleId()"
          >
            @for (option of durations(); track option.hours) {
              <option [ngValue]="option.hours">{{ option.label }}</option>
            }
          </select>
        </div>
      }
      <!-- Only once something is chosen: seven Apply buttons at rest crowded a phone. -->
      @if (dirty()) {
        <button type="submit" class="btn btn-primary btn-small" [disabled]="busy()">
          {{ 'logs.settings.detail.apply' | t }}
        </button>
      }
      @if (row().changed) {
        <button
          type="button"
          class="btn btn-secondary btn-small"
          [disabled]="busy()"
          (click)="resetRequested.emit()"
        >
          {{ 'logs.settings.detail.normal' | t }}
        </button>
      }
    </form>
  `,
  styles: `
    :host {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--space-2) var(--space-4);
      padding-block: var(--space-3);
      border-block-end: 1px solid var(--color-divider);
    }

    /* The block's own rule follows the last row; two lines there read as a gap in the list. */
    :host(:last-child) {
      border-block-end: 0;
    }

    .level-main {
      display: flex;
      flex-direction: column;
      flex: 1 1 14rem;
      min-inline-size: 0;
    }

    .level-form {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-2);
    }

    .level-form .input {
      inline-size: auto;
      min-inline-size: 8rem;
    }
  `,
})
export class LogLevelRowComponent {
  readonly row = input.required<LogLevelRowView>();
  /** The hour choices, each already worded: "1 hour", "4 hours". */
  readonly durations = input.required<readonly { hours: number; label: string }[]>();
  readonly defaultDurationHours = input.required<number>();
  readonly busy = input(false);

  readonly applied = output<SetLogLevelRequest>();
  readonly resetRequested = output<void>();

  /** Info, Debug and Trace: never quieter than Info, which the server refuses. */
  protected readonly levels = SETTABLE_LOG_LEVELS.map((value) => ({
    value,
    key: `logs.level.${value}` as MessageKey,
  }));

  protected readonly form = new FormGroup({
    level: new FormControl<SettableLogLevel>('INFO', { nonNullable: true }),
    durationHours: new FormControl<number>(24, { nonNullable: true }),
  });

  private readonly chosen = toSignal(this.form.controls.level.valueChanges, {
    initialValue: this.form.controls.level.value,
  });

  protected readonly dirty = toSignal(this.form.valueChanges.pipe(map(() => this.form.dirty)), {
    initialValue: false,
  });

  /**
   * Only while a change is being made: at rest the row's own line says until when the level runs,
   * and a box reading "24 hours" beside "Debug until 3:30 PM" told a different story.
   */
  protected readonly needsDuration = computed(() => takesDuration(this.chosen()) && this.dirty());
  protected readonly levelId = computed(() => `log-level-${this.row().setting.area}`);
  protected readonly durationId = computed(() => `log-duration-${this.row().setting.area}`);
  protected readonly titleId = computed(() => `log-level-title-${this.row().setting.area}`);
  protected readonly stateId = computed(() => `log-level-state-${this.row().setting.area}`);

  constructor() {
    // The server's answer is the truth: whenever it changes, the select shows what is set.
    effect(() => {
      const setting = this.row().setting;
      const hours = this.defaultDurationHours();
      untracked(() =>
        this.form.reset({
          level: isSettableLogLevel(setting.level) ? setting.level : 'INFO',
          durationHours: hours,
        }),
      );
    });
  }

  protected submit(): void {
    const { level, durationHours } = this.form.getRawValue();
    this.applied.emit(takesDuration(level) ? { level, durationHours } : { level });
  }
}
