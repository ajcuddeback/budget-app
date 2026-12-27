import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { MessageKey } from '../../../../core/i18n/messages';
import { TranslatePipe } from '../../../../core/i18n/t.pipe';
import {
  LEVEL_FILTERS,
  LOG_AREAS,
  LevelFilter,
  LogArea,
  SEARCH_MAX_LENGTH,
  TIME_PRESETS,
  TimePreset,
} from '../data/logs.models';

export type LogFiltersForm = FormGroup<{
  time: FormControl<TimePreset>;
  level: FormControl<LevelFilter>;
  area: FormControl<LogArea | 'ALL'>;
  q: FormControl<string>;
}>;

/**
 * The four filters, in one row on a desktop and stacked on a phone, and the "Showing one request"
 * chip when a correlation id narrows the list. Presentational: the page owns the form and reacts
 * to it; this only draws it.
 */
@Component({
  selector: 'app-log-filters',
  imports: [ReactiveFormsModule, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <form class="filters" role="search" [formGroup]="form()" (ngSubmit)="searched.emit()">
      <div class="field">
        <label for="logs-filter-time">{{ 'logs.filters.time' | t }}</label>
        <select id="logs-filter-time" class="input" formControlName="time">
          @for (preset of presets; track preset.value) {
            <option [value]="preset.value">{{ preset.key | t }}</option>
          }
        </select>
      </div>
      <div class="field">
        <label for="logs-filter-level">{{ 'logs.filters.level' | t }}</label>
        <select id="logs-filter-level" class="input" formControlName="level">
          @for (level of levels; track level.value) {
            <option [value]="level.value">{{ level.key | t }}</option>
          }
        </select>
      </div>
      <div class="field">
        <label for="logs-filter-area">{{ 'logs.filters.area' | t }}</label>
        <select id="logs-filter-area" class="input" formControlName="area">
          @for (area of areas; track area.value) {
            <option [value]="area.value">{{ area.key | t }}</option>
          }
        </select>
      </div>
      <div class="field">
        <label for="logs-filter-q">{{ 'logs.filters.search' | t }}</label>
        <input
          id="logs-filter-q"
          class="input"
          type="search"
          formControlName="q"
          autocomplete="off"
          [attr.maxlength]="searchMax"
          aria-describedby="logs-filter-q-hint"
        />
        <p class="field-hint" id="logs-filter-q-hint">{{ 'logs.filters.searchHint' | t }}</p>
      </div>
    </form>
    @if (oneRequest()) {
      <div class="chip">
        <span>{{ 'logs.filters.oneRequest' | t }}</span>
        <button type="button" class="btn btn-secondary btn-small" (click)="clearRequest.emit()">
          {{ 'logs.filters.clear' | t }}
        </button>
      </div>
    }
  `,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--space-3);
    }

    .filters {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(13rem, 1fr));
      gap: var(--space-3) var(--space-4);
      align-items: start;
    }

    .chip {
      display: inline-flex;
      flex-wrap: wrap;
      align-items: center;
      align-self: flex-start;
      gap: var(--space-2) var(--space-3);
      padding: var(--space-1) var(--space-1) var(--space-1) var(--space-4);
      border: 1px solid var(--field-border);
      border-radius: 999px;
      font-weight: 600;
    }
  `,
})
export class LogFiltersComponent {
  readonly form = input.required<LogFiltersForm>();
  /** A correlation id is applied: show the chip that takes it off. */
  readonly oneRequest = input(false);

  readonly searched = output<void>();
  readonly clearRequest = output<void>();

  protected readonly searchMax = SEARCH_MAX_LENGTH;
  protected readonly presets = TIME_PRESETS.map((value) => ({
    value,
    key: `logs.filters.time.${value}` as MessageKey,
  }));
  protected readonly levels = LEVEL_FILTERS.map((value) => ({
    value,
    key: `logs.filters.level.${value}` as MessageKey,
  }));
  protected readonly areas = (['ALL', ...LOG_AREAS] as const).map((value) => ({
    value,
    key: (value === 'ALL' ? 'logs.filters.area.ALL' : `logs.area.${value}`) as MessageKey,
  }));
}
