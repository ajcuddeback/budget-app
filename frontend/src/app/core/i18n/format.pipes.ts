import { Pipe, PipeTransform, inject } from '@angular/core';
import { I18nService } from './i18n.service';

/**
 * Locale-aware formatting through `Intl`, never by hand (ADR-0023). All impure for the same
 * reason as the translate pipe: the active locale is a signal read at transform time.
 */
@Pipe({ name: 'dateTime', pure: false })
export class DateTimePipe implements PipeTransform {
  private readonly i18n = inject(I18nService);

  transform(iso: string | null | undefined): string {
    return this.i18n.formatDateTime(iso);
  }
}

@Pipe({ name: 'dateOnly', pure: false })
export class DateOnlyPipe implements PipeTransform {
  private readonly i18n = inject(I18nService);

  transform(iso: string | null | undefined): string {
    return this.i18n.formatDate(iso);
  }
}

/**
 * `{{ account.balance | money: account.currency }}` — an amount in its own currency.
 *
 * The amount stays the string the API sent all the way into `Intl` (ADR-0006). There is no
 * numeric overload on purpose: a `number` here would mean somebody had already parsed money.
 */
@Pipe({ name: 'money', pure: false })
export class MoneyPipe implements PipeTransform {
  private readonly i18n = inject(I18nService);

  /**
   * @param exact show up to four places when the figure has them, so a remainder of `0.0001` is
   *     never shown as a zero that it is not (the split editor's "Left to split")
   */
  transform(amount: string | null | undefined, currency: string, exact = false): string {
    return this.i18n.formatMoney(amount, currency, exact);
  }
}

/**
 * `{{ transfer.impliedRate | rate }}` — a derived rate, never money.
 *
 * Deliberately not the `money` pipe: a rate has no currency, and formatting one as currency would
 * dress a division up as a figure somebody could spend. See `I18nService.formatRate`.
 */
@Pipe({ name: 'rate', pure: false })
export class RatePipe implements PipeTransform {
  private readonly i18n = inject(I18nService);

  transform(rate: string | null | undefined): string {
    return this.i18n.formatRate(rate);
  }
}

/** `{{ 8 | monthName }}` — "August". For a month picker, which has no year to show. */
@Pipe({ name: 'monthName', pure: false })
export class MonthNamePipe implements PipeTransform {
  private readonly i18n = inject(I18nService);

  transform(month: number): string {
    return this.i18n.formatMonthName(month);
  }
}

/**
 * `{{ '2027-11' | period }}` — "November 2027". A month label is not a date, so it never gains a
 * day it does not have; anything that is not a period renders as nothing rather than as itself.
 */
@Pipe({ name: 'period', pure: false })
export class PeriodPipe implements PipeTransform {
  private readonly i18n = inject(I18nService);

  transform(period: string | null | undefined): string {
    return this.i18n.formatMonth(period);
  }
}

/** `{{ 3 | weekdayName }}` — "Wednesday", from the ISO weekday number, Monday first. */
@Pipe({ name: 'weekdayName', pure: false })
export class WeekdayNamePipe implements PipeTransform {
  private readonly i18n = inject(I18nService);

  transform(isoDay: number): string {
    return this.i18n.formatWeekday(isoDay);
  }
}

@Pipe({ name: 'currencyName', pure: false })
export class CurrencyNamePipe implements PipeTransform {
  private readonly i18n = inject(I18nService);

  transform(code: string): string {
    return this.i18n.currencyName(code);
  }
}

@Pipe({ name: 'localeName', pure: false })
export class LocaleNamePipe implements PipeTransform {
  private readonly i18n = inject(I18nService);

  transform(tag: string): string {
    return this.i18n.localeName(tag);
  }
}

/** `{{ table.sizeBytes | bytes }}` — "18.9 MB". Storage, never money. */
@Pipe({ name: 'bytes', pure: false })
export class BytesPipe implements PipeTransform {
  private readonly i18n = inject(I18nService);

  transform(bytes: number | null | undefined): string {
    return this.i18n.formatBytes(bytes);
  }
}

/** `{{ rows | count }}` — "1,284". */
@Pipe({ name: 'count', pure: false })
export class CountPipe implements PipeTransform {
  private readonly i18n = inject(I18nService);

  transform(count: number | null | undefined): string {
    return this.i18n.formatCount(count);
  }
}

/** `{{ seconds | span }}` — "2 days". The largest whole unit, rounded down. */
@Pipe({ name: 'span', pure: false })
export class SpanPipe implements PipeTransform {
  private readonly i18n = inject(I18nService);

  transform(seconds: number | null | undefined): string {
    return this.i18n.formatSpan(seconds);
  }
}
