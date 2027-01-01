import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { apiError } from '../../testing/helpers';
import { ErrorTextPipe, errorMessage } from './error-text';
import { I18nService } from './i18n.service';

describe('errorMessage', () => {
  let i18n: I18nService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    i18n = TestBed.inject(I18nService);
  });

  it('words the link rule and the save-up refusals, never the raw code (#212)', () => {
    const spending = apiError(400, 'validation-failed', {
      field: 'transactionId',
      reason: 'link-is-spending',
    });
    expect(errorMessage(i18n, spending)).toBe(
      "That's spending, not money saved. Pick a transfer into savings.",
    );
    for (const [code, params] of [
      ['validation-failed', { reason: 'save-up-schedule' }],
      ['validation-failed', { reason: 'save-up-unavailable' }],
      ['validation-failed', { reason: 'save-up-account' }],
      ['validation-failed', { reason: 'more-than-unclaimed' }],
      ['save-up-schedule', {}],
      ['save-up-pays-a-debt', {}],
      ['save-up-limit', {}],
      ['bill-fund-moved', {}],
      ['bill-paid-from-savings', {}],
    ] as const) {
      const text = errorMessage(i18n, apiError(409, code, params));
      expect(text).not.toBe(i18n.t('error.generic'));
      expect(text.length).toBeLessThanOrEqual(90);
    }
  });

  it('names the date a metal entry would take the holding below zero', () => {
    const text = errorMessage(
      i18n,
      apiError(400, 'metal-quantity-negative', { field: 'quantity', date: '2026-11-15' }),
    );
    expect(text).toContain('less than zero on');
    expect(text).toContain('2026');
    expect(text).not.toContain('metal-quantity-negative');
  });

  it("says how much a holding would be short by when the server names it, in the caller's words (#90)", () => {
    const refused = apiError(400, 'metal-quantity-negative', {
      field: 'quantity',
      date: '2026-11-15',
      short: '2.5',
    });

    expect(errorMessage(i18n, refused, { short: '2.5 g' })).toBe(
      "You'd be 2.5 g short on Nov 15, 2026. Check the dates and weights.",
    );
    // A caller with no unit to give keeps the earlier sentence, never a bare number.
    expect(errorMessage(i18n, refused)).toContain('less than zero on');
  });

  it('keeps the earlier sentence when the server names no shortfall', () => {
    const text = errorMessage(
      i18n,
      apiError(400, 'investment-quantity-negative', { field: 'quantity', date: '2026-01-01' }),
      { short: 'unused' },
    );

    expect(text).toContain('less than zero on');
    expect(text).not.toContain('unused');
  });

  it('renders the sentence for a known code', () => {
    expect(errorMessage(i18n, apiError(401, 'authentication-failed'))).toBe(
      'The email address or password is not right.',
    );
  });

  it('words the two refusals of #61 and never shows their codes', () => {
    const first = errorMessage(i18n, apiError(409, 'terms-first-row-required'));
    expect(first).toContain('The first terms have always applied');
    expect(first).not.toContain('terms-first-row-required');

    const paidOff = errorMessage(i18n, apiError(409, 'debt-paid-off'));
    expect(paidOff).toContain('paid off');
    expect(paidOff).not.toContain('debt-paid-off');
  });

  it.each([
    [400, 'idempotency-key-invalid'],
    [422, 'idempotency-key-reused'],
    [413, 'idempotency-body-too-large'],
  ])('words the retry-safety refusal %i %s and never shows its code (ADR-0063)', (status, code) => {
    const text = errorMessage(i18n, apiError(status, code));

    expect(text).not.toContain(code);
    expect(text).not.toBe(errorMessage(i18n, apiError(status, 'no-such-code-here')));
  });

  it('prefers the more specific code-and-reason sentence, and fills its numbers', () => {
    const error = apiError(400, 'password-unacceptable', {
      reason: 'too-short',
      minimumLength: 12,
    });

    expect(errorMessage(i18n, error)).toBe(
      'That password is too short. Use at least 12 characters.',
    );
  });

  it('says what to do when a card payment split is refused because it paid more since', () => {
    const text = errorMessage(
      i18n,
      apiError(409, 'card-payment-allocated', { reason: 'paid-since' }),
    );
    expect(text).toBe('Undo the later card payment first, then split this one.');
  });

  it('falls back to the plain code when the reason has no sentence of its own', () => {
    const error = apiError(400, 'password-unacceptable', { reason: 'surprising' });

    expect(errorMessage(i18n, error)).toBe('That password cannot be used. Choose a different one.');
  });

  it("says how long to wait, from the server's own figure", () => {
    expect(errorMessage(i18n, apiError(429, 'rate-limited', { retryAfterSeconds: 300 }))).toBe(
      'Too many attempts. Wait 5 minutes and try again.',
    );
  });

  it('names the envelope and the month a transaction could not move to', () => {
    const error = apiError(409, 'envelope-missing-in-month', {
      envelope: 'Groceries',
      period: '2026-11',
    });

    expect(errorMessage(i18n, error)).toBe(
      'Groceries has no envelope in November 2026. Take this out of it first, or add one.',
    );
  });

  it('never shows an unknown code, however it arrives', () => {
    const message = errorMessage(i18n, apiError(418, 'code-from-the-future'));

    expect(message).toBe('Something went wrong on our side. Try again in a moment.');
    expect(message).not.toContain('future');
  });

  it('says the server could not be reached for status 0', () => {
    expect(errorMessage(i18n, apiError(0))).toContain("couldn't be reached");
  });

  it('is available as a pipe', () => {
    const pipe = TestBed.runInInjectionContext(() => new ErrorTextPipe());

    expect(pipe.transform(apiError(403, 'owner-only'))).toBe(
      'Only an owner of the household can do that.',
    );
  });
});
