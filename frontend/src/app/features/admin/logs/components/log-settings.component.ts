import {
  ChangeDetectionStrategy,
  Component,
  effect,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { BytesPipe, CountPipe, DateTimePipe } from '../../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../../core/i18n/t.pipe';
import { LogSettings, SetLogLevelRequest } from '../data/logs.models';
import { LogChangeRowView, LogChangesComponent } from './log-changes.component';
import { LogLevelRowComponent, LogLevelRowView } from './log-level-row.component';

/** A line under a block after a write: what happened, in words the page chose. */
export interface LogSettingsNotice {
  text: string;
  failed: boolean;
}

/**
 * The Log settings card's four blocks: _Detail_ (a level per area), _Keep logs for_ (retention),
 * _Storage_ (what is held now), and _Changes to logging_ (who changed these, or downloaded). Presentational — the page reads and writes; this draws the
 * settings it is handed and emits what the administrator asked for.
 *
 * The day limits are checked here as well as on the server, for an answer before the request; the
 * server's `400` is still the rule.
 */
@Component({
  selector: 'app-log-settings',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    BytesPipe,
    CountPipe,
    DateTimePipe,
    LogLevelRowComponent,
    LogChangesComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @let s = settings();
    <section aria-labelledby="logs-detail-heading">
      <h3 class="subsection-title" id="logs-detail-heading">
        {{ 'logs.settings.detail.heading' | t }}
      </h3>
      <p class="card-note">{{ 'logs.settings.detail.lede' | t }}</p>
      <div class="levels">
        @for (row of levels(); track row.setting.area) {
          <app-log-level-row
            [row]="row"
            [durations]="durations()"
            [defaultDurationHours]="s.defaultDebugDurationHours"
            [busy]="busyArea() !== null"
            (applied)="levelApplied.emit({ area: row.setting.area, request: $event })"
            (resetRequested)="levelReset.emit(row.setting)"
          />
        }
      </div>
      <div aria-live="polite">
        @if (levelNotice(); as notice) {
          <p class="notice" [class.field-error]="notice.failed">{{ notice.text }}</p>
        }
      </div>
    </section>

    <section class="subsection" aria-labelledby="logs-retention-heading">
      <h3 class="subsection-title" id="logs-retention-heading">
        {{ 'logs.settings.retention.heading' | t }}
      </h3>
      <form class="field" [formGroup]="retention" (ngSubmit)="saveDays()">
        <label for="logs-retention-days">{{ 'logs.settings.retention.label' | t }}</label>
        <div class="retention">
          <input
            id="logs-retention-days"
            class="input days"
            type="number"
            inputmode="numeric"
            step="1"
            [min]="s.minRetentionDays"
            [max]="s.maxRetentionDays"
            formControlName="days"
            [attr.aria-invalid]="invalidShown() ? 'true' : null"
            aria-describedby="logs-retention-hint logs-retention-error"
          />
          <button type="submit" class="btn btn-primary" [disabled]="retentionBusy()">
            {{ 'logs.settings.retention.save' | t }}
          </button>
        </div>
        <p class="field-hint" id="logs-retention-hint">
          {{
            'logs.settings.retention.hint' | t: { min: s.minRetentionDays, max: s.maxRetentionDays }
          }}
        </p>
        <p class="field-error" id="logs-retention-error">
          @if (invalidShown()) {
            {{
              'logs.settings.retention.invalid'
                | t: { min: s.minRetentionDays, max: s.maxRetentionDays }
            }}
          }
        </p>
      </form>
      <div aria-live="polite">
        @if (retentionNotice(); as notice) {
          <p class="notice" [class.field-error]="notice.failed">{{ notice.text }}</p>
        }
      </div>
    </section>

    <section class="subsection" aria-labelledby="logs-storage-heading">
      <h3 class="subsection-title" id="logs-storage-heading">
        {{ 'logs.settings.storage.heading' | t }}
      </h3>
      <dl class="facts">
        <div>
          <dt>{{ 'logs.settings.storage.rows' | t }}</dt>
          <dd>{{ s.storage.rows | count }}</dd>
        </div>
        <div>
          <dt>{{ 'logs.settings.storage.oldest' | t }}</dt>
          <dd>
            @if (s.storage.oldestAt) {
              {{ s.storage.oldestAt | dateTime }}
            } @else {
              {{ 'logs.settings.storage.none' | t }}
            }
          </dd>
        </div>
        <div>
          <dt>{{ 'logs.settings.storage.bytes' | t }}</dt>
          <dd>{{ s.storage.bytes | bytes }}</dd>
        </div>
        <div>
          <dt>{{ 'logs.settings.storage.maxRows' | t }}</dt>
          <dd>{{ s.storage.maxRows | count }}</dd>
        </div>
        @if (s.storage.droppedSinceStart > 0) {
          <div>
            <dt>{{ 'logs.settings.storage.dropped' | t }}</dt>
            <dd>{{ s.storage.droppedSinceStart | count }}</dd>
          </div>
        }
      </dl>
    </section>

    <section class="subsection" aria-labelledby="logs-changes-heading">
      <app-log-changes [changes]="changes()" />
    </section>
  `,
  styles: `
    :host {
      display: block;
    }

    .levels {
      border-block-start: 1px solid var(--color-divider);
      margin-block-start: var(--space-3);
    }

    .subsection {
      margin-block-start: var(--space-6);
      padding-block-start: var(--space-6);
      border-block-start: 1px solid var(--color-divider);
    }

    .subsection-title {
      font-size: 1.125rem;
      margin-block-end: var(--space-2);
    }

    .retention {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-2) var(--space-3);
    }

    .days {
      inline-size: 8rem;
    }

    .field-error:empty {
      display: none;
    }

    .notice {
      margin: var(--space-2) 0 0;
    }

    .facts {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(11rem, 1fr));
      gap: var(--space-4) var(--space-6);
      margin: 0;
    }

    .facts dt {
      color: var(--color-muted);
      font-size: 0.875rem;
    }

    .facts dd {
      margin: 0;
      font-weight: 600;
      font-variant-numeric: tabular-nums;
    }
  `,
})
export class LogSettingsComponent {
  readonly settings = input.required<LogSettings>();
  readonly levels = input.required<readonly LogLevelRowView[]>();
  readonly durations = input.required<readonly { hours: number; label: string }[]>();
  /** The area whose level is being sent, if any: every row waits for it. */
  readonly busyArea = input<string | null>(null);
  readonly levelNotice = input<LogSettingsNotice | null>(null);
  readonly retentionBusy = input(false);
  readonly retentionNotice = input<LogSettingsNotice | null>(null);
  /**
   * Bumped by the page when the days box should show the server's figure again — on a load, a
   * save and a stale re-read — and not on a level change, which must not throw away what was typed.
   */
  readonly revision = input(0);
  /** Who changed logging, newest first, already worded by the page. */
  readonly changes = input<readonly LogChangeRowView[]>([]);

  readonly levelApplied = output<{ area: string; request: SetLogLevelRequest }>();
  readonly levelReset = output<{ area: string; defaultLevel: string }>();
  readonly retentionSaved = output<number>();

  protected readonly retention = new FormGroup({ days: new FormControl<number | null>(null) });
  private readonly days = this.retention.controls.days;
  /** Said once the person has typed or tried to save — not on a figure the server sent. */
  protected readonly invalidShown = signal(false);

  constructor() {
    this.days.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe(() => this.invalidShown.set(this.days.invalid && this.days.dirty));
    effect(() => {
      this.revision();
      const current = untracked(() => this.settings());
      untracked(() => {
        this.days.setValidators([
          Validators.required,
          Validators.min(current.minRetentionDays),
          Validators.max(current.maxRetentionDays),
          Validators.pattern(/^\d+$/),
        ]);
        this.days.reset(current.retentionDays);
        this.invalidShown.set(false);
      });
    });
  }

  protected saveDays(): void {
    this.invalidShown.set(this.days.invalid);
    const value = this.days.value;
    if (this.days.invalid || value === null) {
      return;
    }
    this.retentionSaved.emit(value);
  }
}
