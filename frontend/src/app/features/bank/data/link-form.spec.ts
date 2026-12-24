import { describe, expect, it } from 'vitest';
import { ProviderAccount } from './bank.models';
import { choiceFor, enableFor, linkForm } from './link-form';

const BROKERAGE: ProviderAccount = {
  accountKey: 'a'.repeat(64),
  bankName: 'Broker',
  name: 'Brokerage 1234',
  lastFour: '1234',
  currency: 'USD',
  balance: '12000.5000',
  balanceAsOf: '2026-08-19T20:00:00Z',
  linkId: null,
  linkedAccountId: null,
  syncFrom: null,
  suggestedAccountId: null,
  syncedElsewhere: 0,
  createdAccount: false,
};

describe('Track as an investment (#99)', () => {
  it('sends a new investment named as typed, or an existing one by id', () => {
    const form = linkForm(BROKERAGE);
    form.controls.action.setValue('INVEST');
    enableFor(form);

    expect(choiceFor(BROKERAGE, form, false)).toEqual({
      accountKey: BROKERAGE.accountKey,
      action: 'INVEST',
      name: 'Brokerage 1234',
    });

    form.controls.assetId.setValue('ast-0005');
    enableFor(form);
    expect(form.controls.investName.enabled).toBe(false);
    expect(choiceFor(BROKERAGE, form, false)).toEqual({
      accountKey: BROKERAGE.accountKey,
      action: 'INVEST',
      assetId: 'ast-0005',
    });
  });

  it('starts an account already tracked on its investment, and sends nothing when kept', () => {
    const tracked = { ...BROKERAGE, investmentLinkId: 'inv-1', linkedAssetId: 'ast-0005' };
    const form = linkForm(tracked);

    expect(form.controls.action.value).toBe('INVEST');
    expect(form.controls.assetId.value).toBe('ast-0005');
    expect(choiceFor(tracked, form, false)).toBeNull();

    form.controls.action.setValue('SKIP');
    expect(choiceFor(tracked, form, false)).toEqual({
      accountKey: BROKERAGE.accountKey,
      action: 'SKIP',
    });
  });

  it('asks a name only of a new investment', () => {
    const form = linkForm(BROKERAGE);
    form.controls.action.setValue('INVEST');
    form.controls.investName.setValue('');
    enableFor(form);

    expect(form.invalid).toBe(true);
    form.controls.assetId.setValue('ast-0005');
    enableFor(form);
    expect(form.controls.investName.disabled).toBe(true);
  });
});
