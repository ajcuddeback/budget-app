import { FormControl, FormGroup, ValidatorFn, Validators } from '@angular/forms';
import { amount, lastFourDigits } from '../../../shared/forms/validators';
import { LinkChoice, ProviderAccount } from './bank.models';

export type LinkAction = 'LINK' | 'CREATE' | 'INVEST' | 'SKIP';

export type LinkForm = FormGroup<{
  action: FormControl<LinkAction>;
  accountId: FormControl<string>;
  syncFrom: FormControl<string>;
  move: FormControl<boolean>;
  name: FormControl<string>;
  type: FormControl<string>;
  lastFour: FormControl<string>;
  openingBalance: FormControl<string>;
  /** Track as an investment (#99): the investment, or `''` for a new one named below. */
  assetId: FormControl<string>;
  investName: FormControl<string>;
}>;

function text(value: string, validators: ValidatorFn[] = []): FormControl<string> {
  return new FormControl(value, { nonNullable: true, validators });
}

/** `"1234.5000"` as a person writes it: two places, unless the rest means something. */
export function plainAmount(value: string | null): string {
  return (value ?? '').replace(/(\.\d\d\d*?)0+$/, '$1');
}

/** A bank account's starting choice: what it has now, else "Don't sync" (rule 6). */
export function linkForm(account: ProviderAccount): LinkForm {
  const linked = account.linkedAccountId;
  const tracked = account.linkedAssetId ?? null;
  return new FormGroup({
    action: new FormControl<LinkAction>(linked ? 'LINK' : tracked ? 'INVEST' : 'SKIP', {
      nonNullable: true,
    }),
    accountId: text(linked ?? account.suggestedAccountId ?? '', [Validators.required]),
    syncFrom: text(account.syncFrom ?? ''),
    move: new FormControl(false, { nonNullable: true }),
    name: text(account.name.slice(0, 80), [Validators.required, Validators.maxLength(80)]),
    type: text('', [Validators.required]),
    lastFour: text(account.lastFour ?? '', [lastFourDigits]),
    openingBalance: text(plainAmount(account.balance), [Validators.required, amount]),
    assetId: text(tracked ?? ''),
    investName: text(account.name.slice(0, 60), [Validators.required, Validators.maxLength(60)]),
  });
}

/** Only the fields the chosen action uses are validated. */
export function enableFor(form: LinkForm): void {
  const action = form.controls.action.value;
  const quiet = { emitEvent: false };
  for (const name of ['accountId', 'syncFrom', 'move'] as const) {
    if (action === 'LINK') form.controls[name].enable(quiet);
    else form.controls[name].disable(quiet);
  }
  for (const name of ['name', 'type', 'lastFour', 'openingBalance'] as const) {
    if (action === 'CREATE') form.controls[name].enable(quiet);
    else form.controls[name].disable(quiet);
  }
  if (action === 'INVEST') form.controls.assetId.enable(quiet);
  else form.controls.assetId.disable(quiet);
  // A new investment needs a name; an existing one has its own.
  if (action === 'INVEST' && form.controls.assetId.value === '') {
    form.controls.investName.enable(quiet);
  } else {
    form.controls.investName.disable(quiet);
  }
}

/**
 * What to send for one bank account, or `null` when nothing about it changes. A save only changes
 * the accounts it names, so an untouched card is left out.
 */
export function choiceFor(
  account: ProviderAccount,
  form: LinkForm,
  createdLink: boolean,
): LinkChoice | null {
  const value = form.getRawValue();
  const accountKey = account.accountKey;
  switch (value.action) {
    case 'SKIP':
      return account.linkId || account.investmentLinkId ? { accountKey, action: 'SKIP' } : null;
    case 'INVEST': {
      if (account.investmentLinkId && value.assetId === account.linkedAssetId) {
        return null;
      }
      return value.assetId
        ? { accountKey, action: 'INVEST', assetId: value.assetId }
        : { accountKey, action: 'INVEST', name: value.investName.trim() };
    }
    case 'CREATE':
      return {
        accountKey,
        action: 'CREATE',
        name: value.name.trim(),
        type: value.type,
        ...(value.lastFour ? { lastFour: value.lastFour } : {}),
        openingBalance: value.openingBalance.trim(),
      };
    case 'LINK': {
      const same = account.linkId !== null && value.accountId === account.linkedAccountId;
      const dateKept = !value.syncFrom || value.syncFrom === (account.syncFrom ?? '');
      if (same && (createdLink || dateKept)) {
        return null;
      }
      return {
        accountKey,
        action: 'LINK',
        accountId: value.accountId,
        ...(value.syncFrom ? { syncFrom: value.syncFrom } : {}),
        ...(!same && value.move ? { moveSyncedRows: true } : {}),
      };
    }
  }
}
