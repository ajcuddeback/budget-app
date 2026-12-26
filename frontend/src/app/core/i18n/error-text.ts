import { Pipe, PipeTransform, inject } from '@angular/core';
import { ApiError } from '../api-error';
import { I18nService } from './i18n.service';

/**
 * Turns an {@link ApiError} into a sentence in the user's language.
 *
 * Resolution order: a code-and-reason key (`error.password-unacceptable.too-short`), a code-and-short
 * key when the server said how much a holding would be short by and the caller wrote it with its unit
 * (`error.metal-quantity-negative.short`, #90), then the code (`error.rate-limited`), then a network or generic fallback. An unknown code — a
 * newer server than this client — gets the generic sentence, never the raw code.
 *
 * `values` are the caller's own words for a param it can say better than a bare number: the
 * shortfall with its unit ("2 g") from the page that knows the holding. The short sentence needs that
 * unit, so a caller that does not give `short` keeps the earlier sentence rather than a bare number.
 */
export function errorMessage(
  i18n: I18nService,
  error: ApiError,
  values: Readonly<Record<string, string>> = {},
): string {
  if (error.isNetwork) {
    return i18n.t('error.network');
  }
  const reason = typeof error.params['reason'] === 'string' ? error.params['reason'] : null;
  const candidates: string[] = [];
  if (error.code && reason) {
    candidates.push(`error.${error.code}.${reason}`);
  }
  if (error.code && stringParam(error, 'short') !== '' && values['short']) {
    candidates.push(`error.${error.code}.short`);
  }
  if (error.code) {
    candidates.push(`error.${error.code}`);
    // Bank connection errors keep their words in the `bank.` block (bank-connections.md).
    candidates.push(`bank.error.${error.code}`);
  }
  const key = candidates.find((candidate) => i18n.has(candidate)) ?? 'error.generic';
  return i18n.t(key, {
    minimumLength: numberParam(error, 'minimumLength'),
    maximumBytes: numberParam(error, 'maximumBytes'),
    envelope: stringParam(error, 'envelope'),
    month: i18n.formatMonth(stringParam(error, 'period')),
    date: i18n.formatDate(stringParam(error, 'date')),
    minutes: i18n.duration(error.retryAfterSeconds ?? numberParam(error, 'retryAfterSeconds')),
    // When a limit ends, in the reader's time: bank connections' `retryAt` (rule 15).
    when: i18n.formatDateTime(stringParam(error, 'retryAt')),
    ...values,
  });
}

function numberParam(error: ApiError, name: string): number {
  const value = error.params[name];
  return typeof value === 'number' ? value : 0;
}

function stringParam(error: ApiError, name: string): string {
  const value = error.params[name];
  return typeof value === 'string' ? value : '';
}

@Pipe({ name: 'errorText', pure: false })
export class ErrorTextPipe implements PipeTransform {
  private readonly i18n = inject(I18nService);

  transform(error: ApiError, values?: Readonly<Record<string, string>>): string {
    return errorMessage(this.i18n, error, values);
  }
}
