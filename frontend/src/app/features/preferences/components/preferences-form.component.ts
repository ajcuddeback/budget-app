import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
} from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Membership } from '../../../core/auth.models';
import { CurrencyNamePipe, LocaleNamePipe } from '../../../core/i18n/format.pipes';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ThemeChoice } from '../../../core/theme.service';
import { currencyCodes } from '../../../shared/currencies';
import { OwnPreferences } from '../../household/data/household.models';
import { LOCALE_CHOICES } from '../data/locales';

/**
 * Look and language: the theme, which lives on this device, and a member's own display currency
 * and language. Those two change what *they* see and never what is recorded (ADR-0022, ADR-0023):
 * two people in one household can read the same data in two currencies and two languages.
 *
 * Each choice is sent as soon as it is made, both fields together. An empty choice means "follow
 * the default" and is sent as `null`.
 */
@Component({
  selector: 'app-preferences-form',
  imports: [ReactiveFormsModule, TranslatePipe, LocaleNamePipe, CurrencyNamePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './preferences-form.component.html',
})
export class PreferencesFormComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly membership = input.required<Membership>();
  readonly theme = input.required<ThemeChoice>();
  readonly busy = input(false);
  readonly saved = output<OwnPreferences>();
  readonly themeChosen = output<ThemeChoice>();

  readonly form = this.fb.group({
    displayCurrency: ['', [Validators.pattern(/^([A-Za-z]{3})?$/)]],
    locale: ['', [Validators.maxLength(35)]],
  });

  protected readonly themeOptions: readonly { value: ThemeChoice; label: MessageKey }[] = [
    { value: 'light', label: 'preferences.theme.light' },
    { value: 'dark', label: 'preferences.theme.dark' },
    { value: 'system', label: 'preferences.theme.system' },
  ];

  protected readonly locales = computed(() => {
    const current = this.membership().locale;
    return current && !LOCALE_CHOICES.includes(current)
      ? [current, ...LOCALE_CHOICES]
      : LOCALE_CHOICES;
  });

  /** The list, with the saved currency kept in it even if `Intl` does not know the code. */
  protected readonly currencies = computed(() => {
    const known = currencyCodes();
    const current = this.membership().displayCurrency;
    return current && !known.includes(current) ? [current, ...known] : known;
  });

  constructor() {
    effect(() => {
      const { displayCurrency, locale } = this.membership();
      // Once a choice is made here, the screen shows it: it is what was sent, and a later save
      // still on its way must not snap it back to an earlier one.
      if (!this.form.dirty) {
        this.form.reset({ displayCurrency: displayCurrency ?? '', locale: locale ?? '' });
      }
    });
  }

  protected submit(): void {
    if (this.form.invalid) {
      return;
    }
    const { displayCurrency, locale } = this.form.getRawValue();
    this.saved.emit({
      displayCurrency: displayCurrency ? displayCurrency.toUpperCase() : null,
      locale: locale || null,
    });
  }
}
