import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { map } from 'rxjs';
import { ApiError } from '../../../core/api-error';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { trimAmount } from '../../../core/money';
import { currentDate } from '../../../core/period';
import { CurrencyFieldComponent } from '../../../shared/components/currency-field.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import {
  aboveZero,
  applyServerFieldErrors,
  positiveAmount,
} from '../../../shared/forms/validators';
import { Account } from '../../accounts/data/account.models';
import { Debt } from '../../debt/data/debt.models';
import {
  ASSET_KINDS,
  Asset,
  AssetKind,
  AssetValuation,
  HousePriceArea,
  HousePriceIndex,
  HousePricePlace,
  MASS_UNITS,
  METALS,
  MassUnit,
  Metal,
} from '../data/asset.models';
import { accountsFor } from '../data/asset-sale';
import { AssetFormValue, KIND_KEY, METAL_KEY, UNIT_KEY, trimDecimal } from '../data/asset-text';

/** Mirrors `AssetRequests`; the server is the check, this is the early word. */
const AMOUNT = /^\d{1,15}(\.\d{1,4})?$/;
const QUANTITY = /^\d{1,9}(\.\d{1,6})?$/;
const PURITY = /^(0(\.\d{1,4})?|1(\.0{1,4})?)$/;
const NOT_BLANK = /\S/u;

/**
 * Add an asset, or edit one.
 *
 * - **The kind is chosen once.** A metal holding asks for its metal, weight, unit and purity; the
 *   other kinds never see those fields.
 * - **A live price is offered only for a metal**, and only while the administrator has live prices
 *   switched on; otherwise the field says why. A live holding is in USD, so no currency is asked.
 * - **The secured debt is picked from a list**, never guessed from a name or a type.
 * - **A home may follow the house price index** for a state or a metro area (#150), from the value
 *   and date above; typing a new value stops it until it is ticked again.
 * - **A car's details** (VIN, price paid, estimate) are on its own page; editing one links there
 *   (#173).
 */
@Component({
  selector: 'app-asset-dialog',
  imports: [
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
    CurrencyFieldComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './asset-dialog.component.html',
  styles: `
    .metal-weight {
      align-items: flex-start;
    }

    .metal-weight > .field {
      flex: 1 1 10rem;
    }

    fieldset.field {
      border: 0;
      margin: 0;
      padding: 0;
      gap: var(--space-2);
    }

    .checkbox input[type='radio'] {
      inline-size: 1.25rem;
      block-size: 1.25rem;
      margin: 0;
      accent-color: var(--color-primary);
    }
  `,
})
export class AssetDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  /** The asset being edited, or `null` to add one. */
  readonly asset = input<Asset | null>(null);
  readonly debts = input.required<readonly Debt[]>();
  /** Debts other assets already secure; not offered, since a debt secures one asset. */
  readonly takenDebtIds = input<readonly string[]>([]);
  readonly baseCurrency = input.required<string>();
  /** The household's accounts, for a new metal holding's *From* (#103). */
  readonly accounts = input<readonly Account[]>([]);
  readonly livePricesEnabled = input(false);
  /** The house price index, when the server has it switched on (#150); `null` otherwise. */
  readonly houseIndex = input<HousePriceIndex | null>(null);
  /** Opened from a home's "Follow house prices in your area": the box starts ticked (#173). */
  readonly startFollowing = input(false);
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly submitted = output<AssetFormValue>();
  readonly closed = output<void>();

  protected readonly kinds = ASSET_KINDS;
  protected readonly metals = METALS;
  protected readonly units = MASS_UNITS;
  protected readonly kindKey = KIND_KEY;
  protected readonly metalKey = METAL_KEY;
  protected readonly unitKey = UNIT_KEY;

  readonly form = this.fb.group({
    name: ['', [Validators.required, Validators.maxLength(60), Validators.pattern(NOT_BLANK)]],
    kind: this.fb.control<AssetKind>('PROPERTY'),
    valuation: this.fb.control<AssetValuation>('MANUAL'),
    value: ['', [Validators.pattern(AMOUNT)]],
    valueAsOf: [''],
    currency: [''],
    metal: this.fb.control<Metal | ''>(''),
    quantity: ['', [Validators.pattern(QUANTITY)]],
    unit: this.fb.control<MassUnit>('TROY_OUNCE'),
    purity: ['', [Validators.pattern(PURITY)]],
    debtId: [''],
    note: ['', [Validators.maxLength(500)]],
    paid: ['', [positiveAmount]],
    paidFrom: [''],
    followIndex: [false],
    indexArea: this.fb.control<HousePriceArea>('STATE'),
    indexPlaceId: [''],
  });

  /** The raw value: the kind control is disabled while editing, and still decides the fields. */
  private readonly formValue = toSignal(
    this.form.valueChanges.pipe(map(() => this.form.getRawValue())),
    { initialValue: this.form.getRawValue() },
  );

  protected readonly adding = computed(() => this.asset() === null);
  protected readonly isMetal = computed(() => this.formValue().kind === 'PRECIOUS_METAL');
  protected readonly isInvestment = computed(() => this.formValue().kind === 'INVESTMENT');
  /** A bank values a linked investment: it cannot follow its holdings (rule 32a). */
  protected readonly bankValued = computed(() => this.asset()?.bankLinked === true);
  protected readonly isManual = computed(
    () => (!this.isMetal() && !this.isInvestment()) || this.formValue().valuation === 'MANUAL',
  );
  /** A holding already live keeps the choice even when prices are switched off since. */
  protected readonly liveOffered = computed(
    () => this.livePricesEnabled() || this.asset()?.valuation === 'LIVE_PRICE',
  );

  /** A live holding is in USD; a typed one in the chosen currency, else the household's. */
  protected readonly metalCurrency = computed(() => {
    const value = this.formValue();
    return value.valuation === 'LIVE_PRICE' ? 'USD' : value.currency.trim() || this.baseCurrency();
  });
  protected readonly paidAccounts = computed(() =>
    accountsFor(this.accounts(), this.metalCurrency().toUpperCase()),
  );
  protected readonly paidFromChosen = computed(() => this.formValue().paidFrom !== '');

  /**
   * A home may follow the house price index while the server has it on; a home already following
   * keeps the choice, so it can be stopped, whatever the switch says. Editing only: a new home
   * has no typed value on record yet.
   */
  protected readonly indexOffered = computed(
    () =>
      !this.adding() &&
      this.formValue().kind === 'PROPERTY' &&
      (this.houseIndex()?.enabled === true || this.asset()?.estimate === 'HOUSE_PRICE_INDEX'),
  );
  protected readonly following = computed(() => this.formValue().followIndex);
  /** The car whose details page Edit links to (#173); null for anything else, or a sold car. */
  protected readonly carDetails = computed(() => {
    const asset = this.asset();
    return asset?.kind === 'VEHICLE' && asset.vehicle && !asset.sold ? asset.id : null;
  });
  protected readonly indexLoaded = computed(() => {
    const index = this.houseIndex();
    return index !== null && index.states.length + index.metros.length > 0;
  });
  /** The chosen area's places, with the home's own kept even if the index no longer lists it. */
  protected readonly places = computed<readonly HousePricePlace[]>(() => {
    const index = this.houseIndex();
    const area = this.formValue().indexArea;
    const listed = index === null ? [] : area === 'STATE' ? index.states : index.metros;
    const own = this.asset()?.homeIndex;
    if (own && own.area === area && !listed.some((place) => place.placeId === own.placeId)) {
      return [{ placeId: own.placeId, name: own.placeName ?? own.placeId }, ...listed];
    }
    return listed;
  });

  protected readonly choosableDebts = computed(() => {
    const own = this.asset()?.debtId ?? null;
    const taken = new Set(this.takenDebtIds());
    return this.debts().filter(
      (debt) => debt.id === own || (!debt.archived && !taken.has(debt.id)),
    );
  });

  protected readonly submitLabel = computed<MessageKey>(() =>
    this.busy() ? 'common.saving' : this.adding() ? 'assets.add' : 'common.save',
  );

  constructor() {
    effect(() => {
      const asset = this.asset();
      const follow = this.startFollowing();
      untracked(() => {
        this.fill(asset);
        if (follow && asset?.kind === 'PROPERTY') {
          this.form.controls.followIndex.setValue(true);
        }
      });
    });
    // A new investment starts valued from its holdings; any other kind never is.
    // A typed value stops the estimate (#63): the box clears to say so, and ticking it again
    // follows on from the value just typed.
    this.form.controls.value.valueChanges.pipe(takeUntilDestroyed()).subscribe((value) => {
      const asset = this.asset();
      const original =
        asset?.value === null || asset?.value === undefined ? '' : trimAmount(asset.value);
      if (asset?.estimate === 'HOUSE_PRICE_INDEX' && trimAmount(value.trim()) !== original) {
        this.form.controls.followIndex.setValue(false, { emitEvent: false });
        this.form.updateValueAndValidity();
      }
    });
    this.form.controls.indexArea.valueChanges.pipe(takeUntilDestroyed()).subscribe(() => {
      this.form.controls.indexPlaceId.setValue('');
    });
    this.form.controls.kind.valueChanges.pipe(takeUntilDestroyed()).subscribe((kind) => {
      if (!this.adding()) {
        return;
      }
      const valuation = this.form.controls.valuation;
      if (kind === 'INVESTMENT' && valuation.value !== 'HOLDINGS') {
        valuation.setValue('HOLDINGS');
      } else if (kind !== 'INVESTMENT' && valuation.value === 'HOLDINGS') {
        valuation.setValue('MANUAL');
      }
    });
    effect(() => {
      const failure = this.error();
      if (failure) {
        applyServerFieldErrors(this.form, failure);
      }
    });
  }

  private fill(asset: Asset | null): void {
    this.form.reset(
      asset === null
        ? {
            name: '',
            kind: 'PROPERTY',
            valuation: 'MANUAL',
            value: '',
            valueAsOf: currentDate(),
            currency: '',
            metal: '',
            quantity: '',
            unit: 'TROY_OUNCE',
            purity: '',
            debtId: '',
            note: '',
            paid: '',
            paidFrom: '',
            followIndex: false,
            indexArea: 'STATE',
            indexPlaceId: '',
          }
        : {
            name: asset.name,
            kind: asset.kind,
            valuation: asset.valuation,
            value:
              asset.value !== null && asset.valuation === 'MANUAL' ? trimAmount(asset.value) : '',
            valueAsOf: asset.valueAsOf ?? currentDate(),
            currency: asset.currency,
            metal: asset.metal ?? '',
            quantity: asset.quantity === null ? '' : trimDecimal(asset.quantity),
            unit: asset.unit ?? 'TROY_OUNCE',
            purity: asset.purity === null ? '' : trimDecimal(asset.purity),
            debtId: asset.debtId ?? '',
            note: asset.note ?? '',
            paid: '',
            paidFrom: '',
            followIndex: asset.estimate === 'HOUSE_PRICE_INDEX',
            indexArea: asset.homeIndex?.area ?? 'STATE',
            indexPlaceId: asset.homeIndex?.placeId ?? '',
          },
    );
    if (asset !== null) {
      this.form.controls.kind.disable();
    } else {
      this.form.controls.kind.enable();
    }
  }

  protected submit(): void {
    if (this.busy()) {
      return;
    }
    const value = this.form.getRawValue();
    const missing = this.missingFields(value);
    for (const field of missing) {
      this.form.controls[field].setErrors({ required: true });
      this.form.controls[field].markAsTouched();
    }
    if (this.form.invalid || missing.length > 0) {
      this.form.markAllAsTouched();
      return;
    }
    this.submitted.emit(value);
  }

  /** What the chosen kind and valuation require, which a static validator cannot know. */
  private missingFields(value: AssetFormValue): (keyof AssetFormValue)[] {
    const missing: (keyof AssetFormValue)[] = [];
    if (this.isManual() && value.value.trim() === '') {
      missing.push('value');
    }
    if (this.isManual() && value.valueAsOf === '') {
      missing.push('valueAsOf');
    }
    if (
      this.indexOffered() &&
      this.indexLoaded() &&
      value.followIndex &&
      value.indexPlaceId === ''
    ) {
      missing.push('indexPlaceId');
    }
    if (value.kind === 'PRECIOUS_METAL') {
      if (value.metal === '') {
        missing.push('metal');
      }
      if (value.quantity.trim() === '') {
        missing.push('quantity');
      }
      if (value.purity.trim() === '') {
        missing.push('purity');
      }
      // Money that leaves an account needs an amount above zero to record.
      if (this.adding() && value.paidFrom !== '') {
        if (value.paid.trim() === '') {
          missing.push('paid');
        } else if (aboveZero(this.form.controls.paid) !== null) {
          this.form.controls.paid.setErrors({ positiveAmount: true });
          this.form.controls.paid.markAsTouched();
        }
      }
    }
    return missing;
  }
}
