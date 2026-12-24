import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { HouseholdRole } from '../../../core/auth.models';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import { OWNER, OWNER_MEMBERSHIP, buttonNamed, fakeAuth, settle } from '../../../testing/helpers';
import { AccountsService } from '../../accounts/data/accounts.service';
import { CategoriesService } from '../../categories/data/categories.service';
import { Rule } from '../data/rules.models';
import { RulesService } from '../data/rules.service';
import { RulesPage } from './rules.page';

const page = <T>(content: T[]) => ({
  content,
  page: 0,
  size: Math.max(content.length, 1),
  totalElements: content.length,
  totalPages: 1,
});

const KROGER: Rule = {
  id: 'r1',
  position: 0,
  matchKind: 'CONTAINS',
  matchText: 'KROGER',
  payeeId: null,
  accountId: null,
  accountName: null,
  amountMin: '10.0000',
  amountMax: null,
  categoryId: 'c1',
  categoryName: 'Groceries',
  categoryArchived: false,
  renameTo: 'Kroger',
  lastRun: null,
  version: 0,
};
const BLUE: Rule = { ...KROGER, id: 'r2', position: 1, matchText: 'SQ *BLUE', renameTo: null };

describe('RulesPage', () => {
  const rules = {
    list: vi.fn(),
    create: vi.fn(),
    replace: vi.fn(),
    remove: vi.fn(),
    reorder: vi.fn(),
    previewApply: vi.fn(),
    apply: vi.fn(),
    undo: vi.fn(),
  };

  async function render(role: HouseholdRole = 'OWNER'): Promise<ComponentFixture<RulesPage>> {
    for (const fn of Object.values(rules)) fn.mockReset();
    rules.list.mockReturnValue(of(page([KROGER, BLUE])));
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: AuthService,
          useValue: fakeAuth({
            ...OWNER,
            household: { ...OWNER_MEMBERSHIP, baseCurrency: 'USD', role },
          }),
        },
        { provide: RulesService, useValue: rules },
        { provide: CategoriesService, useValue: { list: () => of(page([])) } },
        { provide: AccountsService, useValue: { list: () => of(page([])) } },
      ],
    });
    await TestBed.inject(I18nService).use('en-US');
    const fixture = TestBed.createComponent(RulesPage);
    await settle(fixture);
    return fixture;
  }

  const root = (fixture: ComponentFixture<RulesPage>): HTMLElement => fixture.nativeElement;

  it('lists the rules in order with what each does', async () => {
    const fixture = await render();
    const items = root(fixture).querySelectorAll('.rule');

    expect(items.length).toBe(2);
    expect(items[0].textContent).toContain('Payee contains');
    expect(items[0].textContent).toContain('KROGER');
    expect(items[0].textContent).toContain('Files under Groceries');
    expect(items[0].textContent).toContain('Kroger');
    expect(items[0].textContent).toContain('$10.00 or more');
  });

  it('moves a rule down by sending the whole new order', async () => {
    const fixture = await render();
    rules.reorder.mockReturnValue(of(page([BLUE, KROGER])));

    buttonNamed(root(fixture).querySelectorAll<HTMLElement>('.rule')[0], /Move down/).click();
    await settle(fixture);

    expect(rules.reorder).toHaveBeenCalledWith(['r2', 'r1']);
    expect(root(fixture).querySelectorAll('.rule')[0].textContent).toContain('SQ *BLUE');
  });

  it('previews Apply to past rows before filing anything, and offers Undo after', async () => {
    const fixture = await render();
    rules.previewApply.mockReturnValue(
      of({
        count: 2,
        more: false,
        limit: 2000,
        rows: [
          {
            id: 't1',
            accountId: 'a1',
            date: '2026-11-20',
            amount: '-10.0000',
            payeeName: 'KROGER #1',
          },
        ],
      }),
    );
    rules.apply.mockReturnValue(of({ id: 'run1', filed: 2, createdAt: '2026-12-24T10:00:00Z' }));

    buttonNamed(
      root(fixture).querySelectorAll<HTMLElement>('.rule')[0],
      /Apply to past rows/,
    ).click();
    await settle(fixture);

    expect(rules.apply).not.toHaveBeenCalled();
    expect(root(fixture).textContent).toContain('KROGER #1');

    buttonNamed(root(fixture), /File them/).click();
    await settle(fixture);

    expect(rules.apply).toHaveBeenCalledWith('r1');
    expect(root(fixture).textContent).toContain('Past rows filed: 2.');
    expect(buttonNamed(root(fixture), /Undo/)).toBeTruthy();
  });

  it('shows a viewer the rules and no buttons', async () => {
    const fixture = await render('VIEWER');

    expect(root(fixture).querySelectorAll('.rule').length).toBe(2);
    expect(root(fixture).querySelector('.rule-actions')).toBeNull();
    expect(root(fixture).textContent).not.toContain('Add a rule');
  });
});
