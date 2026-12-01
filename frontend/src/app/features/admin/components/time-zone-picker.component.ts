import {
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  linkedSignal,
  output,
} from '@angular/core';
import { ApiError } from '../../../core/api-error';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';

/** The IANA zones this browser knows, UTC first. Empty where the browser cannot list them. */
function knownZones(): readonly string[] {
  const listed = (
    Intl as unknown as { supportedValuesOf?: (key: string) => string[] }
  ).supportedValuesOf?.('timeZone');
  return listed ? ['UTC', ...listed.filter((zone) => zone !== 'UTC')] : [];
}

/**
 * The instance's time zone (ADR-0053): a searchable list of IANA names, always editable.
 * Presentational: it asks for the change; the server decides whether the name is a real zone.
 */
@Component({
  selector: 'app-time-zone-picker',
  imports: [TranslatePipe, ErrorAlertComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <form class="stack" (submit)="$event.preventDefault(); save()">
      <p class="card-note">{{ 'admin.timeZone.note' | t }}</p>
      <div class="field">
        <label for="admin-time-zone">{{ 'admin.timeZone.label' | t }}</label>
        <input
          id="admin-time-zone"
          class="input"
          type="text"
          list="admin-time-zone-names"
          autocomplete="off"
          autocapitalize="off"
          spellcheck="false"
          maxlength="64"
          [value]="draft()"
          (input)="draft.set($any($event.target).value)"
        />
        <datalist id="admin-time-zone-names">
          @for (name of zones; track name) {
            <option [value]="name"></option>
          }
        </datalist>
      </div>
      @if (fromDevice()) {
        <p class="field-hint">{{ 'admin.timeZone.fromDevice' | t }}</p>
      }
      <app-error-alert [error]="error()" />
      @if (saved()) {
        <div class="alert alert-success" role="status">
          <p>{{ 'admin.timeZone.saved' | t: { zone: zone() ?? '' } }}</p>
        </div>
      }
      <div>
        <button type="submit" class="btn btn-primary" [disabled]="busy() || !canSave()">
          {{ 'admin.timeZone.save' | t }}
        </button>
      </div>
    </form>
  `,
  styles: `
    p {
      margin: 0;
    }
  `,
})
export class TimeZonePickerComponent {
  /** The zone the server holds; `null` until one is chosen, when the server reads UTC. */
  readonly zone = input.required<string | null>();
  /** The page set the zone from this device's, without being asked. */
  readonly fromDevice = input(false);
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);
  /** Whether the last save went through, for the notice. */
  readonly saved = input(false);

  readonly chosen = output<string>();

  protected readonly zones = knownZones();
  protected readonly draft = linkedSignal(() => this.zone() ?? '');

  protected readonly canSave = computed(() => {
    const name = this.draft().trim();
    return (
      name !== '' && name !== this.zone() && (this.zones.length === 0 || this.zones.includes(name))
    );
  });

  protected save(): void {
    if (this.canSave()) {
      this.chosen.emit(this.draft().trim());
    }
  }
}
