import { MessageKey, MessageParams } from '../../../core/i18n/messages';
import { Account } from '../../accounts/data/account.models';
import { Asset, Sale, SellRequest } from './asset.models';
import { CreateMetalEntryRequest } from './metal-history.models';
import { trimDecimal } from './asset-text';

/**
 * Sell, Add more and Set what you paid (#103, docs/features/assets.md, *Sell and Add more*).
 *
 * Amounts and quantities are strings from the keyboard to the server (ADR-0006): nothing here
 * parses one. **The browser never works out a gain or a balance**: the server's `gain` and
 * `accountId` are what is stated.
 */

export type HoldingMode = 'sell' | 'buy' | 'paid';

/** What the holding dialog hands back, trimmed but otherwise as typed. Empty means "not given". */
export interface HoldingFormValue {
  quantity: string;
  date: string;
  amount: string;
  accountId: string;
}

type Translate = (key: MessageKey, params?: MessageParams) => string;

/** The accounts money can go into or come out of: open, and in the asset's own currency. */
export function accountsFor(accounts: readonly Account[], currency: string): readonly Account[] {
  return accounts.filter((account) => !account.archived && account.currency === currency);
}

export function accountName(accounts: readonly Account[], id: string | null): string | null {
  return id === null ? null : (accounts.find((account) => account.id === id)?.name ?? null);
}

function given(text: string): string | undefined {
  const value = text.trim();
  return value === '' ? undefined : value;
}

/** A metal's weight is sent only when given: absent sells all that is held. */
export function buildSellRequest(asset: Asset, form: HoldingFormValue): SellRequest {
  const quantity = asset.kind === 'PRECIOUS_METAL' ? given(form.quantity) : undefined;
  const account = given(form.accountId);
  return {
    date: form.date,
    amount: form.amount.trim(),
    ...(quantity ? { quantity } : {}),
    ...(account ? { intoAccountId: account } : {}),
  };
}

/** An account without an amount is not sent: the server needs an amount above zero for it. */
export function buildBuyRequest(form: HoldingFormValue): CreateMetalEntryRequest {
  const amount = given(form.amount);
  const account = given(form.accountId);
  return {
    kind: 'BOUGHT',
    date: form.date,
    quantity: form.quantity.trim(),
    ...(amount ? { amount } : {}),
    ...(amount && account ? { fromAccountId: account } : {}),
  };
}

/** True for a figure that is zero: "0", "0.0000", "-0.00". */
export function isZero(amount: string): boolean {
  return /^-?0+(\.0+)?$/.test(amount);
}

/** The figure with its sign removed, for a sentence that says "loss" in words. */
export function magnitude(amount: string): string {
  return amount.startsWith('-') ? amount.slice(1) : amount;
}

/** The gain or loss as a sentence, or null when the cost is not known. Information only. */
export function gainSentence(
  gain: string | null,
  currency: string,
  t: Translate,
  money: (amount: string, currency: string) => string,
): string | null {
  if (gain === null) {
    return null;
  }
  if (isZero(gain)) {
    return t('assets.sell.even');
  }
  const amount = money(magnitude(gain), currency);
  return t(gain.startsWith('-') ? 'assets.sell.loss' : 'assets.sell.gain', { amount });
}

/** The weight of a metal in the asset's own unit: "2 troy oz". */
export function weightText(asset: Asset | null, quantity: string, t: Translate): string {
  return t(asset?.unit === 'GRAM' ? 'assets.entries.qtyGrams' : 'assets.entries.qtyOunces', {
    quantity: trimDecimal(quantity),
  });
}

/**
 * What a sale did, said back: what was sold, for how much, where the money went (or that it went
 * nowhere), and the gain or loss when the server knows the cost.
 */
export function saleSentences(
  asset: Asset,
  sale: Sale,
  account: string | null,
  t: Translate,
  money: (amount: string, currency: string) => string,
): string[] {
  const what = sale.quantity === null ? asset.name : weightText(asset, sale.quantity, t);
  const amount = money(sale.received, sale.currency);
  const sentences = [
    sale.accountId === null
      ? t('assets.sell.done.alone', { what, amount })
      : t('assets.sell.done.into', {
          what,
          amount,
          account: account ?? t('assets.history2.accountUnknown'),
        }),
  ];
  const gain = gainSentence(sale.gain, sale.currency, t, money);
  if (gain !== null) {
    sentences.push(gain);
  }
  return sentences;
}
