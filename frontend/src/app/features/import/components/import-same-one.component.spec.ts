import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { ImportAttention, SameOne } from '../data/import.models';
import { ImportSameOneComponent } from './import-same-one.component';

const item = (sameOffered: boolean): ImportAttention => ({
  row: 4,
  kind: 'SUSPECTED_DUPLICATE',
  date: '2026-11-04',
  amount: '-120.0000',
  payeeName: 'AMEX EPAYMENT',
  code: null,
  column: null,
  text: null,
  resembles: null,
  likelyMatch: {
    transactionId: 't1',
    date: '2026-11-03',
    payeeName: '<b>Amex</b>',
    amount: '-120.0000',
    adoptable: { date: true, payee: false },
    sameOffered,
  },
});

async function render(sameOffered: boolean, answer: SameOne = 'SKIP') {
  TestBed.resetTestingModule();
  await TestBed.inject(I18nService).use('en-US');
  const fixture = TestBed.createComponent(ImportSameOneComponent);
  fixture.componentRef.setInput('item', item(sameOffered));
  fixture.componentRef.setInput('answer', answer);
  fixture.componentRef.setInput('currency', 'USD');
  const answers: SameOne[] = [];
  fixture.componentInstance.answered.subscribe((value) => answers.push(value));
  fixture.detectChanges();
  return { fixture, root: fixture.nativeElement as HTMLElement, answers };
}

const radios = (root: HTMLElement) =>
  Array.from(root.querySelectorAll<HTMLInputElement>('input[type="radio"]'));

describe('ImportSameOneComponent', () => {
  it('shows the recorded row it resembles, and Skip chosen', async () => {
    const { root } = await render(true);
    const text = root.textContent ?? '';
    expect(text).toContain('Nov 3, 2026');
    expect(text).toContain('$120.00');
    // The payee is text, never markup.
    expect(text).toContain('<b>Amex</b>');
    expect(root.querySelector('b')).toBeNull();
    expect(radios(root).map((r) => r.labels?.[0]?.textContent?.trim())).toEqual([
      'Same one',
      'New one',
      'Skip',
    ]);
    expect(radios(root).find((r) => r.checked)?.labels?.[0]?.textContent).toContain('Skip');
  });

  it('reports the answer', async () => {
    const { fixture, root, answers } = await render(true);
    radios(root)[0].click();
    fixture.detectChanges();
    radios(root)[1].click();
    expect(answers).toEqual(['SAME', 'NEW']);
  });

  it('offers only New one and Skip when the row cannot be adopted', async () => {
    const { root } = await render(false);
    expect(radios(root).map((r) => r.labels?.[0]?.textContent?.trim())).toEqual([
      'New one',
      'Skip',
    ]);
    expect(root.textContent).toContain("can't be matched again");
  });

  it('says what Same one does to the date', async () => {
    const { root } = await render(true, 'SAME');
    expect(root.textContent).toContain("takes the statement's date");
  });
});
