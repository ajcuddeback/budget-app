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

interface ZoneOption {
  readonly name: string;
  readonly label: string;
}

interface ZoneGroup {
  readonly region: string;
  readonly options: readonly ZoneOption[];
}

/** "UTC−05:00" for the zone as it is today, or nothing where the browser cannot say. */
function offsetOf(zone: string): string {
  try {
    const part = new Intl.DateTimeFormat('en-US', { timeZone: zone, timeZoneName: 'longOffset' })
      .formatToParts(new Date())
      .find((p) => p.type === 'timeZoneName')?.value;
    return part ? part.replace('GMT', 'UTC').replace('-', '−') : '';
  } catch {
    return '';
  }
}

/** The whole name, so the closed list reads "America/New_York (UTC−05:00)". */
function optionFor(name: string): ZoneOption {
  const offset = offsetOf(name);
  return { name, label: offset ? `${name} (${offset})` : name };
}

/**
 * The instance's time zone (ADR-0053): a dropdown of the zones the server accepts, grouped by
 * region. Presentational: it asks for the change; the server decides whether the name is a zone.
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
        <select
          id="admin-time-zone"
          class="input"
          [value]="draft()"
          (change)="draft.set($any($event.target).value)"
        >
          @if (draft() === '') {
            <option value="" disabled>{{ 'admin.timeZone.choose' | t }}</option>
          }
          @for (option of ungrouped(); track option.name) {
            <option [value]="option.name" [selected]="option.name === draft()">
              {{ option.label }}
            </option>
          }
          @for (group of groups(); track group.region) {
            <optgroup [label]="group.region">
              @for (option of group.options; track option.name) {
                <option [value]="option.name" [selected]="option.name === draft()">
                  {{ option.label }}
                </option>
              }
            </optgroup>
          }
        </select>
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
  /** The names the server accepts (`GET /api/admin/time-zones`). */
  readonly zones = input<readonly string[]>([]);
  /** The page set the zone from this device's, without being asked. */
  readonly fromDevice = input(false);
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);
  /** Whether the last save went through, for the notice. */
  readonly saved = input(false);

  readonly chosen = output<string>();

  protected readonly draft = linkedSignal(() => this.zone() ?? '');

  /** The held zone is always listed, even if the server's list no longer carries it. */
  private readonly names = computed(() => {
    const held = this.zone();
    const listed = this.zones();
    return held && !listed.includes(held) ? [held, ...listed] : listed;
  });

  protected readonly ungrouped = computed<readonly ZoneOption[]>(() =>
    this.names()
      .filter((name) => !name.includes('/'))
      .map(optionFor),
  );

  protected readonly groups = computed<readonly ZoneGroup[]>(() => {
    const byRegion = new Map<string, ZoneOption[]>();
    for (const name of this.names().filter((n) => n.includes('/'))) {
      const region = name.slice(0, name.indexOf('/'));
      const options = byRegion.get(region) ?? [];
      options.push(optionFor(name));
      byRegion.set(region, options);
    }
    return [...byRegion].map(([region, options]) => ({ region, options }));
  });

  protected readonly canSave = computed(() => this.draft() !== '' && this.draft() !== this.zone());

  protected save(): void {
    if (this.canSave()) {
      this.chosen.emit(this.draft());
    }
  }
}
