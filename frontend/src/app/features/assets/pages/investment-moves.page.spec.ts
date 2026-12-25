import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { HouseholdRole } from '../../../core/auth.models';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import {
  OWNER,
  OWNER_MEMBERSHIP,
  apiError,
  buttonNamed,
  fakeAuth,
  settle,
  type,
} from '../../../testing/helpers';
import { Account } from '../../accounts/data/account.models';
import { AccountsService } from '../../accounts/data/accounts.service';
import { BankService } from '../../bank/data/bank.service';
import { Asset } from '../data/asset.models';
import { AssetsService } from '../data/assets.service';
import { Holdings } from '../data/investment.models';
import { InvestmentsService } from '../data/investments.service';
import { Move, Moves } from '../data/moves.models';
import { MovesService } from '../data/moves.service';
import { InvestmentHoldingsPage } from './investment-holdings.page';

/** #161: Add or take out money, and the growth line, on the investment's page. */
const ROBO: Asset = {
  id: 'ast-0009',
  name: 'Robo',
  kind: 'INVESTMENT',
  currency: 'USD',
  valuation: 'MANUAL',
  value: '1450.0000',
  valueAsOf: '2026-12-20',
  metal: null,
  quantity: null,
  unit: null,
  purity: null,
  price: null,
  debtId: null,
  debtName: null,
  debtBalance: null,
  debtCurrency: null,
  equity: null,
  equityReason: 'no-debt',
  note: null,
  createdAt: '2026-08-20T12:00:00Z',
  updatedAt: '2026-08-20T12:00:00Z',
  version: 3,
  valueSource: 'MANUAL',
  positionCount: 0,
  unpricedPositions: 0,
  bankLinked: false,
};

const HOLDINGS: Holdings = {
  assetId: ROBO.id,
  currency: 'USD',
  range: '1m',
  positions: [],
  cash: null,
  allocation: [],
  total: '0.0000',
  unpriced: 0,
  bankLinked: false,
};

const ADDED: Move = {
  id: 'mov-1',
  assetId: ROBO.id,
  transactionId: 'txn-1',
  kind: 'CONTRIBUTION',
  date: '2026-12-10',
  amount: '500.0000',
  currency: 'USD',
  accountId: 'acc-1',
  accountName: 'Checking',
  recordedTransaction: true,
  filedBy: 'PERSON',
  fromBank: false,
  valueRule: 'VALUE_ENTRY',
  valueChanged: true,
};

const MOVES: Moves = {
  assetId: ROBO.id,
  currency: 'USD',
  range: '1m',
  from: '2026-11-25',
  to: '2026-12-20',
  putIn: '500.0000',
  takenOut: '100.0000',
  valueAtStart: '1000.0000',
  valueAtEnd: '1450.0000',
  growth: '50.0000',
  valueRule: 'VALUE_ENTRY',
  moves: [ADDED, { ...ADDED, id: 'mov-2', kind: 'WITHDRAWAL', amount: '100.0000' }],
  count: 2,
};

const CHECKING: Account = {
  id: 'acc-1',
  name: 'Checking',
  lastFour: null,
  type: 'CHECKING',
  currency: 'USD',
  openingBalance: '0.0000',
  balance: '2000.0000',
  archived: false,
  createdAt: '2026-01-01T00:00:00Z',
  updatedAt: '2026-01-01T00:00:00Z',
  version: 0,
};

describe('InvestmentHoldingsPage, money in and out', () => {
  const assets = { list: vi.fn() };
  const investments = { holdings: vi.fn(), securityPrices: vi.fn() };
  const moves = { list: vi.fn(), record: vi.fn(), undo: vi.fn() };
  const accounts = { list: vi.fn() };
  const bank = { hasConnection: vi.fn(), candidates: vi.fn() };

  async function render(
    options: { role?: HouseholdRole; moves?: Moves | Error } = {},
  ): Promise<ComponentFixture<InvestmentHoldingsPage>> {
    for (const fn of [
      assets.list,
      ...Object.values(investments),
      ...Object.values(moves),
      accounts.list,
      ...Object.values(bank),
    ]) {
      fn.mockReset();
    }
    assets.list.mockReturnValue(
      of({ content: [ROBO], page: 0, size: 200, totalElements: 1, totalPages: 1 }),
    );
    investments.holdings.mockReturnValue(of(HOLDINGS));
    investments.securityPrices.mockReturnValue(
      of({ enabled: false, configured: false, source: 'api.tiingo.com' }),
    );
    moves.list.mockReturnValue(
      options.moves instanceof Error ? throwError(() => options.moves) : of(options.moves ?? MOVES),
    );
    accounts.list.mockReturnValue(
      of({
        content: [CHECKING, { ...CHECKING, id: 'acc-2', name: 'Euros', currency: 'EUR' }],
        page: 0,
        size: 200,
        totalElements: 2,
        totalPages: 1,
      }),
    );
    bank.hasConnection.mockResolvedValue(false);
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: AuthService,
          useValue: fakeAuth({
            ...OWNER,
            household: { ...OWNER_MEMBERSHIP, baseCurrency: 'USD', role: options.role ?? 'OWNER' },
          }),
        },
        { provide: AssetsService, useValue: assets },
        { provide: InvestmentsService, useValue: investments },
        { provide: MovesService, useValue: moves },
        { provide: AccountsService, useValue: accounts },
        { provide: BankService, useValue: bank },
      ],
    });
    await TestBed.inject(I18nService).use('en-US');
    const fixture = TestBed.createComponent(InvestmentHoldingsPage);
    fixture.componentRef.setInput('id', ROBO.id);
    await settle(fixture);
    await settle(fixture);
    return fixture;
  }

  const root = (fixture: ComponentFixture<InvestmentHoldingsPage>): HTMLElement =>
    fixture.nativeElement as HTMLElement;

  it('says in one sentence what went in, what came out and what it grew by, as worked out', async () => {
    const fixture = await render();

    const line = root(fixture).querySelector('[data-testid="growth-line"]')?.textContent ?? '';
    expect(line.replace(/\s+/g, ' ')).toContain(
      'you put in $500.00, took out $100.00, and it grew $50.00 (worked out)',
    );
    expect(root(fixture).querySelectorAll('[data-testid="moves"] li')).toHaveLength(2);
  });

  it('says it fell, without a minus sign, when growth is negative', async () => {
    const fixture = await render({ moves: { ...MOVES, growth: '-120.0000' } });

    expect(root(fixture).querySelector('[data-testid="growth-line"]')?.textContent).toContain(
      'it fell $120.00',
    );
  });

  it('shows nothing new before the first move, and nothing at all from a server without it', async () => {
    const empty = await render({ moves: { ...MOVES, count: 0, moves: [] } });
    expect(root(empty).querySelector('[data-testid="growth-line"]')).toBeNull();
    expect(root(empty).querySelector('[data-testid="move-money"]')).not.toBeNull();

    const old = await render({ moves: apiError(404) as unknown as Error });
    expect(root(old).querySelector('[data-testid="growth-line"]')).toBeNull();
    expect(root(old).querySelector('[data-testid="move-money"]')).toBeNull();
  });

  it('records Add money from an account in its currency, and says what the value does', async () => {
    const fixture = await render();
    moves.record.mockReturnValue(of(ADDED));

    buttonNamed(root(fixture), 'Add or take out money').click();
    await settle(fixture);
    const dialog = root(fixture).querySelector('app-move-money-dialog')!;
    expect(dialog.querySelectorAll('#move-account option')).toHaveLength(2);
    expect(dialog.textContent).not.toContain('Euros');
    expect(dialog.querySelector('[data-testid="move-value-rule"]')?.textContent).toContain(
      'Value updated by this.',
    );
    type(dialog as HTMLElement, '#move-amount', '500.00');
    buttonNamed(dialog as HTMLElement, /^\s*Add money\s*$/).click();
    await settle(fixture);

    expect(moves.record).toHaveBeenCalledWith(
      ROBO.id,
      expect.objectContaining({ kind: 'CONTRIBUTION', accountId: 'acc-1', amount: '500.00' }),
    );
    expect(root(fixture).textContent).toContain('Added $500.00 from Checking.');
  });

  it('undoes a move from the list', async () => {
    const fixture = await render();
    moves.undo.mockReturnValue(of(undefined));

    buttonNamed(root(fixture), 'Undo').click();
    await settle(fixture);

    expect(moves.undo).toHaveBeenCalledWith(ROBO.id, 'mov-1');
    expect(root(fixture).textContent).toContain('Undone.');
  });

  it('offers a viewer the sentence and no way to move money', async () => {
    const fixture = await render({ role: 'VIEWER' });

    expect(root(fixture).querySelector('[data-testid="growth-line"]')).not.toBeNull();
    expect(root(fixture).querySelector('[data-testid="move-money"]')).toBeNull();
    expect(
      Array.from(root(fixture).querySelectorAll('button')).map((b) => b.textContent),
    ).not.toContain('Undo');
  });
});
