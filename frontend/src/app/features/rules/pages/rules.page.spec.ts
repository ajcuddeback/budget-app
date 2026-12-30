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
import { BankPairsService } from '../../bank/data/bank-pairs.service';
import { StatementNamesService } from '../../bills/data/statement-names';
import { BankRowRule, BillRule, Rule, RulesOverview } from '../data/rules.models';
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

const VOLTA: BillRule = {
  id: 'n1',
  billId: 'b1',
  billName: 'VOLTA',
  billActive: true,
  matchKind: 'CONTAINS',
  matchText: 'VOLTA PIONEER',
  accountId: 'a1',
  accountName: 'Checking',
  amountFrom: '60.0000',
  amountTo: '80.0000',
  currency: 'USD',
  debtName: null,
  paysACard: false,
  remembered: false,
  recent: { count: 0, latest: null },
};
const CAR: BillRule = {
  ...VOLTA,
  id: 'n2',
  billId: 'b2',
  billName: 'Car loan',
  matchKind: 'STARTS_WITH',
  matchText: 'HONDA FIN',
  accountId: null,
  accountName: null,
  amountFrom: '300.0000',
  amountTo: '300.0000',
  debtName: 'Honda',
  remembered: true,
};
const OUTSIDE: BankRowRule = {
  transactionId: 't9',
  answer: 'OUTSIDE',
  date: '2026-12-03',
  amount: '-500.0000',
  currency: 'USD',
  payeeName: 'PAYMENT THANK YOU',
  accountName: 'Visa',
};

const overviewOf = (
  rules: Rule[],
  bills: BillRule[] = [],
  bankRows: BankRowRule[] = [],
): RulesOverview => ({
  recentDays: 90,
  categorise: rules.map((rule, index) => ({
    rule,
    recent:
      index === 0
        ? {
            count: 3,
            latest: {
              date: '2026-12-02',
              amount: '-54.2000',
              currency: 'USD',
              payeeName: 'Kroger',
            },
          }
        : { count: 0, latest: null },
  })),
  bills,
  bankRows,
  bankRowsMore: 0,
});

describe('RulesPage', () => {
  const rules = {
    overview: vi.fn(),
    create: vi.fn(),
    replace: vi.fn(),
    remove: vi.fn(),
    reorder: vi.fn(),
    previewApply: vi.fn(),
    apply: vi.fn(),
    undo: vi.fn(),
  };

  const statementNames = { list: vi.fn(), replace: vi.fn(), editOne: vi.fn(), removeOne: vi.fn() };
  const bankPairs = { forget: vi.fn() };

  async function render(
    role: HouseholdRole = 'OWNER',
    overview: RulesOverview = overviewOf([KROGER, BLUE]),
  ): Promise<ComponentFixture<RulesPage>> {
    for (const fn of [
      ...Object.values(rules),
      ...Object.values(statementNames),
      ...Object.values(bankPairs),
    ]) {
      fn.mockReset();
    }
    rules.overview.mockReturnValue(of(overview));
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
        { provide: StatementNamesService, useValue: statementNames },
        { provide: BankPairsService, useValue: bankPairs },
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
    expect(items[0].textContent).toContain('Matched 3 rows in 90 days. Latest: Kroger, -$54.20');
    expect(items[1].textContent).toContain('Nothing matched in the last 90 days.');
    expect(root(fixture).textContent).toContain('Give it a category');
    expect(root(fixture).textContent).not.toContain('It pays a bill');
    expect(root(fixture).textContent).not.toContain('Bank rows');
  });

  it('shows Edit on each category rule and keeps the rest behind More actions', async () => {
    const fixture = await render();
    const first = root(fixture).querySelectorAll<HTMLElement>('.rule')[0];
    const actions = first.querySelector<HTMLElement>('.rule-actions')!;
    const more = actions.querySelector<HTMLDetailsElement>('details.rule-more')!;
    const direct = Array.from(actions.children).filter((child) => child.tagName === 'BUTTON');

    expect(direct.map((button) => button.textContent?.trim())).toEqual(['Edit']);
    expect(more.querySelector('summary')?.textContent).toContain(
      'More actions for Payee contains KROGER',
    );
    expect(
      Array.from(more.querySelectorAll('.rule-more-menu button')).map((b) => b.textContent?.trim()),
    ).toEqual(['Move up', 'Move down', 'Apply to past rows', 'Delete']);
    expect(more.open).toBe(false);

    more.open = true;
    more.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    await settle(fixture);

    expect(more.open).toBe(false);
    expect(document.activeElement).toBe(more.querySelector('summary'));
  });

  it('explains what rules are when there are none of any kind', async () => {
    const fixture = await render('OWNER', overviewOf([]));

    expect(root(fixture).querySelector('.rule')).toBeNull();
    expect(root(fixture).textContent).toContain('No rules yet');
    expect(root(fixture).textContent).toContain('Create a rule on a transaction');
    expect(buttonNamed(root(fixture), /Add a rule/)).toBeTruthy();
  });

  it('lists a bill rule with its bill, its amount, and that it records the payment', async () => {
    const fixture = await render('OWNER', overviewOf([], [VOLTA, CAR]));
    const items = root(fixture).querySelectorAll('.rule');

    expect(root(fixture).textContent).toContain('It pays a bill');
    expect(items[0].textContent).toContain('VOLTA PIONEER');
    expect(items[0].textContent).toContain('Pays VOLTA: $60.00 to $80.00');
    expect(items[0].textContent).toContain('Only in Checking');
    expect(items[0].textContent).toContain("Records the row as the bill's payment.");
    expect(items[1].textContent).toContain('Pays Car loan: $300.00');
    expect(items[1].textContent).toContain('Can log the payment on Honda too, paying it down.');
    expect(items[1].textContent).toContain('Remembered from a payment.');
  });

  it('edits one bill rule through its own route, sending no other name', async () => {
    const fixture = await render('OWNER', overviewOf([], [VOLTA]));
    statementNames.editOne.mockReturnValue(of({ ...VOLTA, matchText: 'VOLTA GAS' }));
    rules.overview.mockReturnValue(of(overviewOf([], [VOLTA])));

    buttonNamed(root(fixture).querySelectorAll<HTMLElement>('.rule')[0], /Edit/).click();
    await settle(fixture);
    const text = root(fixture).querySelector<HTMLInputElement>('#name-text')!;
    text.value = '  VOLTA GAS ';
    text.dispatchEvent(new Event('input'));
    buttonNamed(root(fixture).querySelector<HTMLElement>('dialog')!, /Save/).click();
    await settle(fixture);

    expect(statementNames.editOne).toHaveBeenCalledWith('b1', 'n1', {
      matchKind: 'CONTAINS',
      matchText: 'VOLTA GAS',
      accountId: 'a1',
    });
    expect(statementNames.list).not.toHaveBeenCalled();
    expect(statementNames.replace).not.toHaveBeenCalled();
    expect(root(fixture).textContent).toContain('Name saved.');
  });

  it('deletes one bill rule after asking, through its own route', async () => {
    const fixture = await render('OWNER', overviewOf([], [VOLTA]));
    statementNames.removeOne.mockReturnValue(of(undefined));

    buttonNamed(root(fixture).querySelectorAll<HTMLElement>('.rule')[0], /Delete/).click();
    await settle(fixture);
    expect(statementNames.removeOne).not.toHaveBeenCalled();
    expect(root(fixture).textContent).toContain('Delete this name?');

    buttonNamed(root(fixture).querySelector<HTMLElement>('dialog')!, /Delete/).click();
    await settle(fixture);

    expect(statementNames.removeOne).toHaveBeenCalledWith('b1', 'n1');
    expect(statementNames.replace).not.toHaveBeenCalled();
    expect(root(fixture).textContent).toContain('Name deleted.');
  });

  it('says a card payment marks a card bill, and never that a name records it', async () => {
    const fixture = await render(
      'OWNER',
      overviewOf([], [{ ...CAR, paysACard: true, billName: 'Citi', debtName: 'Citi' }]),
    );
    const item = root(fixture).querySelector<HTMLElement>('.rule')!;

    expect(item.textContent).toContain('A card payment marks this bill, not this name.');
    expect(item.textContent).not.toContain("Records the row as the bill's payment.");
    expect(item.textContent).not.toContain('paying it down');
  });

  it('takes back a remembered bank-row answer with Ask again', async () => {
    const fixture = await render('OWNER', overviewOf([], [], [OUTSIDE]));
    bankPairs.forget.mockReturnValue(of(undefined));

    const item = root(fixture).querySelector<HTMLElement>('.rule')!;
    expect(root(fixture).textContent).toContain('Bank rows');
    expect(item.textContent).toContain('PAYMENT THANK YOU');
    expect(item.textContent).toContain('Visa');
    expect(item.textContent).toContain("Paid from an account Nightjar doesn't track.");

    buttonNamed(item, /Ask again/).click();
    await settle(fixture);
    buttonNamed(root(fixture).querySelector<HTMLElement>('dialog')!, /Ask again/).click();
    await settle(fixture);

    expect(bankPairs.forget).toHaveBeenCalledWith('t9');
    expect(root(fixture).textContent).toContain('It will be matched, and asked about, again.');
  });

  it('moves a rule down by sending the whole new order', async () => {
    const fixture = await render();
    rules.reorder.mockReturnValue(of(page([BLUE, KROGER])));
    rules.overview.mockReturnValue(of(overviewOf([BLUE, KROGER])));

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

  it('shows a viewer every kind of rule and no buttons', async () => {
    const fixture = await render('VIEWER', overviewOf([KROGER, BLUE], [VOLTA], [OUTSIDE]));

    expect(root(fixture).querySelectorAll('.rule').length).toBe(4);
    expect(root(fixture).querySelector('.rule-actions')).toBeNull();
    expect(root(fixture).textContent).not.toContain('Add a rule');
  });
});
