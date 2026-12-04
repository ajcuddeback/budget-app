import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { ImportCardRule } from '../../import/data/import.models';
import { CardImportRulesComponent } from './card-import-rules.component';

const RULE: ImportCardRule = {
  id: 'r1',
  cardAccountId: 'amex',
  pattern: 'AMEX <i>EPAYMENT</i>',
  createdAt: '2026-11-03T10:00:00Z',
};

async function render(rules: ImportCardRule[], canWrite: boolean) {
  TestBed.resetTestingModule();
  await TestBed.inject(I18nService).use('en-US');
  const fixture = TestBed.createComponent(CardImportRulesComponent);
  fixture.componentRef.setInput('rules', rules);
  fixture.componentRef.setInput('canWrite', canWrite);
  const removed: ImportCardRule[] = [];
  fixture.componentInstance.removed.subscribe((rule) => removed.push(rule));
  fixture.detectChanges();
  return { root: fixture.nativeElement as HTMLElement, removed };
}

describe('CardImportRulesComponent', () => {
  it('lists each rule’s text as text, with Remove naming it', async () => {
    const { root, removed } = await render([RULE], true);
    expect(root.textContent).toContain('AMEX <i>EPAYMENT</i>');
    expect(root.querySelector('i')).toBeNull();
    const button = root.querySelector('button');
    expect(button?.textContent).toContain('Remove');
    expect(button?.textContent).toContain('AMEX');
    button?.click();
    expect(removed).toEqual([RULE]);
  });

  it('offers a viewer no Remove', async () => {
    const { root } = await render([RULE], false);
    expect(root.textContent).toContain('AMEX');
    expect(root.querySelector('button')).toBeNull();
  });

  it('says plainly when there are none', async () => {
    const { root } = await render([], true);
    expect(root.querySelector('[data-testid="card-rules-empty"]')?.textContent).toContain(
      'No import rules yet',
    );
    expect(root.querySelector('button')).toBeNull();
  });
});
