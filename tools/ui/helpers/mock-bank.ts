import type { Page, Route } from '@playwright/test';
import { CHECK_IN_API } from '../fixtures/check-in-api.generated.js';
import { DEMO_ACCOUNTS, DEMO_TRANSACTIONS } from '../fixtures/demo-data.js';

/**
 * Bank connections, as `docs/features/bank-connections.md` "Shapes, as built" sends them.
 *
 * Registered **after** `mockApi`, so it answers the bank routes and the two it changes (accounts
 * carry `bank`, synced rows carry `synced`) and hands everything else back. Invented data only,
 * and the state lasts one page.
 */

export type BankOptions = {
  /** `false`: the server has no connections key. */
  configured?: boolean;
  /** `false`: the administrator has switched bank connections off (ADR-0077). Default on. */
  enabled?: boolean;
  acknowledged?: boolean;
  /** `none`: nothing connected yet. `restored` / `ownerGone`: suspended. */
  connection?: 'none' | 'linked' | 'restored' | 'ownerGone' | 'someoneElses';
  /** Unanswered "Same one?" rows. */
  questions?: boolean;
  /** The links were removed: no account says `bank`, and synced rows remain to be offered. */
  unlinked?: boolean;
  /** The questions are about rows the bank brought in first (rule 28a). */
  afterwards?: boolean;
  /** With `afterwards`: the second recorded row has since changed, so it no longer matches. */
  afterwardsGone?: boolean;
  /** Sync now is at its limit until later the same day. */
  limited?: boolean;
  /** Saving the links leaves rows a move could not take. */
  leftBehind?: boolean;
  /** *Link accounts* lists the checking account as already linked to Everyday Checking. */
  linkedList?: boolean;
  /** `DELETE` of a linked account answers `409 account-bank-linked`. */
  refuseDelete?: boolean;
  /** A brokerage tracked as the Retirement brokerage investment (rule 32a), and one to track. */
  investments?: boolean;
  /** *Link accounts* also lists a card the bank shows owing 523.10, as `-523.1000`. */
  cardInList?: boolean;
  /** *Link accounts* is refused with this `502` code (rule 33a), e.g. `provider-unreadable`. */
  listFailure?: string;
  /** *Link accounts* gets no accounts: SimpleFIN has no bank connected (rule 33a). */
  emptyList?: boolean;
  /** *Link accounts* also lists a personal loan, and Car loan as a debt it could keep (#165). */
  loans?: boolean;
  /** The connection keeps the bank's personal loan as Car loan (#165, rule 32b). */
  loanLinked?: boolean;
  /** The connection says why its last call to SimpleFIN failed (rule 33a). */
  lastFailure?: { reason: string; httpStatus: number | null };
  /**
   * Rule 22a: the first question's bank amount is not the one typed (a tip), and the second's is
   * held by the bill it paid.
   */
  changedAmount?: boolean;
  /**
   * The matcher (ADR-0082): a card payment it paired, a "Which account paid this?", a card
   * payment asked about and one still waiting (txn-9331, a Travel Card row of 40.00).
   */
  pairs?: boolean;
  /**
   * #184, rule 33g: Everyday Checking has 2 new rows filed under earlier days and 3 charges
   * pending (which explain the gap); Emergency Fund's bank has gone quiet; the Travel Card is
   * linked too, with 12 pending charges and 4 rows left out by its sync-from.
   */
  bankStatus184?: boolean;
};

const pairRow = (
  transactionId: string,
  accountId: string,
  accountName: string,
  date: string,
  amount: string,
) => ({
  transactionId,
  accountId,
  accountName,
  date,
  amount,
  currency: 'USD',
  payeeName: null,
  note: null,
});

/** What `GET /api/bank-pairs` answers with `pairs`. */
export const BANK_PAIRS = {
  paired: [
    {
      id: 'bpr-1',
      transferGroupId: 'tgr-9001',
      amount: '500.0000',
      currency: 'USD',
      cardPayment: true,
      from: pairRow('txn-9301', 'acc-0001', 'Everyday Checking', '2026-08-18', '-500.0000'),
      to: pairRow('txn-9302', 'acc-0003', 'Travel Card', '2026-08-16', '500.0000'),
      createdAt: '2026-08-20T06:00:00Z',
    },
  ],
  questions: [
    {
      row: pairRow('txn-9311', 'acc-0003', 'Travel Card', '2026-08-19', '250.0000'),
      candidates: [
        pairRow('txn-9312', 'acc-0002', 'Emergency Fund', '2026-08-19', '-250.0000'),
        pairRow('txn-9313', 'acc-0001', 'Everyday Checking', '2026-08-17', '-250.0000'),
      ],
    },
  ],
  waiting: [
    {
      row: pairRow('txn-9321', 'acc-0003', 'Travel Card', '2026-08-10', '90.0000'),
      state: 'ASK',
      askFrom: '2026-08-16',
    },
    {
      row: pairRow('txn-9331', 'acc-0003', 'Travel Card', '2026-08-19', '40.0000'),
      state: 'WAITING',
      askFrom: '2026-08-26',
    },
  ],
};

export type BankCall = { method: string; path: string; body?: unknown };

const AT = '2026-08-20T06:00:00Z';
const NEXT_CHECK = '2026-08-20T12:00:00Z';

const link = (id: string, accountId: string, bankAccountName: string, balance: string) => ({
  id,
  accountId,
  accountName: DEMO_ACCOUNTS.find((one) => one.id === accountId)?.name ?? '',
  bankName: 'Harbor Credit Union',
  bankAccountName,
  syncFrom: '2026-08-01',
  createdAccount: false,
  flag: null,
  bankBalance: balance,
  currency: 'USD',
  balanceAsOf: AT,
  unreadableRows: 0,
  openQuestions: 0,
});

const LINKS = [
  { ...link('lnk-1', 'acc-0001', 'Checking (4417)', '2510.1500'), unreadableRows: 1 },
  link('lnk-2', 'acc-0002', 'Share Savings', '6120.0000'),
];

/** Rule 32a: valued from the bank's balance each sync, no rows. Matches the investment fixture. */
const INVESTMENT_LINK = {
  id: 'bil-1',
  assetId: 'ast-0010',
  assetName: 'Retirement brokerage',
  bankName: 'Harbor Credit Union',
  bankAccountName: 'Brokerage (2231)',
  createdAsset: false,
  flag: null,
  bankValue: '19680.3600',
  currency: 'USD',
  valueAsOf: AT,
  holdingsRead: 4,
  holdingsSkipped: 1,
};

const QUESTIONS = [
  {
    id: 'bmq-1',
    connectionId: 'bcn-1',
    linkId: 'lnk-1',
    accountId: 'acc-0001',
    accountName: 'Everyday Checking',
    date: '2026-08-18',
    amount: '-42.0000',
    currency: 'USD',
    payeeName: 'CORNER BAKERY 0441',
    note: null,
    match: {
      transactionId: 'txn-9001',
      date: '2026-08-17',
      amount: '-42.0000',
      payeeName: 'Corner Bakery',
      adoptsDate: true,
      adoptsPayee: false,
      sameOffered: true,
    },
    matchToken: 'token-1',
    createdAt: AT,
  },
  {
    id: 'bmq-2',
    connectionId: 'bcn-1',
    linkId: 'lnk-1',
    accountId: 'acc-0001',
    accountName: 'Everyday Checking',
    date: '2026-08-15',
    amount: '-15.9900',
    currency: 'USD',
    payeeName: 'STREAMBOX',
    note: 'Monthly',
    match: {
      transactionId: 'txn-9002',
      date: '2026-08-15',
      amount: '-15.9900',
      payeeName: 'Streambox',
      adoptsDate: false,
      adoptsPayee: false,
      sameOffered: false,
    },
    matchToken: 'token-2',
    createdAt: AT,
  },
];

/** Rule 32b: why checking differs by 30.00. Two entries the bank has not posted explain it all. */
const GAP = {
  currency: 'USD',
  bankBalance: '2510.1500',
  asOf: AT,
  asOfDate: '2026-08-20',
  ledgerBalance: '2480.1500',
  difference: '30.0000',
  openQuestions: 0,
  notAtBank: {
    count: 2,
    total: '-30.0000',
    entries: [
      {
        transactionId: 'txn-gap-1',
        date: '2026-08-19',
        amount: '-18.5000',
        payeeName: 'Lantern Cafe',
      },
      {
        transactionId: 'txn-gap-2',
        date: '2026-08-18',
        amount: '-11.5000',
        payeeName: 'Fuel Stop',
      },
    ],
  },
  later: { count: 0, total: '0.0000', entries: [] },
  unexplained: '0.0000',
};

/** #184: made-up charges a bank holds as pending, newest first. */
const pendingEntries = (accountId: string, count: number) =>
  Array.from({ length: count }, (_, index) => ({
    id: `bpd-${accountId}-${index + 1}`,
    accountId,
    accountName: DEMO_ACCOUNTS.find((one) => one.id === accountId)?.name ?? '',
    date: `2026-08-${String(20 - Math.floor(index / 2)).padStart(2, '0')}`,
    amount: ['-12.0000', '-8.2500', '-4.5000'][index % 3],
    currency: 'USD',
    payeeName: index === 1 ? null : ['MAPLE GROCER', 'PARKING 22', 'RIVERSIDE DELI'][index % 3],
    description: null,
  }));

const PENDING_184: Record<string, { count: number; total: string }> = {
  'acc-0001': { count: 3, total: '-24.7500' },
  'acc-0003': { count: 12, total: '-99.0000' },
};

/** #184: the same gap, with 3 charges pending at the bank that explain the rest of it. */
const GAP_184 = {
  ...GAP,
  bankBalance: '2485.4000',
  difference: '5.2500',
  unexplained: '-24.7500',
  pendingAtBank: {
    count: 3,
    total: '-24.7500',
    entries: pendingEntries('acc-0001', 3).map(({ date, amount, payeeName }) => ({
      date,
      amount,
      payeeName,
    })),
  },
  unexplainedAfterPending: '0.0000',
};

const bankAccount = (key: string, name: string, lastFour: string | null, balance: string) => ({
  accountKey: key.repeat(64),
  bankName: 'Harbor Credit Union',
  name,
  lastFour,
  currency: 'USD',
  balance,
  balanceAsOf: AT,
  linkId: null,
  linkedAccountId: null,
  syncFrom: null,
  suggestedAccountId: null as string | null,
  syncedElsewhere: 0,
  createdAccount: false,
});

function json(route: Route, status: number, body: unknown): Promise<void> {
  const contentType = status >= 400 ? 'application/problem+json' : 'application/json';
  return route.fulfill({ status, contentType, body: JSON.stringify(body) });
}

const refusal = (route: Route, status: number, code: string): Promise<void> =>
  json(route, status, { title: code, status, code });

const paged = (content: unknown[]) => ({
  content,
  page: 0,
  size: 100,
  totalElements: content.length,
  totalPages: 1,
});

export async function mockBank(page: Page, options: BankOptions = {}): Promise<BankCall[]> {
  const calls: BankCall[] = [];
  const configured = options.configured ?? true;
  let acknowledged = options.acknowledged ?? true;
  const kind = options.connection ?? 'linked';
  const fresh = options.bankStatus184 ?? false;
  let questions = options.questions
    ? QUESTIONS.map((one, index) => ({
        ...one,
        bankRowId: options.afterwards ? `txn-after-${index}` : (null as string | null),
        match:
          options.afterwardsGone && index === 1
            ? null
            : options.changedAmount
              ? index === 0
                ? { ...one.match, amount: '-36.0000', adoptsAmount: true, amountHeldBy: null }
                : {
                    ...one.match,
                    amount: '-13.9900',
                    sameOffered: false,
                    adoptsAmount: false,
                    amountHeldBy: 'BILL',
                  }
              : one.match,
      }))
    : [];
  let corrected = false;
  let pairs = options.pairs
    ? structuredClone(BANK_PAIRS)
    : { paired: [], questions: [], waiting: [] };

  const made = (links: unknown[], over: Record<string, unknown> = {}) => ({
    id: 'bcn-1',
    status: 'OK',
    suspendReason: null as string | null,
    mine: true,
    lastSyncAt: links.length ? AT : null,
    lastSuccessAt: links.length ? AT : null,
    // Six hours after the last try (#174, rule 33b); none with nothing linked.
    nextCheckAt: links.length ? NEXT_CHECK : null,
    messages: [] as string[],
    openQuestions: questions.length,
    links,
    lastFailure: options.lastFailure ?? null,
    loans:
      options.loanLinked && links.length
        ? [
            {
              id: 'lln-1',
              debtId: 'deb-0002',
              debtName: 'Car loan',
              bankName: 'Harbor Credit Union',
              bankAccountName: 'Auto Loan (5512)',
              createdDebt: false,
              flag: null,
              bankBalance: '10650.0000',
              currency: 'USD',
              balanceAsOf: AT,
            },
          ]
        : [],
    ...(options.investments ? { investments: links.length ? [INVESTMENT_LINK] : [] } : {}),
    syncNowAllowedAt: (options.limited ? '2026-08-20T15:30:00Z' : null) as string | null,
    syncNowBlockedReason: (options.enabled === false
      ? 'bank-connections-off'
      : over['status'] === 'SUSPENDED'
        ? 'connection-suspended'
        : options.limited
          ? 'rate-limited'
          : null) as string | null,
    ...over,
  });

  const links = fresh
    ? [
        { ...LINKS[0], leftOutRows: 0, pendingRows: 3, quietSince: null },
        { ...LINKS[1], leftOutRows: 0, pendingRows: 0, quietSince: '2026-08-18T09:00:00Z' },
        {
          ...link('lnk-3', 'acc-0003', 'Visa (8820)', '-318.4400'),
          leftOutRows: 4,
          pendingRows: 12,
          quietSince: null,
        },
      ]
    : LINKS;
  let connections =
    kind === 'none'
      ? []
      : [
          made(
            links,
            kind === 'restored'
              ? { status: 'SUSPENDED', suspendReason: 'RESTORED' }
              : kind === 'ownerGone'
                ? { status: 'SUSPENDED', suspendReason: 'OWNER_LOST_ROLE', mine: false }
                : kind === 'someoneElses'
                  ? { mine: false }
                  : {
                      status: 'PARTIAL',
                      messages: ['Sign in again at Harbor Credit Union to refresh.'],
                    },
          ),
        ];

  const status = () => ({
    configured,
    acknowledged,
    acknowledgementVersion: 1,
    needsYou: questions.length,
    enabled: options.enabled ?? true,
  });

  const accounts = () =>
    DEMO_ACCOUNTS.map((account) => {
      const linked =
        !options.unlinked &&
        connections.length > 0 &&
        (account.id === 'acc-0001' ||
          account.id === 'acc-0002' ||
          (fresh && account.id === 'acc-0003'));
      if (!linked) return account;
      if (fresh && account.id === 'acc-0003') {
        return {
          ...account,
          bank: {
            balance: account.balance,
            asOf: AT,
            asOfDate: '2026-08-20',
            ledgerBalance: account.balance,
            difference: '0.0000',
            openQuestions: 0,
            lastSyncedAt: AT,
            checkFailing: false,
            pendingCount: 12,
            pendingTotal: '-99.0000',
            leftOutRows: 4,
            syncFrom: '2026-08-01',
            bankName: 'Harbor Credit Union',
          },
        };
      }
      const checking = account.id === 'acc-0001';
      const differs = checking && !corrected;
      return {
        ...account,
        balance: checking && corrected ? '2510.15' : account.balance,
        bank: {
          balance: checking ? '2510.1500' : '6120.0000',
          asOf: AT,
          asOfDate: '2026-08-20',
          ledgerBalance: differs ? '2480.1500' : checking ? '2510.1500' : '6120.0000',
          difference: differs ? '30.0000' : '0.0000',
          openQuestions: checking ? questions.length : 0,
          lastSyncedAt: AT,
          checkFailing: false,
          ...(fresh && checking
            ? {
                balance: differs ? '2485.4000' : '2510.1500',
                difference: differs ? '5.2500' : '0.0000',
                pendingCount: 3,
                pendingTotal: '-24.7500',
                newRows: { count: 2, earliest: '2026-08-14', latest: '2026-08-16', buried: true },
                leftOutRows: 0,
                syncFrom: '2026-08-01',
                bankName: 'Harbor Credit Union',
              }
            : {}),
          ...(fresh && !checking
            ? {
                pendingCount: 0,
                leftOutRows: 0,
                syncFrom: '2026-08-01',
                bankName: 'Harbor Credit Union',
                quietSince: '2026-08-18T09:00:00Z',
              }
            : {}),
        },
      };
    });

  await page.route('**/api/**', async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const method = request.method();
    const path = url.pathname;
    const at = `${method} ${path}`;
    let body: unknown;
    try {
      body = request.postDataJSON();
    } catch {
      body = undefined;
    }

    if (at === 'GET /api/accounts') {
      const archived = url.searchParams.get('includeArchived') === 'true';
      return json(route, 200, paged(accounts().filter((one) => archived || !one.archived)));
    }
    if (at === 'GET /api/transactions') {
      const rows = DEMO_TRANSACTIONS.slice(0, 6).map((row, index) =>
        // The server writes a synced row already cleared.
        index < 3
          ? {
              ...row,
              synced: true,
              status: 'CLEARED',
              // #184: the first two came in since this person last looked.
              ...(fresh && index < 2
                ? { newFromBank: true, createdAt: `2026-08-20T06:0${index}:00Z` }
                : {}),
            }
          : row,
      );
      const only = url.searchParams.get('newFromBank') === 'true';
      return json(route, 200, {
        ...paged(only ? rows.filter((row) => 'newFromBank' in row) : rows),
        ...(fresh ? { newFromBankSince: '2026-08-19T20:00:00Z' } : {}),
      });
    }
    if (fresh && at === 'GET /api/bank-pending') {
      calls.push({ method, path });
      const accountId = url.searchParams.get('accountId') ?? '';
      const found = PENDING_184[accountId];
      return json(route, 200, {
        count: found?.count ?? 0,
        total: found?.total ?? '0.0000',
        currency: 'USD',
        entries: found ? pendingEntries(accountId, found.count) : [],
      });
    }
    if (fresh && at === 'PUT /api/bank-rows/seen') {
      calls.push({ method, path, body });
      return route.fulfill({ status: 204 });
    }
    if (at === 'POST /api/accounts/acc-0001/balance-corrections') {
      corrected = true;
      return route.fallback();
    }
    if (method === 'DELETE' && /^\/api\/accounts\/[^/]+$/.test(path) && options.refuseDelete) {
      return refusal(route, 409, 'account-bank-linked');
    }
    if (
      method === 'GET' &&
      /^\/api\/check-ins\/(current|2026-W34)$/.test(path) &&
      questions.length
    ) {
      const week = CHECK_IN_API['GET /api/check-ins/current'];
      return json(route, 200, {
        ...week,
        steps: week.steps.map((step) =>
          step.step === 'WHATS_NEW'
            ? {
                ...step,
                answered: false,
                questions: step.questions + questions.length,
                bankQuestions: questions.length,
              }
            : step,
        ),
      });
    }
    if (at === 'GET /api/accounts/acc-0001/bank-gap' && !corrected) {
      return json(route, 200, fresh ? GAP_184 : GAP);
    }
    if (!path.startsWith('/api/bank-')) {
      return route.fallback();
    }
    calls.push({ method, path, body });

    // Rule 30: a linked account has one synced row of the very amount asked about, a day earlier.
    if (at === 'POST /api/bank-candidates') {
      const legs = (body as { legs: Array<{ accountId: string; amount: string; date: string }> })
        .legs;
      return json(route, 200, {
        legs: legs.map((leg, index) => {
          const linked =
            connections.length > 0 &&
            (leg.accountId === 'acc-0001' || leg.accountId === 'acc-0002');
          const day = new Date(`${leg.date}T00:00:00Z`);
          day.setUTCDate(day.getUTCDate() - 1);
          const [whole, fraction = ''] = leg.amount.split('.');
          return {
            accountId: leg.accountId,
            candidates: linked
              ? [
                  {
                    token: `match-${index}`,
                    transactionId: `txn-bank-${index}`,
                    date: day.toISOString().slice(0, 10),
                    amount: `${whole}.${`${fraction}0000`.slice(0, 4)}`,
                    currency: 'USD',
                    payeeName: leg.amount.startsWith('-') ? 'CARD PURCHASE 2210' : 'DEPOSIT 8841',
                    note: null,
                  },
                ]
              : [],
          };
        }),
      });
    }

    if (at === 'GET /api/bank-connections/status') return json(route, 200, status());
    if (at === 'POST /api/bank-connections/acknowledgement') {
      acknowledged = true;
      return json(route, 200, status());
    }
    if (at === 'GET /api/bank-connections') return json(route, 200, paged(connections));
    if (at === 'POST /api/bank-connections') {
      connections = [made([])];
      return json(route, 201, connections[0]);
    }
    if (at === 'PUT /api/bank-connections/bcn-1/credential') {
      connections = [made(LINKS)];
      return json(route, 200, connections[0]);
    }
    if (at === 'POST /api/bank-connections/bcn-1/provider-accounts' && options.listFailure) {
      return refusal(route, 502, options.listFailure);
    }
    if (at === 'POST /api/bank-connections/bcn-1/provider-accounts' && options.emptyList) {
      return json(route, 200, {
        accounts: [],
        linkableAccounts: [],
        messages: ['You have no financial institutions connected yet.'],
        listedAt: AT,
      });
    }
    if (at === 'POST /api/bank-connections/bcn-1/provider-accounts') {
      return json(route, 200, {
        accounts: [
          {
            ...bankAccount('a', 'Checking (4417)', '4417', '2510.1500'),
            suggestedAccountId: 'acc-0001',
            ...(options.linkedList
              ? { linkId: 'lnk-1', linkedAccountId: 'acc-0001', syncFrom: '2026-08-01' }
              : {}),
          },
          { ...bankAccount('b', 'Holiday Savings', null, '800.0000'), syncedElsewhere: 3 },
          { ...bankAccount('c', 'Reward Points', null, '0'), currency: null, balance: null },
          ...(options.cardInList
            ? [bankAccount('d', 'Harbor Visa (8820)', '8820', '-523.1000')]
            : []),
          ...(options.investments
            ? [{ ...bankAccount('e', 'Brokerage (2231)', '2231', '19680.3600') }]
            : []),
          ...(options.loans ? [bankAccount('f', 'Auto Loan (5512)', '5512', '-10650.0000')] : []),
        ],
        ...(options.loans
          ? {
              linkableDebts: [
                { debtId: 'deb-0002', name: 'Car loan', type: 'CAR_LOAN', currency: 'USD' },
              ],
            }
          : {}),
        ...(options.investments
          ? {
              linkableInvestments: [
                { assetId: 'ast-0010', name: 'Retirement brokerage', currency: 'USD' },
              ],
            }
          : {}),
        linkableAccounts: [
          ...DEMO_ACCOUNTS.filter((one) => !one.archived),
          // Somewhere free to move a link to, for the relink screen.
          ...(options.linkedList
            ? [
                { id: 'acc-0006', name: 'Joint Checking', currency: 'USD' },
                { id: 'acc-0007', name: 'Rainy Day Savings', currency: 'USD' },
              ]
            : []),
        ].map((one) => ({
          accountId: one.id,
          name: one.name,
          currency: one.currency,
          defaultSyncFrom: '2026-08-21',
          ...(one.id === 'acc-0003'
            ? { openedFromBank: true, openedFromBankOn: '2026-08-25' }
            : {}),
          ...(one.id === 'acc-0007'
            ? { openedFromBank: true, openedFromBankOn: '2026-08-01' }
            : {}),
        })),
        messages: [],
      });
    }
    if (at === 'PUT /api/bank-connections/bcn-1/links') {
      connections = [made(LINKS)];
      const notMovedRows = options.leftBehind
        ? [
            ['txn-9201', 'Hardware Store', '-64.2000', 'RECONCILED'],
            ['txn-9202', 'Transfer to savings', '-200.0000', 'TRANSFER'],
          ].map(([id, payee, amount, reason]) => ({
            id,
            date: '2026-08-04',
            payee,
            amount,
            currency: 'USD',
            reason,
          }))
        : [];
      return json(route, 200, {
        connection: connections[0],
        moved: notMovedRows.length,
        notMoved: notMovedRows.map((row) => row.id),
        notMovedRows,
      });
    }
    if (at === 'POST /api/bank-connections/bcn-1/sync') {
      connections = [
        made(LINKS, { lastSyncAt: '2026-08-20T12:00:00Z', lastSuccessAt: '2026-08-20T12:00:00Z' }),
      ];
      return json(route, 200, connections[0]);
    }
    if (at === 'POST /api/bank-connections/bcn-1/resume') {
      connections = [made(LINKS)];
      return json(route, 200, connections[0]);
    }
    if (at === 'DELETE /api/bank-connections/bcn-1') {
      connections = [];
      questions = [];
      return route.fulfill({ status: 204 });
    }
    if (method === 'DELETE' && /^\/api\/bank-account-links\/[^/]+\/unreadable-rows$/.test(path)) {
      connections = connections.map((one) => ({
        ...one,
        links: LINKS.map((linked) => ({ ...linked, unreadableRows: 0 })),
      }));
      return route.fulfill({ status: 204 });
    }
    if (at === 'DELETE /api/bank-investment-links/bil-1') {
      connections = connections.map((one) => ({ ...one, investments: [] }));
      return route.fulfill({ status: 204 });
    }
    if (at === 'GET /api/bank-pairs') return json(route, 200, pairs);
    const pairAnswer = /^\/api\/bank-pairs\/rows\/([^/]+)\/answer$/.exec(path);
    if (method === 'POST' && pairAnswer) {
      const id = pairAnswer[1];
      pairs = {
        ...pairs,
        questions: pairs.questions.filter((one) => one.row.transactionId !== id),
        waiting: pairs.waiting.filter((one) => one.row.transactionId !== id),
      };
      const said = (body as { answer: string }).answer;
      return json(route, 200, {
        answer: said,
        transferGroupId: said === 'PAIR' ? 'tgr-9002' : null,
      });
    }
    const pairUndo = /^\/api\/bank-pairs\/([^/]+)\/undo$/.exec(path);
    if (method === 'POST' && pairUndo) {
      pairs = { ...pairs, paired: pairs.paired.filter((one) => one.id !== pairUndo[1]) };
      return route.fulfill({ status: 204 });
    }
    if (at === 'POST /api/bank-pairs/dismiss') {
      pairs = { ...pairs, paired: [] };
      return route.fulfill({ status: 204 });
    }
    if (at === 'GET /api/bank-matches') return json(route, 200, paged(questions));
    const answer = /^\/api\/bank-matches\/([^/]+)\/answer$/.exec(path);
    if (method === 'POST' && answer) {
      questions = questions.filter((one) => one.id !== answer[1]);
      const said = (body as { answer: string }).answer;
      return json(route, 200, { answer: said, transactionId: said === 'SKIP' ? null : 'txn-9100' });
    }
    return json(route, 404, { title: 'Not mocked', status: 404 });
  });

  return calls;
}
