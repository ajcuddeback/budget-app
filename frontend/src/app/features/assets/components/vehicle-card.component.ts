import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { toSignal } from '@angular/core/rxjs-interop';
import { firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { currentDate } from '../../../core/period';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import {
  aboveZero,
  applyServerFieldErrors,
  positiveAmount,
} from '../../../shared/forms/validators';
import { Asset, EstimateStart, VinLookupStatus } from '../data/asset.models';
import { estimateSaid } from '../data/asset-text';
import { AssetsService } from '../data/assets.service';
import {
  Condition,
  applyDecoded,
  buildVehicleRequest,
  isVin,
  modelYearValidator,
  vehicleFormFrom,
  vehicleTitle,
  vinValidator,
  yearlyRateValidator,
} from '../data/vehicle-form';

/**
 * A car's details and its estimated value (#151, docs/features/assets.md "Vehicle value"), on the
 * car's own page. Reads as a few lines; a writer edits them in place.
 *
 * Look up is offered only while the administrator has VIN lookup on, and sends nothing until it is
 * tapped: the server, never the browser, asks NHTSA (ADR-0073). The VIN is never shown whole — the
 * server sends only its last six characters — so the field starts empty and an empty field keeps it.
 */
@Component({
  selector: 'app-vehicle-card',
  imports: [ReactiveFormsModule, TranslatePipe, ErrorAlertComponent, FieldErrorComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './vehicle-card.component.html',
  styleUrl: './vehicle-card.component.css',
})
export class VehicleCardComponent {
  private readonly assets = inject(AssetsService);
  private readonly i18n = inject(I18nService);
  private readonly fb = inject(NonNullableFormBuilder);

  readonly asset = input.required<Asset>();
  readonly canWrite = input(false);
  /** Null while unknown, or from a server a release behind: no Look up then. */
  readonly lookup = input<VinLookupStatus | null>(null);

  /** `edit` opens the form at once, `estimate` with Estimate its value ticked (#173). Once. */
  readonly openWith = input<string | undefined>(undefined);

  /** The asset as the server saved it. */
  readonly saved = output<Asset>();

  protected readonly editing = signal(false);
  protected readonly busy = signal(false);
  protected readonly looking = signal(false);
  protected readonly failure = signal<ApiError | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly lookedUp = signal(false);

  protected readonly today = currentDate();
  protected readonly conditions: readonly Condition[] = ['unknown', 'new', 'used'];
  protected readonly starts: readonly EstimateStart[] = ['PURCHASE', 'VALUE'];
  protected readonly startKey: Readonly<Record<EstimateStart, MessageKey>> = {
    PURCHASE: 'assets.vehicle.startFrom.PURCHASE',
    VALUE: 'assets.vehicle.startFrom.VALUE',
  };
  private readonly conditionKeys: Readonly<Record<Condition, MessageKey>> = {
    unknown: 'assets.vehicle.condition.unknown',
    new: 'assets.vehicle.condition.new',
    used: 'assets.vehicle.condition.used',
  };

  protected readonly form = this.fb.group({
    vin: ['', [vinValidator]],
    forgetVin: [false],
    modelYear: ['', [modelYearValidator]],
    make: ['', [Validators.maxLength(60)]],
    model: ['', [Validators.maxLength(60)]],
    trim: ['', [Validators.maxLength(60)]],
    purchasePrice: ['', [positiveAmount]],
    purchaseDate: [''],
    condition: ['unknown' as Condition],
    estimate: [false],
    yearlyRate: ['', [yearlyRateValidator]],
    startFrom: ['PURCHASE' as EstimateStart],
  });

  private readonly estimateOn = toSignal(this.form.controls.estimate.valueChanges, {
    initialValue: false,
  });

  /** The estimate's settings are shown only while it is ticked. */
  protected readonly estimating = computed(() => this.estimateOn());

  protected readonly title = computed(() => vehicleTitle(this.asset()));

  protected readonly estimateLine = computed(() => {
    const said = estimateSaid(this.asset(), {
      money: (amount, currency) => this.i18n.formatMoney(amount, currency),
      month: (period) => this.i18n.formatMonth(period),
      date: (iso) => this.i18n.formatDate(iso),
      duration: () => '',
    });
    return said === null ? null : this.i18n.t(said.key, said.params);
  });

  /** Turned on beside a value typed after the curve's last point: when the estimate shows. */
  protected readonly showsFromLine = computed(() => {
    const asset = this.asset();
    const day = asset.vehicle?.estimateShowsFrom ?? null;
    if (asset.estimate !== 'DEPRECIATION' || day === null) {
      return null;
    }
    return this.i18n.t('assets.vehicle.showsFrom', { date: this.i18n.formatDate(day) });
  });

  protected readonly boughtLine = computed(() => {
    const vehicle = this.asset().vehicle;
    if (!vehicle || vehicle.purchasePrice === null || vehicle.purchaseDate === null) {
      return null;
    }
    return this.i18n.t('assets.vehicle.bought', {
      price: this.i18n.formatMoney(vehicle.purchasePrice, this.asset().currency),
      date: this.i18n.formatDate(vehicle.purchaseDate),
    });
  });

  protected readonly conditionKey = computed((): MessageKey | null => {
    const said = this.asset().vehicle?.boughtNew ?? null;
    return said === null ? null : said ? 'assets.vehicle.boughtNew' : 'assets.vehicle.boughtUsed';
  });

  protected readonly canLookUp = computed(() => this.lookup()?.enabled === true);

  private opened = false;

  constructor() {
    // Arrived from a row's way in (#173): the form, once, for a writer.
    effect(() => {
      const how = this.openWith();
      if (this.opened || !this.canWrite() || (how !== 'edit' && how !== 'estimate')) {
        return;
      }
      this.opened = true;
      untracked(() => {
        this.edit();
        if (how === 'estimate') {
          this.form.controls.estimate.setValue(true);
        }
      });
    });
    // The purchase is required only while an estimate is asked for.
    effect(() => {
      const on = this.estimateOn();
      for (const name of ['purchasePrice', 'purchaseDate', 'yearlyRate'] as const) {
        const control = this.form.controls[name];
        if (on) {
          control.addValidators(Validators.required);
        } else {
          control.removeValidators(Validators.required);
        }
        control.updateValueAndValidity({ emitEvent: false });
      }
      if (on) {
        this.form.controls.purchasePrice.addValidators(aboveZero);
      } else {
        this.form.controls.purchasePrice.removeValidators(aboveZero);
      }
    });
  }

  protected edit(): void {
    this.form.reset(vehicleFormFrom(this.asset()));
    this.failure.set(null);
    this.notice.set(null);
    this.lookedUp.set(false);
    this.editing.set(true);
  }

  protected cancel(): void {
    this.editing.set(false);
    this.failure.set(null);
  }

  protected conditionLabel(condition: Condition): string {
    return this.i18n.t(this.conditionKeys[condition]);
  }

  protected async lookUp(): Promise<void> {
    const vin = this.form.controls.vin.value;
    this.form.controls.vin.markAsTouched();
    if (!isVin(vin) || this.looking()) {
      return;
    }
    this.looking.set(true);
    this.failure.set(null);
    this.lookedUp.set(false);
    try {
      const decoded = await firstValueFrom(this.assets.lookUpVin(vin));
      this.form.patchValue(applyDecoded(this.form.getRawValue(), decoded));
      this.lookedUp.set(true);
    } catch (thrown) {
      this.failure.set(asApiError(thrown));
    } finally {
      this.looking.set(false);
    }
  }

  protected async save(): Promise<void> {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.busy.set(true);
    this.failure.set(null);
    this.notice.set(null);
    try {
      const saved = await firstValueFrom(
        this.assets.updateVehicle(
          this.asset().id,
          buildVehicleRequest(this.asset(), this.form.getRawValue()),
        ),
      );
      this.editing.set(false);
      this.notice.set(this.i18n.t('assets.vehicle.saved'));
      this.saved.emit(saved);
    } catch (thrown) {
      const error = asApiError(thrown);
      this.failure.set(error);
      if (error.status === 400) {
        applyServerFieldErrors(this.form, error);
      }
    } finally {
      this.busy.set(false);
    }
  }
}
