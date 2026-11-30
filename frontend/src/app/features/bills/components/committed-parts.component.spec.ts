import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { CommittedBreakdown } from '../data/bills.models';
import { CommittedPartsComponent } from './committed-parts.component';

const BREAKDOWN: CommittedBreakdown = {
  bills: {
    amount: '900.0000',
    items: [{ id: 'bil-1', name: 'Rent', amount: '900.0000' }],
    notCounted: [{ id: 'bil-2', name: 'Insurance', reason: 'NOTHING_THIS_MONTH' }],
  },
  envelopes: { amount: '0.0000', items: [], notCounted: [] },
  debtPayments: {
    amount: '527.0000',
    items: [
      {
        id: 'deb-1',
        name: 'Car loan',
        amount: '342.0000',
        billId: 'bil-3',
        billName: 'Car payment',
      },
      { id: 'deb-2', name: 'Visa', amount: '185.0000', billId: null, billName: null },
    ],
    notCounted: [],
  },
  goals: {
    amount: '0.0000',
    items: [],
    notCounted: [
      { id: 'gol-1', name: 'Lisbon', reason: 'OTHER_CURRENCY' },
      { id: 'gol-2', name: 'Old car', reason: 'ARCHIVED' },
      { id: 'gol-3', name: 'Sofa', reason: 'SOMETHING_NEWER' },
    ],
  },
};

async function render(): Promise<{ root: HTMLElement; detect: () => void }> {
  TestBed.resetTestingModule();
  TestBed.configureTestingModule({ providers: [provideRouter([])] });
  await TestBed.inject(I18nService).use('en-US');
  const fixture = TestBed.createComponent(CommittedPartsComponent);
  fixture.componentRef.setInput('breakdown', BREAKDOWN);
  fixture.componentRef.setInput('currency', 'USD');
  fixture.detectChanges();
  return { root: fixture.nativeElement as HTMLElement, detect: () => fixture.detectChanges() };
}

function toggle(root: HTMLElement, name: string): HTMLButtonElement {
  const button = Array.from(root.querySelectorAll('button')).find((one) =>
    one.textContent?.includes(name),
  );
  if (!button) throw new Error(`no part named ${name}`);
  return button;
}

describe('CommittedPartsComponent', () => {
  it('lists the four parts with the server amounts, closed', async () => {
    const { root } = await render();

    const parts = Array.from(root.querySelectorAll('.part-toggle')).map((one) =>
      one.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(parts).toEqual([
      '▸ Bills $900.00',
      '▸ Envelopes $0.00',
      '▸ Debt payments $527.00',
      '▸ Goals $0.00',
    ]);
    expect(toggle(root, 'Bills').getAttribute('aria-expanded')).toBe('false');
  });

  it('opens a part to the items it adds up, a debt paid by its bill named with it', async () => {
    const { root, detect } = await render();

    toggle(root, 'Debt payments').click();
    detect();

    const detail = root.querySelector('#committed-debtPayments');
    expect(toggle(root, 'Debt payments').getAttribute('aria-expanded')).toBe('true');
    expect(detail?.textContent).toContain('Car loan · paid by Car payment');
    expect(detail?.textContent).toContain('Visa');
  });

  it('says why a zero part counts nothing, each item linked to where it is changed', async () => {
    const { root } = await render();

    const why = Array.from(root.querySelectorAll('.why'));
    // Envelopes is zero with nothing behind it, so only Goals explains itself.
    expect(why).toHaveLength(1);
    const text = why[0].textContent?.replace(/\s+/g, ' ');
    expect(text).toContain('Nothing counts here this month:');
    expect(text).toContain('Lisbon in another currency');
    expect(text).toContain('Old car archived');
    const links = Array.from(why[0].querySelectorAll('a')).map((a) => a.getAttribute('href'));
    expect(links).toEqual(['/goals/gol-1', '/goals/gol-2', '/goals/gol-3']);
  });

  it('lists what a non-zero part leaves out only when it is opened', async () => {
    const { root, detect } = await render();
    expect(root.textContent).not.toContain('Insurance');

    toggle(root, 'Bills').click();
    detect();

    const detail = root.querySelector('#committed-bills');
    expect(detail?.textContent).toContain('Not counted this month:');
    expect(detail?.querySelector('a')?.getAttribute('href')).toBe('/bills#bill-bil-2');
  });
});
