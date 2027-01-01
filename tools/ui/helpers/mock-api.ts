import type { Page, Route } from '@playwright/test';
import {
  DEMO_ACCOUNTS,
  DEMO_CARD,
  DEMO_BILLS,
  DEMO_BILLS_ACTIVE,
  DEMO_BILLS_BY_ACCOUNT,
  DEMO_ENVELOPES,
  DEMO_ENVELOPES_ACTIVE,
  DEMO_ENVELOPE_ENTRIES,
  DEMO_ENVELOPE_OFFER,
  DEMO_CATEGORIES,
  DEMO_CATEGORIES_ACTIVE,
  DEMO_PAYEE_SUGGESTIONS,
  DEMO_TRANSACTIONS,
  DEMO_ACCOUNTS_ACTIVE,
  DEMO_API,
  DEMO_HOUSEHOLD,
  DEMO_INCOME,
  DEMO_CHECK_IN_ONE_TIME_INCOME,
  DEMO_INCOME_ACTIVE,
  DEMO_INVITATION,
  DEMO_ME,
  DEMO_ME_MEMBER,
  DEMO_ME_NO_HOUSEHOLD,
  DEMO_ME_VIEWER,
  DEMO_MEMBERS,
  DEMO_DEBTS,
  DEMO_DEBT_PLAN,
  DEMO_DEBT_WHAT_IF,
  DEMO_DEBT_WHAT_IF_PLUS_FIFTY,
  DEMO_DEBT_DETAIL,
  DEMO_DEBT_STATE_DETAIL,
  DEMO_DEBT_SPLIT_ANSWERED,
  DEMO_DEBT_PAYMENTS,
  DEMO_DEBT_SCHEDULES,
  DEMO_GOALS,
  DEMO_GOAL_DETAIL,
  DEMO_GOAL_PLANS,
  DEMO_GOAL_CONTRIBUTIONS,
  DEMO_PERIOD_SUMMARY,
  DEMO_PROBLEMS,
  DEMO_RELEASE_NOTES,
  DEMO_TOKENS,
  DEMO_TRANSFER,
  DEMO_IMPORT_BATCH,
  DEMO_IMPORT_CSV_ASKING,
  DEMO_IMPORT_CSV_PREVIEW,
  DEMO_IMPORT_HISTORY,
  DEMO_IMPORT_PREVIEW,
  DEMO_PAIRING_ROWS,
  DEMO_USER,
  DEMO_ADMIN_ACCOUNTS,
  DEMO_TIME_ZONES,
  DEMO_INSTANCE,
  DEMO_LOG_ENTRIES,
  DEMO_LOG_SETTINGS,
  DEMO_SYSTEM_HEALTH,
  DEMO_SYSTEM_HEALTH_ATTENTION,
  DEMO_SYSTEM_HEALTH_FAILED,
  DEMO_SYSTEM_HEALTH_NO_BACKUP,
  DEMO_INSTANCE_SETTINGS,
  DEMO_NOTIFICATION_SETTINGS,
  DEMO_CALENDAR_TOKEN,
  DEMO_REPORTS,
  DEMO_REPORT_STATES,
  DEMO_PERIOD_SUMMARY_OVERSPENT,
  DEMO_RECORDED_DEPOSIT,
  DEMO_RECORDED_PAYMENT,
  DEMO_SAVE_UP,
  DEMO_SAVE_UP_DUE,
} from '../fixtures/demo-data.js';
import { DEBT_API } from '../fixtures/debt-api.generated.js';
import { createPlannerMock, type PlannerMode } from '../fixtures/planner.js';
import {
  type PlannedExtraRow,
  breakdownPlannedExtras,
  demoPlannedExtras,
  historyWithPlannedExtras,
  inYourPlanFrom,
  paymentsWithLinks,
  plannedExtraView,
  extraLimitsFor,
  scheduleWithPlannedExtras,
  upcomingPlannedExtras,
} from '../fixtures/planned-extras.js';
import {
  AMEX_ACCOUNT,
  AMEX_CARD,
  CARDS_DUE,
  FROM_CARD_PAYMENT,
  LUMP_SUM_PAYMENT,
  PAY_A_CARD_TODAY,
  TRAVEL_CARD_EFFECTS,
  TRAVEL_CARD_FIGURES,
  lumpSumResponse,
  travelCardBill,
} from '../fixtures/pay-a-card.js';
import { ASSET_API } from '../fixtures/asset-api.generated.js';
import { type AdviceMode, demoAdvice } from '../fixtures/advice.js';
import {
  DEMO_BILL_MATCHES,
  DEMO_STATEMENT_NAMES,
  DEMO_STATEMENT_PREVIEW,
} from '../fixtures/bill-matches.js';
import { DEMO_CASH_BACK, DEMO_CASH_BACK_REPORT } from '../fixtures/cash-back.js';
import { AUGUST_EXTRA, CARD_EXTRA_ASK, TRAVEL_PAYS_DEBT } from '../fixtures/card-extras.js';
import {
  AUGUST_WINDOW,
  CARD_PAYMENT_ASK,
  CAR_LOAN,
  CLAIM_ASK,
  HELD_ASK,
  NEXT_DUE,
  PAID_BY_ITS_BILL,
} from '../fixtures/money-follows.js';
import { DEMO_MOVE_ADDED, DEMO_MOVES } from '../fixtures/moves.js';
import {
  DEMO_BILL_SUGGESTIONS,
  DEMO_IMPORT_RULED,
  DEMO_RULES,
  DEMO_RULE_APPLY_PREVIEW,
  DEMO_RULE_BANK_ROWS,
  DEMO_RULE_BILLS,
  DEMO_RULE_EXTRA_NAMES,
  DEMO_RULE_RECENT,
} from '../fixtures/rules.js';
import { INVESTMENT_API } from '../fixtures/investment-api.generated.js';
import { demoAssetSales, demoSoldAssets } from '../fixtures/asset-sales.js';
import { DEMO_HOME, demoAssetValues } from '../fixtures/asset-values.js';
import {
  DEMO_HOUSE_PRICE_INDEX,
  DEMO_HOUSE_PRICE_INDEX_OFF,
  followingHome,
  homeIndexEntries,
  purchasedHome,
} from '../fixtures/home-index.js';
import { DEMO_CAR_ID, DEMO_VIN_DECODED, demoVehicle } from '../fixtures/vehicle-value.js';
import { demoMetalEntries, demoMetalHistory, MetalHistoryMode } from '../fixtures/metal-history.js';
import { demoNetWorthHistory } from '../fixtures/net-worth-history.js';
import {
  demoKeptBalances,
  demoPlanHistory,
  emptyPlanHistory,
} from '../fixtures/debt-plan-history.js';
import {
  BillTermsFixture,
  DEMO_TERMS_TODAY,
  DebtTermsFixture,
  billRowInForce,
  demoBillTerms,
  demoMortgageTerms,
  nextBillChange,
  nextDebtChange,
} from '../fixtures/terms-history.js';
import { GOAL_API } from '../fixtures/goal-api.generated.js';
import {
  CardUsageMode,
  DEFAULT_THRESHOLDS,
  FULL_SECOND_CARD,
  FULL_TRAVEL_OWED,
  plus,
  usageOf,
} from '../fixtures/card-usage.js';
import { CHECK_IN_API } from '../fixtures/check-in-api.generated.js';

/** A generated response by its key, or undefined. The keys are built at run time from a request. */
const generated = (key: string): unknown => (DEBT_API as Record<string, unknown>)[key];

/**
 * The categories a ledger row is filed under (#96, rule 18), as the server's
 * `transaction_category_lines` view reads them: a split row's lines, or the row's own category as
 * its one line.
 */
function categoryLinesOf(row: {
  categoryId: string | null;
}): readonly { categoryId: string | null }[] {
  return 'splits' in row && Array.isArray(row.splits) && row.splits.length > 0
    ? row.splits
    : [{ categoryId: row.categoryId }];
}

/** A ledger row's tags (#96); a fixture row without any has none. */
function tagsOfRow(row: object): readonly { id: string }[] {
  return 'tags' in row && Array.isArray(row.tags) ? row.tags : [];
}

/** A two-place amount string as whole cents, so the mock never puts money through a double. */
function cents(amount: string): bigint {
  const negative = amount.startsWith('-');
  const [whole, fraction = ''] = amount.replace('-', '').split('.');
  const value = BigInt(whole || '0') * 100n + BigInt(`${fraction}00`.slice(0, 2));
  return negative ? -value : value;
}

function fromCents(value: bigint): string {
  const magnitude = value < 0n ? -value : value;
  const fraction = (magnitude % 100n).toString().padStart(2, '0');
  return `${value < 0n ? '-' : ''}${magnitude / 100n}.${fraction}`;
}

/** The debt fields a debt dates (#61): a `PATCH` naming none of them has nothing for a month to date. */
const DEBT_DATED_FIELDS = [
  'apr',
  'minimumPayment',
  'payment',
  'monthsLeft',
  'payoffMonth',
  'originalTermMonths',
  'escrowPerPayment',
  'insurancePerPayment',
  'feesPerPayment',
  'extraPerMonth',
] as const;

/** A debt's one starting row, read from what its detail says today. */
function startingDebtRow(id: string, debt: Record<string, unknown>): DebtTermsFixture {
  const text = (key: string): string | null =>
    typeof debt[key] === 'string' ? (debt[key] as string) : null;
  const whole = (key: string): number | null =>
    typeof debt[key] === 'number' ? (debt[key] as number) : null;
  return {
    id: `dt-${id}-0`,
    effectiveMonth: null,
    apr: text('apr'),
    minimumPayment: text('minimumPayment') ?? '0.0000',
    payment: text('payment'),
    monthsLeft: whole('monthsLeft'),
    payoffMonth: text('payoffMonth'),
    originalTermMonths: whole('originalTermMonths'),
    escrowPerPayment: text('escrowPerPayment'),
    insurancePerPayment: text('insurancePerPayment'),
    feesPerPayment: text('feesPerPayment'),
    extraPerMonth: text('extraPerMonth'),
    currency: text('currency') ?? 'USD',
  };
}

/** A generated check-in response by its key, or undefined. */
const generatedCheckIn = (key: string): unknown => (CHECK_IN_API as Record<string, unknown>)[key];

/**
 * An answer body as `DemoFixtureIT.previewLabel` keys it: `categoryId=cat-0006&choice=CATEGORY`,
 * keys in alphabetical order, with `version` and every `false` left out (the generator sends
 * neither) and an amount at two places. Built from what the page actually sent.
 */
const checkInLabel = (body: unknown): string => {
  if (typeof body !== 'object' || body === null) {
    return '';
  }
  return Object.entries(body as Record<string, unknown>)
    .filter(([key, value]) => key !== 'version' && value !== false && value !== undefined)
    .sort(([left], [right]) => left.localeCompare(right))
    .map(
      ([key, value]) =>
        `${key}=${key === 'amount' ? canonicalAmount(String(value)) : String(value)}`,
    )
    .join('&');
};

/** A generated goal response by its key, or undefined. */
const generatedGoal = (key: string): unknown => (GOAL_API as Record<string, unknown>)[key];

/**
 * A goal preview body as `DemoFixtureIT.previewLabel` keys it: `monthlyAmount=75&targetAmount=900`,
 * keys in alphabetical order, or `unchanged` for an empty body. Built from what the page sent.
 */
const previewLabel = (body: unknown): string => {
  if (typeof body !== 'object' || body === null) {
    return 'unchanged';
  }
  const label = Object.entries(body as Record<string, unknown>)
    .sort(([left], [right]) => left.localeCompare(right))
    .map(([key, value]) => `${key}=${String(value)}`)
    .join('&');
  return label === '' ? 'unchanged' : label;
};

/**
 * An amount as the generator keyed it: two decimal places, by string surgery rather than a parse,
 * so "445", "445.0" and "445.0000" all find the same generated preview.
 */
const canonicalAmount = (amount: string): string => {
  const [whole, fraction = ''] = amount.trim().split('.');
  return `${whole}.${(fraction + '00').slice(0, 2)}`;
};

/**
 * Serve the whole API from fixtures, in-process.
 *
 * Playwright intercepts every /api/** request and answers it from fixtures/demo-data.ts.
 * Nothing reaches a network, a server, or a database — there is no backend to point at and
 * no credentials to hold, so a capture run physically cannot read anyone's records.
 *
 * That is the control. It replaces the instruction not to use real data, which was only ever
 * a request that everyone remember to behave.
 *
 * It also makes captures deterministic: the same bytes every run, so a screenshot diff means
 * the UI changed rather than that a balance moved.
 */

/**
 * The dates a schedule falls on in a month — the same five rules as the server's `Recurrence`.
 *
 * <b>Why the mock projects at all.</b> The fixtures describe one household in August 2026, but
 * the bills screen opens on the CURRENT month: bills recur, so unlike envelopes it never has to
 * hunt for a month that has any. Serving August's dates whatever month was asked for produced a
 * page headed "November 2026" with every row dated August — which is incoherent in a screenshot
 * and would be worse in the user guide, where the capture is the documentation (ADR-0012).
 */
function datesIn(
  schedule: {
    kind: string;
    dayOfMonth: number | null;
    month: number | null;
    dayOfWeek: string | null;
    anchorDate: string | null;
    everyMonths?: number | null;
  },
  period: string,
): string[] {
  const [year, month] = period.split('-').map(Number);
  const lastDay = new Date(Date.UTC(year, month, 0)).getUTCDate();
  const on = (day: number) => `${period}-${String(day).padStart(2, '0')}`;
  const WEEKDAYS = ['SUNDAY', 'MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY'];

  const everyMatchingWeekday = (): number[] => {
    const wanted = WEEKDAYS.indexOf(schedule.dayOfWeek ?? '');
    const days: number[] = [];
    for (let day = 1; day <= lastDay; day += 1) {
      if (new Date(Date.UTC(year, month - 1, day)).getUTCDay() === wanted) days.push(day);
    }
    return days;
  };

  switch (schedule.kind) {
    case 'MONTHLY':
      // Clamped, so a bill due on the 31st falls on the 30th of April.
      return [on(Math.min(schedule.dayOfMonth ?? 1, lastDay))];
    case 'YEARLY':
      return schedule.month === month ? [on(Math.min(schedule.dayOfMonth ?? 1, lastDay))] : [];
    case 'WEEKLY':
      return everyMatchingWeekday().map(on);
    case 'FORTNIGHTLY': {
      const anchor = Date.parse(`${schedule.anchorDate ?? `${period}-01`}T00:00:00Z`);
      return everyMatchingWeekday()
        .filter((day) => {
          const weeks = Math.round((Date.UTC(year, month - 1, day) - anchor) / 604800000);
          // The same floorMod the server uses, so a date before the anchor steps correctly.
          return ((weeks % 2) + 2) % 2 === 0;
        })
        .map(on);
    }
    case 'ONE_TIME':
      // Its own month and no other (#104).
      return (schedule.anchorDate ?? '').startsWith(`${period}-`) ? [schedule.anchorDate!] : [];
    case 'EVERY_N_MONTHS': {
      // Every N months from the first due date, clamped from its own day; none before it (#210).
      const [fromYear, fromMonth, fromDay] = (schedule.anchorDate ?? '').split('-').map(Number);
      const steps = year * 12 + month - (fromYear * 12 + fromMonth);
      const every = schedule.everyMonths ?? 0;
      return every > 0 && steps >= 0 && steps % every === 0 ? [on(Math.min(fromDay, lastDay))] : [];
    }
    default:
      // IRREGULAR projects nothing. Recording against a date is what creates its occurrence.
      return [];
  }
}

/** A water bill every three months, first due 4 July 2026 (#210): nothing in August, due in October. */
const quarterlyBill = () =>
  ({
    ...DEMO_BILLS[0],
    id: 'bil-2100',
    name: 'Water',
    categoryId: null,
    categoryName: null,
    categoryParentName: null,
    expectedAmount: '120.0000',
    schedule: {
      kind: 'EVERY_N_MONTHS',
      dayOfMonth: null,
      month: null,
      dayOfWeek: null,
      anchorDate: '2026-07-04',
      everyMonths: 3,
    },
    occurrences: [],
  }) as unknown as (typeof DEMO_BILLS)[number];

/** A one-time bill and income source for the #104 checks: built for whichever month is asked, as the server lists one only in its own. */
const oneTimeBill = (period: string) =>
  ({
    ...DEMO_BILLS[0],
    id: 'bil-1040',
    name: 'Vet visit',
    categoryId: null,
    categoryName: null,
    categoryParentName: null,
    expectedAmount: '180.0000',
    schedule: {
      kind: 'ONE_TIME',
      dayOfMonth: null,
      month: null,
      dayOfWeek: null,
      anchorDate: `${period}-18`,
    },
    occurrences: [],
  }) as unknown as (typeof DEMO_BILLS)[number];

const oneTimeIncome = (period: string) =>
  ({
    ...DEMO_INCOME[0],
    id: 'inc-1040',
    name: 'Tax refund',
    amount: '840.0000',
    accountId: 'acc-0001',
    accountName: 'Everyday Checking',
    schedule: {
      kind: 'ONE_TIME',
      dayOfMonth: null,
      month: null,
      dayOfWeek: null,
      anchorDate: `${period}-12`,
    },
    dates: [`${period}-12`],
    paychecks: [],
    expectedForPeriod: '840.0000',
  }) as unknown as (typeof DEMO_INCOME)[number];

/** A one-time "Bonus" (#129): several may share a name, so each is told apart by its date. */
const bonusIncome = (period: string, id: string, day: string, amount: string) =>
  ({
    ...oneTimeIncome(period),
    id,
    name: 'Bonus',
    amount,
    schedule: {
      kind: 'ONE_TIME',
      dayOfMonth: null,
      month: null,
      dayOfWeek: null,
      anchorDate: `${period}-${day}`,
    },
    dates: [`${period}-${day}`],
    expectedForPeriod: amount,
  }) as unknown as (typeof DEMO_INCOME)[number];

/** The check-in's one-time income, as the income list sends it (data: `DEMO_CHECK_IN_ONE_TIME_INCOME`). */
const checkInOneTimeIncome = () =>
  ({
    ...DEMO_INCOME[0],
    id: DEMO_CHECK_IN_ONE_TIME_INCOME.id,
    name: DEMO_CHECK_IN_ONE_TIME_INCOME.name,
    amount: DEMO_CHECK_IN_ONE_TIME_INCOME.amount,
    accountId: DEMO_CHECK_IN_ONE_TIME_INCOME.accountId,
    accountName: DEMO_CHECK_IN_ONE_TIME_INCOME.accountName,
    schedule: {
      kind: 'ONE_TIME',
      dayOfMonth: null,
      month: null,
      dayOfWeek: null,
      anchorDate: DEMO_CHECK_IN_ONE_TIME_INCOME.date,
    },
    dates: [DEMO_CHECK_IN_ONE_TIME_INCOME.date],
    paychecks: [],
    expectedForPeriod: DEMO_CHECK_IN_ONE_TIME_INCOME.amount,
  }) as unknown as (typeof DEMO_INCOME)[number];

/**
 * One bill's occurrences in a month: the projected dates, carrying the fixture's recorded
 * statuses in order.
 *
 * That ordering is what keeps every case the fixtures were chosen for — a paid one, an overdue
 * one, one paid for a surprising amount — present in whatever month the screen is showing.
 */
function occurrencesIn(
  bill: (typeof DEMO_BILLS)[number],
  period: string,
  recorded: Map<string, Record<string, unknown>> = new Map(),
  today?: string,
) {
  const dates = bill.active ? datesIn(bill.schedule, period) : [];
  const projected: Record<string, unknown>[] = dates.map((dueDate, index) => {
    const since = recorded.get(`${bill.id}|${dueDate}`);
    if (since) {
      // Something was recorded during this run. A real server reads it back on the next GET, so
      // the mock does too — otherwise a screenshot taken after "Mark paid" shows the row still
      // due, which in a user guide is a picture of the app not working.
      return { ...since, expectedAmount: bill.expectedAmount };
    }
    const fixture = bill.occurrences[index];
    if (!fixture) {
      return {
        billId: bill.id,
        dueDate,
        expectedAmount: bill.expectedAmount,
        status: 'DUE',
        actualAmount: null,
        paidDate: null,
        transactionId: null,
        statusSource: 'MANUAL',
        recorded: false,
        overdue: false,
        surprising: false,
        version: null,
      };
    }
    return {
      ...fixture,
      dueDate,
      paidDate: fixture.paidDate ? dueDate : null,
      // Overdue is derived from the date (ADR-0025). Given the day a spec pinned, so is this one:
      // a month after it is never overdue. Without one, the fixture's flag stands.
      overdue: fixture.overdue && (today === undefined || dueDate < today),
    };
  });
  // An irregular bill projects nothing, so a payment recorded against a date is the only thing
  // that brings a row into being — the same rule the server follows.
  const extra = [...recorded.values()].filter(
    (one) =>
      one['billId'] === bill.id &&
      String(one['dueDate']).startsWith(period) &&
      !dates.includes(String(one['dueDate'])),
  );
  return [...projected, ...extra].sort((a, b) =>
    String(a['dueDate']).localeCompare(String(b['dueDate'])),
  );
}

/** Requests that reached the mock, so a spec can assert the page asked for what it needed. */
export type ApiCall = {
  method: string;
  path: string;
  /** Request headers, lower-cased — for asserting the CSRF header went out. */
  headers?: Record<string, string>;
  /** The parsed JSON body, when there was one. Fixture traffic only; never real credentials. */
  body?: unknown;
  /** The query string's parameters, for asserting which filter a read asked for. */
  query?: Record<string, string>;
};

/** Who the mocked session belongs to. `anonymous` answers 401 to `/api/auth/me`. */
export type MockSession = 'anonymous' | 'owner' | 'member' | 'viewer' | 'no-household';

/**
 * The admin console's settings, as the mock holds them.
 *
 * `passwordLoginLocked` is NOT here: the server derives it from the provider's state and so does
 * the mock, so no spec can describe an instance whose lock contradicts its own configuration.
 */
export type AdminSettingsState = {
  registrationOpen: boolean;
  passwordLoginEnabled: boolean;
  oidcEnabled: boolean;
  oidcIssuerUri: string | null;
  oidcClientId: string | null;
  /** Whether a secret is configured. Never what it is — there is no field for that anywhere. */
  oidcClientSecretSet: boolean;
  oidcProvisioningEnabled: boolean;
  oidcOwnerLoginAt: string | null;
  metalPricesEnabled: boolean;
  /** The host the server would ask; from its environment, never settable. */
  metalPricesSource: string;
  securityPricesEnabled: boolean;
  /** Whether the server has a key. Never the key: there is no field for it anywhere. */
  securityPricesConfigured: boolean;
  securityPricesSource: string;
  vinLookupEnabled: boolean;
  /** The host a VIN would be sent to; from the server's environment, never settable. */
  vinLookupSource: string;
  notificationsEnabled: boolean;
  /** Exact host or host:port entries on the home network, at most 10. */
  notificationsLanHosts: string[];
  /** Whether the instance key is set. Never the key. */
  notificationsConfigured: boolean;
  /** Calendar links (ADR-0075). Off ends every member's link. */
  calendarFeedsEnabled: boolean;
  /** Bank connections (ADR-0077). Off keeps every connection; on needs a usable key. */
  bankConnectionsEnabled: boolean;
  /** Whether the server has a usable connections key. Never the key. */
  bankConnectionsConfigured: boolean;
  /** The zone "today" is read in; null until the administrator's browser or they choose one. */
  timeZone: string | null;
  updatedAt: string;
  version: number;
  housePriceIndexEnabled: boolean;
  /** The host the index is downloaded from; from the server's environment, never settable. */
  housePriceIndexSource: string;
  housePriceIndexLoadedAt: string | null;
};

export type MockOptions = {
  /** Default `owner`: documentation captures show the signed-in app. */
  session?: MockSession;
  /** A fresh instance with no users: `/api/setup/status` says setup is not complete. */
  freshInstance?: boolean;
  /**
   * `GET /api/net-worth/history`: `demo` (default) climbs from a positive start; `below-zero`
   * starts in debt and crosses zero; `unsupported` answers 404, as a server a release behind does.
   */
  netWorthHistory?: 'demo' | 'below-zero' | 'unsupported';
  /**
   * `GET /api/assets/metals/history` (#80): `demo` (default) has gold and silver; `live-off`
   * answers `livePrices: false` with daily points; `empty` has no series; `unpriced` adds a metal
   * held with no stored price; `error` answers 500; `unsupported` answers 404, as a server a
   * release behind does (the chart is then not drawn). A holding's Bought and Sold entries are
   * kept per page, so an add or a delete shows when the screen reads it back.
   */
  metalHistory?: MetalHistoryMode;
  /**
   * `GET /api/assets` with a long metals list (#100): twelve more gold holdings, eight more
   * silver, and one each of platinum and palladium, on top of the demo's own.
   */
  manyMetals?: boolean;
  /**
   * Adds a home (`ast-0005`) to `GET /api/assets`, so every kind has a tab (#101). Off by default:
   * the generated list has none, and the lists the user guide is captured from say what they did.
   */
  withHome?: boolean;
  /**
   * The house price index (#150, `fixtures/home-index.ts`). `on`: the index is downloaded and the
   * Maple Street house (added as `withHome` does) is worth what was paid, $372,000.00 on 1 June
   * 2025, so its form offers to follow the index and a save starts it. `following`: the house
   * already follows it for Ohio. Without it the index reads as switched off.
   */
  homeIndex?: 'on' | 'following';
  /**
   * Adds the generated investment (`ast-0010`, #99) to `GET /api/assets` and serves its holdings,
   * its entries, its kind's chart and the feed's state, all from investment-api.generated.ts. Off
   * by default, as `withHome`: the demo household's own figures stay what they were. `bank` serves
   * it as a brokerage a bank connection values.
   */
  investments?: boolean | 'bank';
  /**
   * Adds two sold assets (#103): a flat sold into Emergency Fund, and platinum sold out, so each
   * tab that holds one has a **Sold** list. Off by default, as `withHome`.
   */
  withSold?: boolean;
  /**
   * The household has exactly one open account in dollars, Everyday Checking, so Sell and Add more
   * preselect it as Into and From (#105). Without it the demo has several, and nothing is chosen.
   */
  oneUsdAccount?: boolean;
  /**
   * A non-metal asset's dated values and their history (#102): `demo` (default) gives the car, the
   * guitar and (with `withHome`) the home several values each, kept per page so an add or a delete
   * shows when the screen reads it back; `unsupported` answers 404 on every route, as a server a
   * release behind does (no chart is drawn).
   */
  assetValues?: 'demo' | 'unsupported';
  /**
   * The car's details and estimate (#151): `filled` has a year, make, model, the end of a VIN, what
   * was paid and the estimate on; `waiting` is that just turned on, still showing the typed value
   * and the day the estimate takes over; without it the car is the generated one, with none of them.
   */
  vehicle?: 'filled' | 'waiting';
  /**
   * `GET /api/debt-plan/history` and a debt's kept balances (#73): `demo` (default) has a line, a
   * plan change and a paid-off debt; `empty` has no history yet; `unsupported` answers 404, as a
   * server a release behind does (the chart is then what it always was).
   */
  debtPlanHistory?: 'demo' | 'empty' | 'unsupported';
  /**
   * `GET /api/bills/{id}/terms` and `GET /api/debts/{id}/terms` (#61). `demo` has history, kept
   * per page so a remove or a dated edit shows when the screen reads it back; `unsupported`
   * answers 404, as a server a release behind does (the history sections are then not drawn).
   */
  termsHistory?: 'demo' | 'unsupported';
  /**
   * Whether the server has the transaction form's bill list and the "Already recorded?" check
   * (#115). `unsupported` answers 404 `request-rejected` to both, as a release behind does, and
   * the form then offers neither.
   */
  planForm?: 'demo' | 'unsupported';
  /**
   * A transaction already recorded that Mark paid and Received offer first (#115). `suggest` adds
   * a payment named as the bill to every bill's `transaction-candidates` and the Northwind deposit
   * to every paycheck's `deposit-candidates`, each with `suggestedBy`. Default: the same lists with
   * nothing flagged, so Mark paid is one tap as before. `unsupported` answers `deposit-candidates`
   * 404 `request-rejected`, as a server a release behind does; the client then reads the ledger.
   */
  recorded?: 'plain' | 'suggest' | 'unsupported';
  /**
   * `GET /api/needs-you/summary` (0.9.0, bank-connections.md, *Needs you summary*). Unset, it
   * answers 404 `request-rejected`, as a server a release behind does, and the shell adds up the
   * reads Needs you makes: every spec's badge stays what its reads say. Given, it is the body the
   * summary answers, for a check that the shell reads it.
   */
  needsYouSummary?: Record<string, number>;
  /**
   * Adjusts the bills `GET /api/bills` returns, for a user-guide shot that needs a state the demo
   * household is not in (a bill with a remembered account, a payment recorded with no transaction).
   * Called on a copy, once per request; never used by the default captures.
   */
  adjustBills?: (bills: Array<Record<string, any>>) => void;
  /**
   * Adjusts the debts `GET /api/debts` returns, as {@link adjustBills} does the bills: for a shot
   * that needs a state the demo household is not in (a debt held at a card). Called on a copy.
   */
  adjustDebts?: (debts: Array<Record<string, any>>) => void;
  /**
   * Gives Rent an amount change scheduled for 1 January 2027, and serves the mortgage (`deb-9003`)
   * with its escrow answered and a rise scheduled for January 2027. Off by default, so the lists
   * the user guide is captured from say nothing about a change that is not there.
   */
  scheduledTerms?: boolean;
  /**
   * Planned extra payments (#68, ADR-0057). `unsupported` (default) answers 404 and sends none of
   * the new fields, as a server a release behind does, so the captures the user guide is made from
   * never see one; `empty` has the feature and no rows; `demo` has four (see
   * `fixtures/planned-extras.ts`), kept per page so an add, a change or a delete shows when the
   * screen reads it back.
   */
  plannedExtras?: 'demo' | 'empty' | 'unsupported';
  /**
   * The ceiling each debt can take in a month (#128), on top of `plannedExtras`: Visa $1,200, the
   * second debt already cleared, the third $800, the whole plan $2,000. Without it the limits route
   * is a 404, as on a server a release behind. A save over the ceiling is refused with
   * `planned-extra-over-balance`, as the server does.
   */
  plannedExtraLimits?: boolean | 'no-figures';
  /**
   * The Planner (#54, ADR-0061). `unsupported` (default) leaves every `/api/scenarios` call
   * unanswered, so the captures the user guide is made from never see it; `empty` has the feature
   * and no scenarios; `demo` has two (see `fixtures/planner.ts`), kept per page so a change, an undo
   * or an apply shows when the screen reads it back.
   */
  planner?: PlannerMode;
  /**
   * Pay a card (#66, ADR-0058). `unsupported` (default) sends none of the new fields and answers
   * `POST /api/card-payments` with 404, as a server a release behind does, so the captures the user
   * guide is made from never see any of it; `demo` has a second card, the card page's new figures,
   * a debt payment and a bill that a card payment made, and the check-in's *Did you pay …?* (see
   * `fixtures/pay-a-card.ts`).
   */
  payACard?: 'demo' | 'unsupported';
  /**
   * A card payment toward a planned extra (#172). Off by default, so every other capture is what it
   * was. `demo` (with `payACard`, `plannedExtras` and `billMatches` at `demo`) says the Travel Card
   * pays down the Visa, asks about its 18 August payment in Needs you, and keeps what was counted
   * per page, so Yes, Pay a card's toggle and Stop counting this show on the card's page
   * (`fixtures/card-extras.ts`).
   */
  cardExtras?: 'demo';
  /**
   * Money that moves, everything follows (#176). Off by default, so every other capture is what it
   * was. `demo` (with `billMatches` at `demo`) says the bank already paid the Car loan's August bill,
   * so its log-a-payment sheet says so near 5 August and asks "Is this the Sep 5, 2026 payment?"
   * otherwise, and Needs you asks about an early hand payment and a payment to a card kept by hand
   * (`fixtures/money-follows.ts`), stateful per page.
   */
  moneyFollows?: 'demo';
  /**
   * "Your bank paid … Record it on Car loan?" (#176, the review of 993b8a2f): Needs you's
   * question about a held bank payment nothing claims. Off by default, so every other capture is
   * what it was; either answer takes the question away.
   */
  heldAsks?: 'demo';
  /**
   * Cash back (#148). `unsupported` (default) answers every cash back route with 404, as a server
   * a release behind does, so the card page and Insights draw no section and no other capture
   * moves; `demo` has the Travel Card's cash back (`fixtures/cash-back.ts`), stateful per page:
   * recording, undoing and setting the rate move the figures.
   */
  cashBack?: 'demo' | 'unsupported';
  /**
   * Money moved to and from an investment (#161). `unsupported` (default) answers its routes with
   * 404, as a server a release behind does, so every other capture is what it was; `demo` has the
   * brokerage's two moves and its growth line (`fixtures/moves.ts`), stateful per page.
   */
  moves?: 'demo' | 'unsupported';
  /**
   * Rules (#97) and "Looks like a bill" (#98). `unsupported` (default) answers their routes with
   * 404, as a server a release behind does, so every other capture is what it was; `demo` has
   * three rules, two steady charges and an import preview with two rows a rule files
   * (`fixtures/rules.ts`), stateful per page. The Rules page's overview (#196) adds two bills'
   * statement names and a remembered bank-row answer; `empty` has no rule of any kind.
   */
  rules?: 'demo' | 'empty' | 'unsupported';
  /**
   * A bill's statement names and what they marked or ask (#163). `unsupported` (default) answers
   * their routes with 404, as a server a release behind does, so every other capture is what it
   * was; `demo` has two marks, one question and Phone's statement name (`fixtures/bill-matches.ts`),
   * stateful per page: Undo, Done, Mark paid and Not this bill move them.
   */
  billMatches?: 'demo' | 'unsupported';
  /**
   * Credit limits and usage (#64, #31). `unsupported` (default) sends no `usage` on the card's
   * page and answers `/api/card-usage` with 404, as a server a release behind does, so every other
   * capture is what it was; `demo` has the Travel Card's usage and the default thresholds, kept per
   * page so moving them shows; `full` has the Travel Card past 90% and, with `payACard: 'demo'`, a
   * second card with a limit (see `fixtures/card-usage.ts`).
   */
  cardUsage?: CardUsageMode;
  /**
   * Over by and tips (#30, #31, `fixtures/advice.ts`). `unsupported` (default) answers 404 to
   * both routes, as a server a release behind does, so the captures the user guide is made from
   * never see them unless asked; `over` also serves the overspent month's summary, so the headline
   * and Over by agree; `tips` serves the demo month with two tips. A dismissal is kept per page.
   */
  advice?: AdviceMode;
  /**
   * Correct balance (#133): the two `balance-corrections` routes. `demo` is stateful per page, so
   * a recorded correction changes the account's balance in `GET /api/accounts` and adds a
   * `balanceCorrection` row to `GET /api/transactions`, and a repeat answers
   * `422 balance-already-matches`. `unsupported` answers 404, as a server a release behind does.
   */
  balanceCorrection?: 'demo' | 'unsupported';
  /**
   * Adds a one-time tax refund (income) and vet visit (bill) to whichever month is listed (#104).
   * `'check-in'` also lists a genuine one-time income (`DEMO_CHECK_IN_ONE_TIME_INCOME`, a garage
   * sale) in the check-in's own month and as an income line of the check-in's first step, so the
   * week's income line carries the tag on an item that really is one time (#105).
   */
  oneTime?: boolean | 'check-in';
  /** Two one-time income sources both called "Bonus" (#129), on different dates. */
  twoBonuses?: boolean;
  /** Adds a water bill every three months (#210), first due 4 July 2026. */
  everyFewMonths?: boolean;
  /**
   * "Save up for a bill" (#212): the bills list says `saveUpOffered`, Car insurance saves up into
   * Emergency Fund (`DEMO_SAVE_UP`), and Set aside answers `201`. `'behind'` adds $40 behind.
   * `'due'` is the month it is due, 30 August, paid from Everyday Checking (`DEMO_SAVE_UP_DUE`);
   * `'paid'` the same date paid on 18 August with nothing moved back yet. Absent, every response
   * is as an older server sends it.
   */
  saveUp?: boolean | 'behind' | 'due' | 'paid';
  /**
   * With `saveUp: 'due'` or `'paid'`: the date carries `bankTransferToLink`, the bank's transfer
   * from Emergency Fund the move back links instead of recording one (N8). Absent: none found.
   */
  saveUpBankTransfer?: boolean;
  /** Every income source has no account, so a receipt can only link a deposit (#115). */
  incomeWithoutAccount?: boolean;
  /** Where the admin console's settings start. Merged over `DEMO_INSTANCE_SETTINGS`. */
  adminSettings?: Partial<AdminSettingsState>;
  /** A calendar link the member already has (ADR-0075); none unless given. */
  calendarFeed?: {
    id: string;
    createdAt: string;
    lastUsedAt: string | null;
    includeAmounts: boolean;
  };
  /** What Admin → System health answers: healthy (default), something to look at, no backup, or a failed one. */
  health?: 'healthy' | 'attention' | 'no-backup' | 'failed';
  /**
   * Admin → Logs (docs/features/logs.md): `demo` (default) holds a morning of lines, `empty` has
   * logged nothing in any window. Level and retention writes are kept per page.
   */
  logs?: 'demo' | 'empty';
  /**
   * A member's notifications (#152): `unset` (default) has no destination; `saved` has an ntfy
   * one; `failing` has one whose last send failed; `off` is an instance with them switched off.
   * Writes are kept per page, so a save shows when the screen reads it back.
   */
  notifications?: 'unset' | 'saved' | 'failing' | 'off';
  /**
   * What another administrator changes between this page reading the settings and saving them.
   * The next `PATCH /api/admin/settings` applies it and answers `409 stale-version`, which is the
   * only way the console's conflict notice can name the fields that moved.
   */
  adminConflict?: Partial<AdminSettingsState>;
  /**
   * Which household Insights reports on. Default `demo`, the household the guide is captured from;
   * `empty` has recorded nothing, `two-currencies` holds money in dollars and euros. All three are
   * generated by `DemoFixtureIT` from the real application.
   */
  reports?: 'demo' | 'empty' | 'two-currencies';
  /**
   * The device's date, `YYYY-MM-DD`, for a spec that pins the browser's clock. A projected bill is
   * then overdue only before it, as the server derives it, rather than in every month asked for.
   */
  today?: string;
};

/** When a saved setting says it changed. A constant, because a capture has to be the same twice. */
const SETTINGS_SAVED_AT = '2026-11-20T09:15:00Z';

type LogEntryFixture = (typeof DEMO_LOG_ENTRIES)[number];

interface LogState {
  entries: readonly LogEntryFixture[];
  settings: ReturnType<typeof structuredClone<typeof DEMO_LOG_SETTINGS>>;
}

/** Puts a change at the top of the list, by the signed-in administrator, as the server records it. */
function recordChange(
  state: LogState,
  change: {
    action: string;
    area?: string;
    level?: string;
    retentionDays?: number;
    format?: string;
  },
): void {
  state.settings.changes = [
    {
      occurredAt: '2026-08-20T12:00:00Z',
      action: change.action,
      actorName: 'Alex Rivera',
      byYou: true,
      area: change.area ?? null,
      level: change.level ?? null,
      expiresAt: null,
      retentionDays: change.retentionDays ?? null,
      format: change.format ?? null,
    },
    ...state.settings.changes,
  ].slice(0, 10);
}

const LOG_RANK: Readonly<Record<string, number>> = {
  TRACE: 0,
  DEBUG: 1,
  INFO: 2,
  WARN: 3,
  ERROR: 4,
};

/** The filters as `LogsController` applies them: the lowest level, one area, text, one request. */
function filteredLogs(entries: readonly LogEntryFixture[], url: URL): LogEntryFixture[] {
  const level = url.searchParams.get('level');
  const area = url.searchParams.get('area');
  const q = url.searchParams.get('q')?.toLowerCase();
  const correlationId = url.searchParams.get('correlationId');
  return entries.filter(
    (entry) =>
      (!level || LOG_RANK[entry.level] >= LOG_RANK[level]) &&
      (!area || entry.area === area) &&
      (!q || entry.message.toLowerCase().includes(q) || entry.logger.toLowerCase().includes(q)) &&
      (!correlationId || entry.correlationId === correlationId),
  );
}

function summary(entry: LogEntryFixture) {
  const { exception: _exception, householdId: _householdId, ...rest } = entry;
  return rest;
}

function answerLogs(
  route: Route,
  method: string,
  url: URL,
  field: (name: string) => unknown,
  state: LogState,
): Promise<void> {
  const path = url.pathname;
  if (method === 'GET' && path === '/api/admin/logs') {
    const matching = filteredLogs(state.entries, url);
    const size = Math.min(Number(url.searchParams.get('size') ?? 50) || 50, 200);
    const pageIndex = Math.max(0, Number(url.searchParams.get('page') ?? 0) || 0);
    return json(route, 200, {
      content: matching.slice(pageIndex * size, (pageIndex + 1) * size).map(summary),
      page: pageIndex,
      size,
      totalElements: matching.length,
      totalPages: Math.ceil(matching.length / size),
      from: url.searchParams.get('from') ?? '2026-08-06T12:00:00Z',
      to: url.searchParams.get('to') ?? '2026-08-20T12:00:00Z',
    });
  }
  // A POST (ADR-0090, 0.8.2): it records a download, so CSRF has to cover it. A GET of it is not
  // a route, as on the server, and falls through to the unknown-entry answer below.
  if (method === 'POST' && path === '/api/admin/logs/export') {
    const matching = filteredLogs(state.entries, url);
    const asJson = url.searchParams.get('format') === 'JSON';
    recordChange(state, { action: 'LOGS_DOWNLOADED', format: asJson ? 'JSON' : 'TEXT' });
    return route.fulfill({
      status: 200,
      contentType: asJson ? 'application/json' : 'text/plain',
      headers: {
        'Content-Disposition': `attachment; filename="nightjar-logs.${asJson ? 'json' : 'txt'}"`,
        'X-Log-Export-Truncated': 'false',
      },
      body: asJson
        ? JSON.stringify(matching)
        : matching.map((e) => `${e.loggedAt} ${e.level} [${e.area}] ${e.message}`).join('\n'),
    });
  }
  if (method === 'GET' && path === '/api/admin/logs/settings') {
    return json(route, 200, state.settings);
  }
  if (method === 'PATCH' && path === '/api/admin/logs/settings') {
    if (field('version') !== state.settings.version) {
      return problem(route, DEMO_PROBLEMS.staleVersion);
    }
    const days = field('retentionDays');
    if (typeof days !== 'number' || days < 1 || days > 90) {
      return problem(route, { status: 400 });
    }
    state.settings.retentionDays = days;
    state.settings.version += 1;
    recordChange(state, { action: 'LOG_RETENTION_CHANGED', retentionDays: days });
    return json(route, 200, state.settings);
  }
  const levelPath = /^\/api\/admin\/logs\/levels\/([A-Z_]+)$/.exec(path);
  if (method === 'PUT' && levelPath) {
    const level = String(field('level'));
    // Never quieter than Info, as the server refuses (ADR-0090).
    if (!['INFO', 'DEBUG', 'TRACE'].includes(level)) {
      return problem(route, { status: 400 });
    }
    const expires = level === 'DEBUG' || level === 'TRACE';
    recordChange(state, { action: 'LOG_LEVEL_CHANGED', area: levelPath[1], level });
    const hours =
      typeof field('durationHours') === 'number' ? (field('durationHours') as number) : 24;
    state.settings.levels = state.settings.levels.map((row) =>
      row.area === levelPath[1]
        ? {
            ...row,
            level,
            expiresAt: expires
              ? new Date(Date.parse('2026-08-20T12:00:00Z') + hours * 3_600_000).toISOString()
              : null,
            changedAt: '2026-08-20T12:00:00Z',
          }
        : row,
    );
    return json(route, 200, state.settings);
  }
  if (method === 'GET') {
    const id = path.slice('/api/admin/logs/'.length);
    const entry = state.entries.find((candidate) => candidate.id === id);
    if (entry) {
      return json(route, 200, entry);
    }
  }
  return problem(route, DEMO_PROBLEMS.notFound);
}

function json(
  route: Route,
  status: number,
  body: unknown,
  contentType = 'application/json',
): Promise<void> {
  return route.fulfill({ status, contentType, body: JSON.stringify(body) });
}

function problem(route: Route, body: { status: number }): Promise<void> {
  return json(route, body.status, body, 'application/problem+json');
}

function readBody(route: Route): unknown {
  try {
    return route.request().postDataJSON();
  } catch {
    return undefined;
  }
}

/**
 * The balance an account has after its opening balance moved.
 *
 * `balance` is `openingBalance` plus the account's transactions — a different field, not a copy
 * (docs/features/accounts.md). Echoing the opening balance back as the balance collapsed the two:
 * renaming "Everyday Checking" dropped its balance from $2,480.15 to $1,641.75 on screen, which a
 * user-guide screenshot would then teach as real. So the transaction part is kept and only the
 * correction is applied. Arithmetic is on `bigint` minor units, never a float (ADR-0006).
 */
function rebalanced(
  before: { openingBalance: string; balance: string },
  openingBalance: unknown,
): string {
  if (typeof openingBalance !== 'string' || openingBalance === before.openingBalance) {
    return before.balance;
  }
  const next = minorUnits(openingBalance);
  const previous = minorUnits(before.openingBalance);
  const balance = minorUnits(before.balance);
  if (next === null || previous === null || balance === null) {
    return before.balance;
  }
  return decimalString(balance + next - previous);
}

/** `'-400.0000'` → `-4000000n`, at `NUMERIC(19,4)`. `null` for anything that is not an amount. */
function minorUnits(amount: string): bigint | null {
  if (!/^-?[0-9]{1,15}(\.[0-9]{1,4})?$/.test(amount)) {
    return null;
  }
  const negative = amount.startsWith('-');
  const [whole, fraction = ''] = (negative ? amount.slice(1) : amount).split('.');
  const scaled = BigInt(whole + fraction.padEnd(4, '0'));
  return negative ? -scaled : scaled;
}

/** `-4000000n` → `'-400.0000'`, the scale the server reports. */
function decimalString(value: bigint): string {
  const negative = value < 0n;
  const digits = (negative ? -value : value).toString().padStart(5, '0');
  return `${negative ? '-' : ''}${digits.slice(0, -4)}.${digits.slice(-4)}`;
}

export async function mockApi(page: Page, options: MockOptions = {}): Promise<ApiCall[]> {
  const calls: ApiCall[] = [];
  /**
   * What this run has recorded against a bill, keyed `billId|dueDate`.
   *
   * The only state the mock keeps, and it is kept because the screen reloads from the server
   * after recording: without it, marking a bill paid would flip back to due in front of the
   * person who just did it. Per page, so nothing leaks between tests.
   */
  const recordedOccurrences = new Map<string, Record<string, unknown>>();
  /** Set aside was recorded for the saving bill this page (#212): its share reads as moved. */
  let savedAside = false;
  const savingDue = () => options.saveUp === 'due' || options.saveUp === 'paid';
  /**
   * The move back from Emergency Fund a payment of Car insurance makes, when asked: the bank's
   * transfer linked when there is one (no balance moves twice), else a transfer recorded, which
   * moves both balances (CLAUDE.md #13).
   */
  const moveBack = (into: string, asked: boolean): Record<string, unknown> => {
    const covered = DEMO_SAVE_UP_DUE.saveUp.covered;
    if (!asked) {
      return { fundCovered: covered };
    }
    const link = options.saveUpBankTransfer === true && into === DEMO_SAVE_UP_DUE.paidFromAccountId;
    if (!link) {
      moveBalance(DEMO_SAVE_UP_DUE.saveUp.accountId, -cents(covered));
      moveBalance(into, cents(covered));
    }
    return {
      fundCovered: covered,
      fundMoveTransactionId: link ? DEMO_SAVE_UP_DUE.bankTransferToLink.transactionId : 'txn-0094',
      fundMoveRecorded: !link,
    };
  };
  /** Car insurance in the month it is due or paid (`DEMO_SAVE_UP_DUE`), as the list sends it. */
  const savingDueMonth = (period: string) => {
    const key = `${DEMO_SAVE_UP_DUE.billId}|${DEMO_SAVE_UP_DUE.dueDate}`;
    const due: Record<string, unknown> = {
      billId: DEMO_SAVE_UP_DUE.billId,
      dueDate: DEMO_SAVE_UP_DUE.dueDate,
      expectedAmount: '480.0000',
      status: 'DUE',
      actualAmount: null,
      paidDate: null,
      transactionId: null,
      statusSource: 'MANUAL',
      recorded: false,
      overdue: false,
      surprising: false,
      version: null,
      ...(options.saveUp === 'paid' ? DEMO_SAVE_UP_DUE.paid : {}),
    };
    const occurrence = recordedOccurrences.get(key) ?? due;
    const hint =
      options.saveUpBankTransfer === true && !occurrence['fundMoveTransactionId']
        ? { bankTransferToLink: DEMO_SAVE_UP_DUE.bankTransferToLink }
        : {};
    const paid = occurrence['status'] === 'PAID';
    return {
      schedule: DEMO_SAVE_UP_DUE.schedule,
      paidFromAccountId: DEMO_SAVE_UP_DUE.paidFromAccountId,
      paidFromAccountName: DEMO_SAVE_UP_DUE.paidFromAccountName,
      paidFromAccountArchived: false,
      paidFromCard: false,
      saveUp: { ...DEMO_SAVE_UP_DUE.saveUp, paidThisCycle: paid },
      occurrences: period === '2026-08' ? [{ ...occurrence, ...hint }] : [],
    };
  };
  /** What this run has marked received, keyed `incomeSourceId|payDate`, for the same reason. */
  const recordedPaychecks = new Map<string, Record<string, unknown> | null>();
  /** The amount and payee last sent to `POST /api/transactions`, so plan candidates fit what was typed. */
  let lastCreated = { amount: '-1.00', payeeName: null as string | null };
  let session: MockSession = options.session ?? 'owner';
  let setupComplete = !options.freshInstance;

  // A member's own display preferences are the one write the mock remembers, so that saving a
  // language and reading the profile back shows the language applying. Per page, never shared.
  let ownPreferences: { displayCurrency: unknown; locale: unknown } | null = null;

  // Each bill's amount history and each debt's terms history, oldest first, as this run's dated
  // edits and removes leave them (#61). Per page, never shared. A bill or debt with no entry has
  // had no change, and `GET .../terms` then answers its one starting row.
  const termsOn = options.termsHistory !== 'unsupported';
  const planFormOn = options.planForm !== 'unsupported';
  // Each metal holding's Bought and Sold entries (#80). Per page, never shared.
  const metalEntries = demoMetalEntries();
  // A non-metal asset's whole sale (#103), kept per page so a sale or an undo shows on read-back.
  const assetSales = demoAssetSales(options.withSold === true);
  const assetValues = demoAssetValues(new Date(), (id) => assetSales.get(id)?.soldOn ?? null);
  // The Maple Street house and the house price index (#150): whether it follows, and where.
  let homeIndexArea: { area: 'STATE' | 'METRO'; placeId: string } | null =
    options.homeIndex === 'following' ? { area: 'STATE', placeId: 'OH' } : null;
  let homeFollowing = options.homeIndex === 'following';
  // Its value history matches: the typed start, and the estimates once it follows.
  const homeEntries = () => {
    if (options.homeIndex) {
      assetValues.replace(DEMO_HOME.id, homeIndexEntries(homeFollowing));
    }
  };
  homeEntries();
  const indexHome = () => {
    if (homeFollowing && homeIndexArea) {
      return followingHome(homeIndexArea.area, homeIndexArea.placeId);
    }
    if (!homeIndexArea) {
      return purchasedHome();
    }
    const kept = followingHome(homeIndexArea.area, homeIndexArea.placeId).homeIndex;
    return {
      ...followingHome(homeIndexArea.area, homeIndexArea.placeId),
      estimate: null,
      homeIndex: kept,
    };
  };
  const vehicle = demoVehicle(options.vehicle ?? 'empty');
  const billTerms = new Map<string, BillTermsFixture[]>();
  const debtTerms = new Map<string, DebtTermsFixture[]>();
  if (termsOn) {
    for (const bill of DEMO_BILLS) {
      const rows = demoBillTerms(bill.id, options.scheduledTerms === true);
      if (rows) {
        billTerms.set(bill.id, rows);
      }
    }
    if (options.scheduledTerms) {
      debtTerms.set('deb-9003', demoMortgageTerms(true));
    }
  }
  /** A debt's detail by id; the scheduled mortgage is the answered one, escrow and all. */
  const debtDetailOf = (id: string): { debt: Record<string, unknown> } | undefined =>
    (id === 'deb-9003' && options.scheduledTerms
      ? DEMO_DEBT_SPLIT_ANSWERED
      : (DEMO_DEBT_DETAIL[id as keyof typeof DEMO_DEBT_DETAIL] ??
        DEMO_DEBT_STATE_DETAIL[id as keyof typeof DEMO_DEBT_STATE_DETAIL])) as
      { debt: Record<string, unknown> } | undefined;
  /** A bill as the list reads it: today's row in force, and the next change already scheduled. */
  const billAsOfToday = <T extends { id: string }>(bill: T): T => {
    const rows = billTerms.get(bill.id);
    if (!rows) {
      return termsOn ? { ...bill, nextTermsChange: null } : bill;
    }
    const now = billRowInForce(rows, DEMO_TERMS_TODAY);
    return {
      ...bill,
      expectedAmount: now.expectedAmount,
      amountVaries: now.amountVaries,
      tolerance: now.tolerance,
      nextTermsChange: nextBillChange(rows, DEMO_TERMS_TODAY),
    };
  };
  /** A debt detail as it reads once its terms have a history: the next change, said. */
  const debtWithNextChange = (detail: { debt: Record<string, unknown> }, id: string) => {
    const rows = debtTerms.get(id);
    return rows
      ? {
          ...detail,
          debt: {
            ...detail.debt,
            nextTermsChange: nextDebtChange(rows, DEMO_TERMS_TODAY.slice(0, 7)),
          },
        }
      : detail;
  };

  // The Planner's scenarios and the real plan they are compared with (#54). Per page.
  const planner = createPlannerMock(
    options.planner ?? 'unsupported',
    options.today ?? DEMO_TERMS_TODAY,
    () => (session === 'viewer' ? 'VIEWER' : session === 'member' ? 'MEMBER' : 'OWNER'),
    '100.0000',
  );

  // Planned extras, as this run's adds, changes and deletes leave them (#68). Per page.
  const extrasMode = options.plannedExtras ?? 'unsupported';
  const extraRows: PlannedExtraRow[] = extrasMode === 'demo' ? demoPlannedExtras() : [];
  let extraCount = extraRows.length;
  /** A summary with the month's planned extras in it: each its own row, all counted in `left`. */
  const summaryWithExtras = <
    T extends {
      left: string;
      committed: string;
      debtPayments: string;
      breakdown: { debtPayments: { amount: string } };
    },
  >(
    summary: T,
    period: string,
  ): T => {
    if (extrasMode === 'unsupported') {
      return summary;
    }
    const listed = breakdownPlannedExtras(extraRows, period);
    const added = listed.reduce((sum, row) => sum + (minorUnits(row.counted) ?? 0n), 0n);
    const moved = (amount: string, by: bigint) => decimalString((minorUnits(amount) ?? 0n) + by);
    return {
      ...summary,
      left: moved(summary.left, -added),
      committed: moved(summary.committed, added),
      debtPayments: moved(summary.debtPayments, added),
      breakdown: {
        ...summary.breakdown,
        debtPayments: {
          ...summary.breakdown.debtPayments,
          amount: moved(summary.breakdown.debtPayments.amount, added),
          plannedExtras: listed,
        },
      },
    };
  };
  /** The plan with its upcoming planned extras. */
  const planWithExtras = (plan: unknown): unknown =>
    extrasMode === 'unsupported'
      ? plan
      : { ...(plan as object), plannedExtras: upcomingPlannedExtras(extraRows) };

  // The Visa's kept balances, as this run's adds and removes leave them. Per page, never shared.
  const keptBalances: Record<string, unknown>[] = demoKeptBalances();

  // The household's own debt order, once a PUT has chosen one — the ids rung 1 first, joined. The
  // plan and the debt list are then served for THAT order, from the six the generator produced,
  // so a move on screen shows the figures the real application computes for the order it sent.
  // Per page, never shared.
  let customOrder: string | null = null;

  // The check-in week as the last write left it: the generated response to that write. Per page,
  // never shared, and null until a draft is started (the week then reads as not started).
  let checkInWeek: unknown = null;

  // The household's imports, newest first: the fixture's earlier one, then whatever this run
  // commits. Kept so the page's history and undo show what just happened. Per page, never shared.
  const importedBatches: { id: string; removable: number; [field: string]: unknown }[] =
    DEMO_IMPORT_HISTORY.map((batch) => ({ ...batch }));

  const me = () => {
    const base =
      session === 'member'
        ? DEMO_ME_MEMBER
        : session === 'viewer'
          ? DEMO_ME_VIEWER
          : session === 'no-household'
            ? DEMO_ME_NO_HOUSEHOLD
            : DEMO_ME;
    return ownPreferences && base.household
      ? { ...base, household: { ...base.household, ...ownPreferences } }
      : base;
  };

  /**
   * The console's settings, as state this run can move.
   *
   * Kept for the same reason the recorded occurrences are: the page re-reads after saving, and a
   * mock that forgot would show a switch springing back in front of the person who just moved it.
   * `passwordLoginLocked` is absent on purpose and derived below — see DEMO_INSTANCE_SETTINGS.
   */
  const adminSettings: AdminSettingsState = { ...DEMO_INSTANCE_SETTINGS, ...options.adminSettings };
  /** The member's calendar link, if made in this run: never a real token. */
  let calendarFeed: {
    id: string;
    createdAt: string;
    lastUsedAt: string | null;
    includeAmounts: boolean;
  } | null = options.calendarFeed ?? null;

  /** What another administrator saved first, held until the next PATCH asks for it. */
  let foreignChange: Partial<AdminSettingsState> | null = options.adminConflict ?? null;

  /** The Travel Card's page, moved by Pay from, a logged charge and Add to debt plan. */
  const card = structuredClone(DEMO_CARD);
  /** The Travel Card's cash back, moved by Record cash back, Undo and the rate. */
  const cashBackMode = options.cashBack ?? 'unsupported';
  const movesMode = options.moves ?? 'unsupported';
  const moves = structuredClone(DEMO_MOVES) as typeof DEMO_MOVES;
  // As the server sums them (ADR-0079): what went in and came out after the range's first day; the
  // cash line moves with each, so the value follows and the growth stays what the market did.
  // Ten-thousandths as BigInt, never a float.
  const units = (text: string) => {
    const [whole, part = ''] = text.split('.');
    return BigInt(whole) * 10000n + BigInt((part + '0000').slice(0, 4));
  };
  const text4 = (value: bigint) => {
    const sign = value < 0n ? '-' : '';
    const abs = value < 0n ? -value : value;
    return `${sign}${abs / 10000n}.${(abs % 10000n).toString().padStart(4, '0')}`;
  };
  const resumMoves = () => {
    const counted = moves.moves.filter((one) => one.date > moves.from);
    const sum = (kind: string) =>
      counted.filter((one) => one.kind === kind).reduce((all, one) => all + units(one.amount), 0n);
    const putIn = sum('CONTRIBUTION');
    const takenOut = sum('WITHDRAWAL');
    const net = putIn - takenOut - (units(DEMO_MOVES.putIn) - units(DEMO_MOVES.takenOut));
    const valueAtEnd = units(DEMO_MOVES.valueAtEnd) + net;
    moves.putIn = text4(putIn);
    moves.takenOut = text4(takenOut);
    moves.valueAtEnd = text4(valueAtEnd);
    moves.growth = text4(valueAtEnd - units(moves.valueAtStart) - (putIn - takenOut));
  };
  const rulesMode = options.rules ?? 'unsupported';
  const billMatchesMode = options.billMatches ?? 'unsupported';
  let billMatches = structuredClone(DEMO_BILL_MATCHES);
  const statementNames = structuredClone(DEMO_STATEMENT_NAMES);
  let rules = (rulesMode === 'empty' ? [] : structuredClone(DEMO_RULES)) as Record<
    string,
    unknown
  >[];
  let ruleBankRows = rulesMode === 'demo' ? structuredClone(DEMO_RULE_BANK_ROWS) : [];
  /** `GET /api/rules/overview`, from the state each kind's own routes change. */
  const rulesOverview = () => ({
    recentDays: 90,
    categorise: rules.map((rule) => ({
      rule,
      recent: DEMO_RULE_RECENT[rule['id'] as string] ?? { count: 0, latest: null },
    })),
    // The bill-matches state, so an edit through the bill's own names shows; plus a second bill.
    bills:
      rulesMode === 'empty'
        ? []
        : Object.entries({ ...statementNames, ...DEMO_RULE_EXTRA_NAMES }).flatMap(
            ([billId, names]) =>
              DEMO_RULE_BILLS[billId]
                ? names.map((name) => ({ ...DEMO_RULE_BILLS[billId], ...name, billId }))
                : [],
          ),
    bankRows: ruleBankRows,
    bankRowsMore: 0,
  });
  let billSuggestions = structuredClone(DEMO_BILL_SUGGESTIONS) as Record<string, unknown>[];
  const rulesPage = () => ({
    content: rules,
    page: 0,
    size: Math.max(rules.length, 1),
    totalElements: rules.length,
    totalPages: 1,
  });
  const cashBack = structuredClone(DEMO_CASH_BACK) as {
    thisYear: string;
    rate: string | null;
    estimateThisMonth: string | null;
    purchasesThisMonth: string;
    recent: Record<string, unknown>[];
  };
  const cashBackReport = structuredClone(DEMO_CASH_BACK_REPORT);
  const payACard = options.payACard ?? 'unsupported';
  const cardExtras = options.cardExtras === 'demo';
  const moneyFollows = options.moneyFollows === 'demo';
  let claimAsks: unknown[] = moneyFollows ? [structuredClone(CLAIM_ASK)] : [];
  let heldAsks: unknown[] = options.heldAsks === 'demo' ? [structuredClone(HELD_ASK)] : [];
  let cardPaymentAsks: unknown[] = moneyFollows ? [structuredClone(CARD_PAYMENT_ASK)] : [];
  /** What each card payment counts toward a planned extra in this run (#172), by transfer. */
  const counted = new Map<string, { plannedExtraId: string; month: string; part: string }>();
  let cardAsks: unknown[] = cardExtras ? [structuredClone(CARD_EXTRA_ASK)] : [];
  const cardUsage = options.cardUsage ?? 'unsupported';
  let thresholds = { ...DEFAULT_THRESHOLDS };
  if (cardUsage === 'full') {
    card.owed = FULL_TRAVEL_OWED;
    card.utilization = usageOf(FULL_TRAVEL_OWED, '5000.00', DEFAULT_THRESHOLDS).utilization;
  }
  /** The Travel Card's usage as it now stands, or nothing on a server that has none. */
  const travelUsage = () =>
    card.creditLimit === null ? null : usageOf(card.owed, card.creditLimit, thresholds);
  const householdUsage = () => {
    const travel = travelUsage();
    const cards = travel ? [{ accountId: card.accountId, archived: false, usage: travel }] : [];
    if (cardUsage === 'full' && payACard === 'demo') {
      cards.push({
        accountId: FULL_SECOND_CARD.accountId,
        archived: false,
        usage: usageOf(FULL_SECOND_CARD.owed, FULL_SECOND_CARD.creditLimit, thresholds),
      });
    }
    const owed = cards.reduce((sum, one) => plus(sum, one.usage.owed), '0.00');
    const limit = cards.reduce((sum, one) => plus(sum, one.usage.creditLimit), '0.00');
    return {
      thresholds,
      cards,
      totals:
        cards.length === 0
          ? []
          : [{ usage: usageOf(owed, limit, thresholds), cardCount: cards.length }],
    };
  };
  /** Correct balance: the rows recorded in this run, newest first, and each account's balance. */
  const corrections: Record<string, unknown>[] = [];
  /** The date of each transaction a candidates list offered, so linking one paid it that day. */
  const offeredDates = new Map<string, string>();
  const correctedBalance = new Map<string, bigint>();
  /** Over by and tips: the tips this page has dismissed. */
  const dismissedTips = new Set<string>();
  const moveBalance = (accountId: string, by: bigint) => {
    const account = DEMO_ACCOUNTS.find((one) => one.id === accountId);
    if (account) {
      correctedBalance.set(
        accountId,
        (correctedBalance.get(accountId) ?? cents(account.balance)) + by,
      );
    }
  };
  const withCorrectedBalance = <T extends { id: string; balance: string }>(row: T): T => {
    const set = correctedBalance.get(row.id);
    return set === undefined ? row : { ...row, balance: fromCents(set) };
  };
  /** Pay a card, once the Travel Card's page has been moved by a payment in this run. */
  const amexCard = structuredClone(AMEX_CARD);
  /** What this run paid into each card, so the card page's *Paid this month* follows it. */
  let paidNow = 0n;
  /** Cards the check-in no longer asks about, because this run paid them. */
  const cardsPaid = new Set<string>();
  if (payACard === 'demo') {
    (card.payments as unknown[]).unshift({ ...LUMP_SUM_PAYMENT });
  }
  const travelPage = () => {
    const page =
      payACard === 'demo'
        ? {
            ...card,
            ...TRAVEL_CARD_FIGURES,
            paidThisMonth: fromCents(cents(TRAVEL_CARD_FIGURES.paidThisMonth) + paidNow),
          }
        : card;
    const used = cardUsage === 'unsupported' ? page : { ...page, usage: travelUsage() };
    if (!cardExtras) {
      return used;
    }
    return {
      ...used,
      paysDebtId: TRAVEL_PAYS_DEBT,
      payments: (used.payments as { transferGroupId: string }[]).map((one) => ({
        ...one,
        plannedExtra: counted.get(one.transferGroupId) ?? null,
      })),
    };
  };
  /** The Bills step with the cards still to ask about; every other step as it was. */
  const withCardQuestions = (week: unknown): unknown => {
    if (typeof week !== 'object' || week === null) {
      return week;
    }
    const steps = (week as { steps?: { step: string; income?: unknown[] | null }[] }).steps ?? [];
    const oneTime = DEMO_CHECK_IN_ONE_TIME_INCOME;
    return {
      ...week,
      steps: steps.map((one) => {
        if (payACard === 'demo' && one.step === 'BILLS') {
          return { ...one, cardsDue: CARDS_DUE.filter((due) => !cardsPaid.has(due.accountId)) };
        }
        // The week's own income line for the one-time garage sale: expected, not yet received.
        if (options.oneTime === 'check-in' && Array.isArray(one.income)) {
          return {
            ...one,
            income: [
              ...one.income,
              {
                incomeSourceId: oneTime.id,
                name: oneTime.name,
                expectedDate: oneTime.date,
                expected: { amount: oneTime.amount, currency: 'USD' },
                received: false,
                receivedAmount: null,
                transactionId: null,
                date: null,
                actual: null,
                accountId: oneTime.accountId,
                accountName: oneTime.accountName,
                accountLastFour: null,
              },
            ],
          };
        }
        return one;
      }),
    };
  };

  /** The server's rule, not a setting: nothing may hide password login until a provider works. */
  const passwordLoginLocked = (): boolean =>
    !adminSettings.oidcEnabled || adminSettings.oidcOwnerLoginAt === null;

  const settingsResponse = (): Record<string, unknown> => ({
    ...adminSettings,
    passwordLoginLocked: passwordLoginLocked(),
  });

  /** The server's issuer rule: https anywhere, or http on this machine. */
  const usableIssuer = (value: string): boolean => {
    try {
      const parsed = new URL(value.trim());
      return (
        parsed.protocol === 'https:' ||
        (parsed.protocol === 'http:' &&
          ['localhost', '127.0.0.1', '[::1]'].includes(parsed.hostname))
      );
    } catch {
      return false;
    }
  };

  const applySettingsPatch = (sent: Record<string, unknown>): void => {
    for (const flag of [
      'registrationOpen',
      'passwordLoginEnabled',
      'oidcEnabled',
      'oidcProvisioningEnabled',
      'metalPricesEnabled',
      'securityPricesEnabled',
      'housePriceIndexEnabled',
      'vinLookupEnabled',
      'notificationsEnabled',
      'calendarFeedsEnabled',
      'bankConnectionsEnabled',
    ] as const) {
      if (typeof sent[flag] === 'boolean') adminSettings[flag] = sent[flag];
    }
    if (Array.isArray(sent['notificationsLanHosts'])) {
      adminSettings.notificationsLanHosts = (sent['notificationsLanHosts'] as unknown[])
        .map((entry) => String(entry).trim().toLowerCase())
        .filter((entry, index, all) => entry !== '' && all.indexOf(entry) === index);
    }
    // Off ends every link, as `AdminService` does (ADR-0075).
    if (sent['calendarFeedsEnabled'] === false) calendarFeed = null;
    for (const text of ['oidcIssuerUri', 'oidcClientId', 'timeZone'] as const) {
      if (typeof sent[text] === 'string') adminSettings[text] = sent[text];
    }
    // The secret is the one field whose PRESENCE is the message: present and blank CLEARS the
    // stored one, absent leaves it alone (`AdminRequests.oidcClientSecretChange`). Modelled here
    // because it is the behaviour the console's secret field exists to avoid tripping over, and a
    // mock that ignored the field would let that defect pass a green run.
    if (Object.hasOwn(sent, 'oidcClientSecret')) {
      adminSettings.oidcClientSecretSet = String(sent['oidcClientSecret'] ?? '').trim() !== '';
      // ADR-0034: a changed credential is an unproven credential, so the proof goes and password
      // login comes back — the same thing `configureOidc` does for a changed issuer. The mock has
      // to carry this or the console would be developed against a server that is quieter than the
      // real one, and "rotate the secret" would look like a change with no consequences.
      //
      // Sent-and-different is the closest this mock can get: it never holds the secret itself,
      // only whether one is set. A spec that re-sends the identical secret would see a reset here
      // and not on the server. No spec does, and the console only sends the field when somebody
      // typed into an empty box — but it is a divergence, so it is written down rather than left
      // for somebody to discover.
      Object.assign(adminSettings, { oidcOwnerLoginAt: null, passwordLoginEnabled: true });
    }
    if (sent['oidcEnabled'] === false) {
      // `InstanceSettings.disableOidc`: the provider's configuration is cleared and password login
      // comes back on, so nobody is left without a way in. The request says only `oidcEnabled`.
      Object.assign(adminSettings, {
        oidcIssuerUri: null,
        oidcClientId: null,
        oidcClientSecretSet: false,
        oidcProvisioningEnabled: false,
        oidcOwnerLoginAt: null,
        passwordLoginEnabled: true,
      });
    }
    adminSettings.version += 1;
    adminSettings.updatedAt = SETTINGS_SAVED_AT;
  };

  // A member's notification settings (#152), per page so a write shows on read-back.
  const notificationMode = options.notifications ?? 'unset';
  const notificationSettings = { ...DEMO_NOTIFICATION_SETTINGS };
  if (notificationMode === 'off') {
    Object.assign(notificationSettings, { available: false, instanceEnabled: false });
  }
  if (notificationMode === 'saved' || notificationMode === 'failing') {
    Object.assign(notificationSettings, {
      destination: { kind: 'NTFY', host: 'ntfy.example.org', tokenSaved: true },
      billsDue: true,
      debtPaymentsDue: true,
      bankSync: true,
      systemHealth: true,
      lastSuccessAt: '2026-06-01T08:00:00Z',
      version: 1,
    });
  }
  if (notificationMode === 'failing') {
    Object.assign(notificationSettings, {
      lastFailureAt: '2026-06-01T09:00:00Z',
      lastFailure: 'REJECTED',
      lastFailureStatus: 401,
      retryAfter: '2026-06-01T09:15:00Z',
    });
  }

  // Admin → Logs: the entries are fixed, the settings change with each write on this page.
  const logState: LogState = {
    entries: options.logs === 'empty' ? [] : DEMO_LOG_ENTRIES,
    settings: structuredClone(DEMO_LOG_SETTINGS),
  };
  if (options.logs === 'empty') {
    logState.settings.changes = [];
    logState.settings.storage = {
      ...logState.settings.storage,
      rows: 0,
      oldestAt: null,
      bytes: 8_192,
    };
  }

  await page.route('**/api/**', async (route: Route) => {
    const url = new URL(route.request().url());
    const method = route.request().method();
    const body = readBody(route);
    calls.push({
      method,
      path: url.pathname,
      headers: route.request().headers(),
      body,
      query: Object.fromEntries(url.searchParams),
    });

    const at = `${method} ${url.pathname}`;
    const field = (name: string): unknown =>
      typeof body === 'object' && body !== null
        ? (body as Record<string, unknown>)[name]
        : undefined;

    // ---- notifications (#152, ADR-0074) ------------------------------------------------------
    // The URL, topic and token are taken in and never answered back: only the kind and the host.
    if (at === 'GET /api/notification-settings') {
      // The list is the administrator's: members are not shown it.
      return json(route, 200, {
        ...notificationSettings,
        lanHosts: session === 'owner' ? adminSettings.notificationsLanHosts : [],
      });
    }
    if (at === 'PATCH /api/notification-settings') {
      for (const flag of [
        'billsDue',
        'debtPaymentsDue',
        'bankSync',
        'systemHealth',
        'includeDetails',
      ] as const) {
        if (typeof field(flag) === 'boolean') notificationSettings[flag] = field(flag) as boolean;
      }
      if (typeof field('leadDays') === 'number') {
        notificationSettings.leadDays = field('leadDays') as number;
      }
      notificationSettings.version += 1;
      return json(route, 200, notificationSettings);
    }
    if (at === 'PUT /api/notification-settings/destination') {
      const kind = field('kind') === 'WEBHOOK' ? 'WEBHOOK' : 'NTFY';
      const typed = String(kind === 'NTFY' ? field('serverUrl') : field('webhookUrl'));
      let host = 'ntfy.example.org';
      try {
        host = new URL(typed).host;
      } catch {
        // The real server would refuse it; the screen only needs a host to show.
      }
      const keep = field('keepToken') === true && notificationSettings.destination?.tokenSaved;
      notificationSettings.destination = {
        kind,
        host,
        tokenSaved: kind === 'NTFY' && (typeof field('token') === 'string' || keep === true),
      };
      if (notificationSettings.version === 0) {
        Object.assign(notificationSettings, {
          billsDue: true,
          debtPaymentsDue: true,
          bankSync: true,
        });
      }
      Object.assign(notificationSettings, {
        lastSuccessAt: null,
        lastFailureAt: null,
        lastFailure: null,
        lastFailureStatus: null,
        retryAfter: null,
      });
      notificationSettings.version += 1;
      return json(route, 200, notificationSettings);
    }
    if (at === 'DELETE /api/notification-settings/destination') {
      notificationSettings.destination = null;
      notificationSettings.version += 1;
      return json(route, 200, notificationSettings);
    }
    if (at === 'POST /api/notification-settings/test') {
      Object.assign(notificationSettings, { lastSuccessAt: SETTINGS_SAVED_AT });
      return json(route, 200, { delivered: true, failure: null, status: null });
    }

    // ---- statement names (#163) ---------------------------------------------------------------
    if (
      /^\/api\/(bill-matches|statement-names)(\/|$)/.test(url.pathname) ||
      /^\/api\/bills\/[^/]+\/statement-names(\/[^/]+)?$/.test(url.pathname)
    ) {
      if (billMatchesMode === 'unsupported') {
        return json(
          route,
          404,
          { status: 404, code: 'request-rejected', title: 'Request rejected' },
          'application/problem+json',
        );
      }
      if (session === 'viewer' && method !== 'GET' && !url.pathname.endsWith('/preview')) {
        return json(
          route,
          403,
          { status: 403, code: 'read-only-role', title: 'Read-only role' },
          'application/problem+json',
        );
      }
      if (at === 'GET /api/bill-matches') {
        const inbox = cardExtras ? { ...billMatches, cardExtras: cardAsks } : billMatches;
        const asked = options.heldAsks === 'demo' ? { ...inbox, heldAsks } : inbox;
        return json(route, 200, moneyFollows ? { ...asked, claimAsks, cardPaymentAsks } : asked);
      }
      // "Record it on Car loan?" (#176): Yes returns the payment it logged; No records nothing.
      const heldAnswer = /^\/api\/bill-matches\/held\/([^/]+)\/(record|leave)$/.exec(url.pathname);
      if (heldAnswer && method === 'POST' && options.heldAsks === 'demo') {
        heldAsks = (heldAsks as (typeof HELD_ASK)[]).filter(
          (one) => one.occurrenceId !== heldAnswer[1],
        );
        return heldAnswer[2] === 'record'
          ? json(route, 200, { paymentId: 'pay-car-0805' })
          : route.fulfill({ status: 204 });
      }
      // "Was your payment on the 28th the 5th's?" (#176): either answer takes the question away.
      const claimed = /^\/api\/bill-matches\/claims\/([^/]+)\/(yes|no)$/.exec(url.pathname);
      if (claimed && method === 'POST' && moneyFollows) {
        claimAsks = (claimAsks as (typeof CLAIM_ASK)[]).filter(
          (one) => one.occurrenceId !== claimed[1],
        );
        return claimed[2] === 'yes' ? route.fulfill({ status: 204 }) : json(route, 201, {});
      }
      if (at === 'POST /api/statement-names/preview')
        return json(route, 200, DEMO_STATEMENT_PREVIEW);
      const named = /^\/api\/bills\/([^/]+)\/statement-names$/.exec(url.pathname);
      // One name changed or removed alone (#196, the Rules page); the bill's others untouched.
      const oneName = /^\/api\/bills\/([^/]+)\/statement-names\/([^/]+)$/.exec(url.pathname);
      if (oneName) {
        const [, billId, nameId] = oneName;
        const names = statementNames[billId] ?? [];
        if (!names.some((one) => one['id'] === nameId)) {
          return problem(route, DEMO_PROBLEMS.notFound);
        }
        if (method === 'DELETE') {
          statementNames[billId] = names.filter((one) => one['id'] !== nameId);
          return route.fulfill({ status: 204 });
        }
        const changed = {
          id: `${nameId}-edited`,
          accountId: null,
          accountName: null,
          ...(body as Record<string, unknown>),
        };
        statementNames[billId] = names.map((one) => (one['id'] === nameId ? changed : one));
        return json(route, 200, changed);
      }
      if (named && method === 'GET') {
        return json(route, 200, { names: statementNames[named[1]] ?? [] });
      }
      if (named && method === 'PUT') {
        const sent = (field('names') as Record<string, unknown>[] | undefined) ?? [];
        statementNames[named[1]] = sent.map((one, index) => ({
          id: `name-new-${index + 1}`,
          accountId: null,
          accountName: null,
          ...one,
        }));
        return json(route, 200, { names: statementNames[named[1]] });
      }
      if (named && method === 'POST') {
        return json(route, 201, {
          name: {
            id: 'name-new',
            matchKind: 'EXACT',
            matchText: field('matchText'),
            accountId: null,
            accountName: null,
          },
          decided: 'MARKED',
        });
      }
      const answered = /^\/api\/bill-matches\/([^/]+)\/(undo|mark-paid|not-this-bill)$/.exec(
        url.pathname,
      );
      if (answered) {
        billMatches = {
          ...billMatches,
          marked: billMatches.marked.filter((one) => one.id !== answered[1]),
          asks: billMatches.asks.filter((one) => one.id !== answered[1]),
        };
        billMatches.asksTotal = billMatches.asks.length;
        return route.fulfill({ status: 204 });
      }
      if (at === 'POST /api/bill-matches/reviewed') {
        billMatches = { ...billMatches, marked: [] };
        return route.fulfill({ status: 204 });
      }
      return problem(route, DEMO_PROBLEMS.notFound);
    }

    // ---- Needs you's counts (0.9.0) -----------------------------------------------------------
    if (at === 'GET /api/needs-you/summary') {
      if (!options.needsYouSummary) {
        return json(
          route,
          404,
          { status: 404, code: 'request-rejected', title: 'Request rejected' },
          'application/problem+json',
        );
      }
      return json(route, 200, options.needsYouSummary);
    }

    // ---- rules (#97) and "Looks like a bill" (#98) --------------------------------------------
    if (/^\/api\/(rules|rule-runs|bill-suggestions)(\/|$)/.test(url.pathname)) {
      if (rulesMode === 'unsupported') {
        return json(
          route,
          404,
          { status: 404, code: 'request-rejected', title: 'Request rejected' },
          'application/problem+json',
        );
      }
      if (session === 'viewer' && method !== 'GET') {
        return json(
          route,
          403,
          { status: 403, code: 'read-only-role', title: 'Read-only role' },
          'application/problem+json',
        );
      }
      if (at === 'GET /api/rules') return json(route, 200, rulesPage());
      if (at === 'GET /api/rules/overview') return json(route, 200, rulesOverview());
      if (at === 'GET /api/rules/summary') {
        const overview = rulesOverview();
        const count = rules.length + overview.bills.length + ruleBankRows.length;
        return json(route, 200, { listed: count > 0, count });
      }
      if (at === 'PUT /api/rules/order') {
        const ids = (field('ids') as string[] | undefined) ?? [];
        rules = ids.map((id, position) => ({
          ...(rules.find((one) => one['id'] === id) ?? {}),
          position,
        }));
        return json(route, 200, rulesPage());
      }
      if (at === 'POST /api/rules') {
        const created = {
          ...DEMO_RULES[0],
          id: `rule-new-${rules.length + 1}`,
          position: -1,
          matchKind: field('matchKind'),
          matchText: field('matchText'),
          categoryId: field('categoryId') ?? null,
          categoryName: field('categoryId') ? 'Groceries' : null,
          renameTo: field('renameTo') ?? null,
          accountId: field('accountId') ?? null,
          amountMin: field('amountMin') ?? null,
          amountMax: field('amountMax') ?? null,
        };
        rules = [created, ...rules];
        return json(route, 201, created);
      }
      const ruleAction = /^\/api\/rules\/([^/]+)(?:\/(apply-preview|apply))?$/.exec(url.pathname);
      if (ruleAction && ruleAction[2] === 'apply-preview') {
        return json(route, 200, DEMO_RULE_APPLY_PREVIEW);
      }
      if (ruleAction && ruleAction[2] === 'apply') {
        const run = {
          id: 'run-0001',
          filed: DEMO_RULE_APPLY_PREVIEW.count,
          createdAt: '2026-08-20T12:00:00Z',
        };
        rules = rules.map((one) => (one['id'] === ruleAction[1] ? { ...one, lastRun: run } : one));
        return json(route, 200, run);
      }
      if (ruleAction && method === 'DELETE') {
        rules = rules.filter((one) => one['id'] !== ruleAction[1]);
        return route.fulfill({ status: 204 });
      }
      if (ruleAction && method === 'PATCH') {
        const edited = {
          ...(rules.find((one) => one['id'] === ruleAction[1]) ?? {}),
          ...(body as object),
        };
        rules = rules.map((one) => (one['id'] === ruleAction[1] ? edited : one));
        return json(route, 200, edited);
      }
      if (/^\/api\/rule-runs\/[^/]+\/undo$/.test(url.pathname)) {
        rules = rules.map((one) => ({ ...one, lastRun: null }));
        return json(route, 200, { restored: DEMO_RULE_APPLY_PREVIEW.count, leftAlone: 0 });
      }
      if (at === 'GET /api/bill-suggestions') {
        return json(route, 200, {
          content: billSuggestions,
          page: 0,
          size: Math.max(billSuggestions.length, 1),
          totalElements: billSuggestions.length,
          totalPages: 1,
        });
      }
      if (
        at === 'POST /api/bill-suggestions/dismissals' ||
        at === 'POST /api/bill-suggestions/links'
      ) {
        billSuggestions = billSuggestions.filter((one) => one['payeeId'] !== field('payeeId'));
        return route.fulfill({ status: 204 });
      }
      const undismissed = /^\/api\/bill-suggestions\/dismissals\/([^/]+)$/.exec(url.pathname);
      if (undismissed && method === 'DELETE') {
        const back = DEMO_BILL_SUGGESTIONS.find((one) => one.payeeId === undismissed[1]);
        if (back && !billSuggestions.some((one) => one['payeeId'] === back.payeeId)) {
          billSuggestions = [structuredClone(back), ...billSuggestions];
        }
        return route.fulfill({ status: 204 });
      }
      return problem(route, DEMO_PROBLEMS.notFound);
    }

    // ---- the Planner (#54, ADR-0061) --------------------------------------------------------
    // Registered first, ahead of the real bills, income and envelopes it also reads, so a write
    // changes what the screen reads back.
    const planned = planner.handle(method, url.pathname, url.searchParams, body);
    if (planned) {
      return planned.status === 204
        ? route.fulfill({ status: 204 })
        : json(
            route,
            planned.status,
            planned.body,
            planned.status >= 400 ? 'application/problem+json' : 'application/json',
          );
    }
    // ---- setup and sign-in ----------------------------------------------------------------
    if (at === 'GET /api/setup/status') {
      return json(route, 200, { ...(DEMO_API['/api/setup/status'] as object), setupComplete });
    }
    if (at === 'POST /api/setup/first-user') {
      setupComplete = true;
      return json(route, 201, {
        userId: DEMO_USER.id,
        email: field('email'),
        displayName: field('displayName'),
        householdId: DEMO_HOUSEHOLD.id,
        householdName: field('householdName'),
        baseCurrency: field('baseCurrency'),
      });
    }
    if (at === 'GET /api/auth/me') {
      return session === 'anonymous'
        ? problem(route, DEMO_PROBLEMS.notAuthenticated)
        : json(route, 200, me());
    }
    if (at === 'POST /api/auth/login') {
      // The fixture password for "wrong" — anything else signs in. Never a real credential.
      if (field('password') === 'wrong-password') {
        return problem(route, DEMO_PROBLEMS.authenticationFailed);
      }
      session = 'owner';
      return json(route, 200, DEMO_ME);
    }
    if (at === 'POST /api/auth/password') {
      // As the server does: every session of this person ends, this one included.
      session = 'anonymous';
      return route.fulfill({ status: 204 });
    }
    if (at === 'POST /api/auth/logout') {
      const was = session;
      session = 'anonymous';
      return was === 'anonymous'
        ? problem(route, DEMO_PROBLEMS.notAuthenticated)
        : route.fulfill({ status: 204 });
    }

    // ---- the member's own calendar link (ADR-0075) ----------------------------------------
    // Any role may use these. The link is answered once, at creation, as the server does.
    if (url.pathname === '/api/calendar-feeds' || url.pathname.startsWith('/api/calendar-feeds/')) {
      if (session === 'anonymous') {
        return problem(route, DEMO_PROBLEMS.notAuthenticated);
      }
      if (at === 'GET /api/calendar-feeds') {
        return json(route, 200, {
          available: adminSettings.calendarFeedsEnabled,
          feeds: calendarFeed ? [calendarFeed] : [],
        });
      }
      if (at === 'POST /api/calendar-feeds') {
        if (!adminSettings.calendarFeedsEnabled) {
          return json(route, 409, {
            status: 409,
            code: 'calendar-feeds-off',
            title: 'Calendar links are not turned on for this server',
            correlationId: 'demo-correlation',
          });
        }
        calendarFeed = {
          id: 'cal-0001',
          createdAt: '2026-08-14T09:12:00Z',
          lastUsedAt: null,
          includeAmounts: field('includeAmounts') === true,
        };
        return json(route, 201, { ...calendarFeed, path: `/cal/${DEMO_CALENDAR_TOKEN}.ics` });
      }
      if (method === 'DELETE' && calendarFeed && url.pathname.endsWith(`/${calendarFeed.id}`)) {
        calendarFeed = null;
        return route.fulfill({ status: 204 });
      }
      return problem(route, DEMO_PROBLEMS.notFound);
    }

    // ---- the instance an operator runs ----------------------------------------------------
    // Administrator-only, and that is enforced here rather than assumed: the console hides its
    // link and the guard refuses the route, but `403 not-instance-admin` is the control (ADR-0029),
    // so the mock answers one. Nothing here carries a figure of anybody's money.
    if (url.pathname.startsWith('/api/admin/')) {
      if (session === 'anonymous') {
        return problem(route, DEMO_PROBLEMS.notAuthenticated);
      }
      if (!me().instanceAdmin) {
        return problem(route, DEMO_PROBLEMS.notInstanceAdmin);
      }
      if (at === 'GET /api/admin/instance') {
        return json(route, 200, DEMO_INSTANCE);
      }
      if (at === 'GET /api/admin/users') {
        return json(route, 200, {
          content: DEMO_ADMIN_ACCOUNTS,
          total: DEMO_ADMIN_ACCOUNTS.length,
        });
      }
      if (at === 'GET /api/admin/time-zones') {
        return json(route, 200, { content: DEMO_TIME_ZONES });
      }
      if (at === 'GET /api/admin/health') {
        const health =
          options.health === 'attention'
            ? DEMO_SYSTEM_HEALTH_ATTENTION
            : options.health === 'no-backup'
              ? DEMO_SYSTEM_HEALTH_NO_BACKUP
              : options.health === 'failed'
                ? DEMO_SYSTEM_HEALTH_FAILED
                : DEMO_SYSTEM_HEALTH;
        return json(route, 200, health);
      }
      // ---- logs (docs/features/logs.md) -------------------------------------------------------
      if (url.pathname.startsWith('/api/admin/logs')) {
        return answerLogs(route, method, url, field, logState);
      }
      if (at === 'GET /api/admin/settings') {
        return json(route, 200, settingsResponse());
      }
      if (at === 'PATCH /api/admin/settings') {
        // Somebody else saved first. Their change is applied and this one refused, which is the
        // order that matters: the console re-reads afterwards, and that re-read is the only way it
        // can name the settings that moved.
        if (foreignChange) {
          Object.assign(adminSettings, foreignChange, {
            version: adminSettings.version + 1,
            updatedAt: SETTINGS_SAVED_AT,
          });
          foreignChange = null;
          return problem(route, DEMO_PROBLEMS.staleVersion);
        }
        if (field('version') !== adminSettings.version) {
          return problem(route, DEMO_PROBLEMS.staleVersion);
        }
        // The two refusals the console is written around, answered rather than assumed away: the
        // database refuses to hide password login until a provider has been proved to work, and an
        // issuer that is not https (or http on this machine) is a validation failure naming itself.
        if (field('passwordLoginEnabled') === false && passwordLoginLocked()) {
          return problem(route, DEMO_PROBLEMS.passwordLoginLocked);
        }
        if (
          typeof field('oidcIssuerUri') === 'string' &&
          !usableIssuer(field('oidcIssuerUri') as string)
        ) {
          return problem(route, DEMO_PROBLEMS.invalidIssuerUri);
        }
        // On needs a usable key, as `AdminService` refuses it (ADR-0077).
        if (field('bankConnectionsEnabled') === true && !adminSettings.bankConnectionsConfigured) {
          return problem(route, DEMO_PROBLEMS.bankConnectionsNoKey);
        }
        applySettingsPatch(
          typeof body === 'object' && body !== null ? (body as Record<string, unknown>) : {},
        );
        return json(route, 200, settingsResponse());
      }
    }

    // ---- invitations ----------------------------------------------------------------------
    const accept = /^\/api\/invitations\/([^/]+)\/accept$/.exec(url.pathname);
    if (method === 'POST' && accept) {
      const token = decodeURIComponent(accept[1]);
      if (token === DEMO_TOKENS.unusable) return problem(route, DEMO_PROBLEMS.invitationUnusable);
      if (token === DEMO_TOKENS.newAccount && !field('password')) {
        return json(
          route,
          400,
          {
            type: 'https://budgetowl.app/errors/validation-failed',
            title: 'Validation failed',
            status: 400,
            code: 'validation-failed',
            params: { fields: ['displayName', 'password'] },
            correlationId: 'demo0000000000000000000000000008',
          },
          'application/problem+json',
        );
      }
      return json(route, 200, {
        householdId: DEMO_HOUSEHOLD.id,
        householdName: DEMO_HOUSEHOLD.name,
        role: 'MEMBER',
        userCreated: Boolean(field('password')),
        email: DEMO_INVITATION.email,
      });
    }
    if (at === 'POST /api/households/current/invitations') {
      return json(route, 201, {
        ...DEMO_INVITATION,
        email: field('email') ?? DEMO_INVITATION.email,
        role: field('role') ?? DEMO_INVITATION.role,
      });
    }

    // ---- accounts -------------------------------------------------------------------------
    // Enough of the real contract that a capture is honest: the default list hides archived rows,
    // every amount is a string (ADR-0006), and a write answers with an account rather than `ok`,
    // so the screen's own re-render is exercised instead of being skipped.
    if (at === 'GET /api/accounts') {
      const all = url.searchParams.get('includeArchived') === 'true';
      const listed = all ? DEMO_ACCOUNTS : DEMO_ACCOUNTS_ACTIVE;
      const withCard = (payACard === 'demo' ? [...listed, AMEX_ACCOUNT] : listed)
        .map((row) => withCorrectedBalance(row))
        .map((row) =>
          // `full`: the list says what the card page owes.
          cardUsage === 'full' && row.id === card.accountId
            ? { ...row, balance: `-${FULL_TRAVEL_OWED}` }
            : row,
        );
      // `oneUsdAccount`: Everyday Checking is the household's only open dollar account (#105).
      const rows = options.oneUsdAccount
        ? withCard.filter((account) => account.currency !== 'USD' || account.id === 'acc-0001')
        : withCard;
      return json(route, 200, {
        content: rows,
        page: 0,
        size: 50,
        totalElements: rows.length,
        totalPages: 1,
      });
    }
    if (at === 'POST /api/accounts') {
      return json(route, 201, {
        ...DEMO_ACCOUNTS[0],
        id: 'acc-0099',
        name: field('name') ?? 'New account',
        lastFour: field('lastFour') ?? null,
        type: field('type') ?? 'CHECKING',
        currency: field('currency') ?? DEMO_HOUSEHOLD.baseCurrency,
        openingBalance: field('openingBalance') ?? '0.00',
        balance: field('openingBalance') ?? '0.00',
        archived: false,
        version: 0,
      });
    }
    // ---- correct balance (#133) ------------------------------------------------------------
    const correctionRoute = /^\/api\/accounts\/([^/]+)\/balance-corrections(\/preview)?$/.exec(
      url.pathname,
    );
    if (correctionRoute && method === 'POST') {
      if (options.balanceCorrection !== 'demo') {
        return problem(route, DEMO_PROBLEMS.notFound);
      }
      const target = DEMO_ACCOUNTS.find((one) => one.id === correctionRoute[1]);
      if (!target) {
        return problem(route, DEMO_PROBLEMS.notFound);
      }
      const today = '2026-08-20';
      const asOf = String(field('asOf') ?? today);
      const stated = cents(String(field('statedBalance') ?? '0'));
      const current = correctedBalance.get(target.id) ?? cents(target.balance);
      // What the server works out; the mock does it so the screen is shown real-looking figures.
      const later = [...corrections, ...DEMO_TRANSACTIONS].filter(
        (one) => one['accountId'] === target.id && String(one['date']) > asOf,
      );
      const laterSum = later.reduce((sum, one) => sum + cents(String(one['amount'])), 0n);
      const balanceAsOf = current - laterSum;
      const difference = stated - balanceAsOf;
      const figures = {
        currency: target.currency,
        asOf,
        balanceAsOf: `${fromCents(balanceAsOf)}00`,
        statedBalance: `${fromCents(stated)}00`,
        difference: `${fromCents(difference)}00`,
        balance: `${fromCents(current + difference)}00`,
        laterEntries: later.length > 0,
      };
      if (correctionRoute[2]) {
        return json(route, 200, figures);
      }
      if (difference === 0n) {
        return json(
          route,
          422,
          { ...DEMO_PROBLEMS.notFound, status: 422, code: 'balance-already-matches' },
          'application/problem+json',
        );
      }
      const note = field('note');
      const row = {
        id: `txn-corr-${corrections.length + 1}`,
        accountId: target.id,
        accountName: target.name,
        date: asOf,
        amount: `${fromCents(difference)}00`,
        currency: target.currency,
        payeeId: null,
        payeeName: null,
        categoryId: null,
        categoryName: null,
        categoryParentName: null,
        note: typeof note === 'string' && note.trim() !== '' ? note.trim() : null,
        status: 'CLEARED',
        transfer: false,
        transferGroupId: null,
        balanceCorrection: true,
        createdAt: `${today}T12:00:00Z`,
        updatedAt: `${today}T12:00:00Z`,
        version: 0,
      };
      corrections.unshift(row);
      correctedBalance.set(target.id, current + difference);
      return json(route, 201, { ...figures, transaction: row });
    }

    const account = /^\/api\/accounts\/([^/]+)(?:\/(archive|unarchive))?$/.exec(url.pathname);
    if (account) {
      const found = DEMO_ACCOUNTS.find((one) => one.id === account[1]) ?? DEMO_ACCOUNTS[0];
      if (method === 'DELETE') {
        return route.fulfill({ status: 204 });
      }
      if (account[2]) {
        return json(route, 200, {
          ...found,
          archived: account[2] === 'archive',
          version: found.version + 1,
        });
      }
      if (method === 'PATCH') {
        // Only the properties the client actually sent, which is what PATCH means — and the one
        // place the three-way `lastFour` is visible: absent leaves it, null clears it (ADR-0028).
        const sent =
          typeof body === 'object' && body !== null ? (body as Record<string, unknown>) : {};
        const changes = { ...sent };
        delete changes['version'];
        const patched = { ...found, ...changes, version: found.version + 1 };
        return json(route, 200, { ...patched, balance: rebalanced(found, patched.openingBalance) });
      }
      return json(route, 200, found);
    }

    // ---- cash back (#148) --------------------------------------------------------------
    const cashBackPath =
      /^\/api\/accounts\/([^/]+)\/(cash-back|cash-back-rate)(?:\/([^/]+))?$/.exec(url.pathname);
    if (cashBackPath || at === 'GET /api/reports/cash-back') {
      if (cashBackMode === 'unsupported' || (cashBackPath && cashBackPath[1] !== card.accountId)) {
        return problem(route, DEMO_PROBLEMS.notFound);
      }
      if (!cashBackPath) {
        return json(route, 200, {
          ...cashBackReport,
          cards: cashBackReport.cards.map((one) => ({ ...one, thisYear: cashBack.thisYear })),
          totals: cashBackReport.totals.map((one) => ({ ...one, thisYear: cashBack.thisYear })),
        });
      }
      if (method === 'GET' && cashBackPath[2] === 'cash-back' && !cashBackPath[3]) {
        return json(route, 200, cashBack);
      }
      if (method === 'POST' && cashBackPath[2] === 'cash-back') {
        const amount = String(field('amount') ?? '0');
        const into = DEMO_ACCOUNTS.find((one) => one.id === field('depositAccountId'));
        const recorded = {
          id: `cb-new-${cashBack.recent.length + 1}`,
          cardAccountId: card.accountId,
          transactionId: 'txn-cb-new',
          date: String(field('date') ?? '2026-08-20'),
          amount: `${fromCents(cents(amount))}00`,
          currency: 'USD',
          accountId: into?.id ?? card.accountId,
          accountName: into?.name ?? card.name,
          statementCredit: into === undefined,
          recordedTransaction: field('bankMatchToken') === undefined,
          fromBank: field('bankMatchToken') !== undefined,
        };
        cashBack.recent = [recorded, ...cashBack.recent];
        cashBack.thisYear = `${fromCents(cents(cashBack.thisYear) + cents(amount))}00`;
        if (into === undefined) {
          card.owed = fromCents(cents(card.owed) - cents(amount));
        }
        return json(route, 201, recorded);
      }
      if (method === 'DELETE' && cashBackPath[3]) {
        const gone = cashBack.recent.find((one) => one['id'] === cashBackPath[3]);
        if (!gone) {
          return problem(route, DEMO_PROBLEMS.notFound);
        }
        cashBack.recent = cashBack.recent.filter((one) => one !== gone);
        cashBack.thisYear = `${fromCents(cents(cashBack.thisYear) - cents(String(gone['amount'])))}00`;
        return route.fulfill({ status: 204 });
      }
      if (method === 'PUT' && cashBackPath[2] === 'cash-back-rate') {
        const rate = field('rate') as string | null | undefined;
        if (!rate) {
          cashBack.rate = null;
          cashBack.estimateThisMonth = null;
        } else {
          // In thousandths of a percent and whole cents: no rate or amount goes through a double.
          const [whole, fraction = ''] = rate.split('.');
          const thousandths = BigInt(whole || '0') * 1000n + BigInt(`${fraction}000`.slice(0, 3));
          const estimate = (cents(cashBack.purchasesThisMonth) * thousandths + 50000n) / 100000n;
          cashBack.rate = `${whole}.${`${fraction}000`.slice(0, 3)}`;
          cashBack.estimateThisMonth = `${fromCents(estimate)}00`;
        }
        return json(route, 200, cashBack);
      }
    }

    // ---- credit usage (#64, #31) ----------------------------------------------------------
    if (at === 'GET /api/card-usage' || at === 'PUT /api/card-usage/thresholds') {
      if (cardUsage === 'unsupported') {
        return problem(route, DEMO_PROBLEMS.notFound);
      }
      if (method === 'GET') {
        return json(route, 200, householdUsage());
      }
      if (session === 'viewer') {
        return problem(route, DEMO_PROBLEMS.notAMember);
      }
      const asked = {
        warningsOn: Boolean(field('warningsOn')),
        notePercent: Number(field('notePercent')),
        warningPercent: Number(field('warningPercent')),
        highPercent: Number(field('highPercent')),
      };
      const outOfOrder =
        asked.warningPercent <= asked.notePercent
          ? 'warningPercent'
          : asked.highPercent <= asked.warningPercent
            ? 'highPercent'
            : null;
      if (outOfOrder) {
        return json(
          route,
          400,
          {
            title: 'Invalid',
            status: 400,
            code: 'validation-failed',
            params: { field: outOfOrder, reason: 'thresholds-out-of-order' },
          },
          'application/problem+json',
        );
      }
      thresholds = asked;
      return json(route, 200, thresholds);
    }

    // ---- a card's page -------------------------------------------------------------------
    // The Travel Card's items and payments (docs/features/money-flow.md, "Card items"). Pay from
    // pays the ticked items in full and the rest to the oldest, as the server does, so the page's
    // reload after a write shows what the write did. Any other account is not a card: 404.
    if (payACard === 'unsupported' && at === 'POST /api/card-payments') {
      // A server a release behind has no such route.
      return problem(route, DEMO_PROBLEMS.notFound);
    }
    // "Was this a payment to {card}?" (#176, G11): Yes is Pay a card with the bank's row, No stops
    // asking. Either takes the question away; the card's page is not changed by this mock.
    const fromRow = /^\/api\/card-payments\/from-row\/([^/]+)(\/not-a-card-payment)?$/.exec(
      url.pathname,
    );
    if (fromRow && method === 'POST' && moneyFollows) {
      if (session === 'viewer') {
        return json(
          route,
          403,
          { status: 403, code: 'read-only-role', title: 'Read-only role' },
          'application/problem+json',
        );
      }
      const asked = (cardPaymentAsks as (typeof CARD_PAYMENT_ASK)[]).find(
        (one) => one.transactionId === fromRow[1],
      );
      cardPaymentAsks = (cardPaymentAsks as (typeof CARD_PAYMENT_ASK)[]).filter(
        (one) => one.transactionId !== fromRow[1],
      );
      if (fromRow[2]) {
        return route.fulfill({ status: 204 });
      }
      // Pay a card's answer, with the transfer its Undo deletes.
      return json(route, 201, {
        groupId: null,
        total: asked?.amount ?? '0.0000',
        currency: asked?.currency ?? 'USD',
        payments: [
          {
            accountId: String(field('cardId') ?? ''),
            transferGroupId: `tg-from-row-${fromRow[1]}`,
            amount: asked?.amount ?? '0.0000',
            debtPaymentId: null,
            debtNotUpdated: null,
            billPaid: null,
          },
        ],
      });
    }
    // Its Undo: the card payment's transfer goes, the bank's row stays, so it is asked again.
    const fromRowUndo = /^\/api\/transfers\/tg-from-row-([^/]+)$/.exec(url.pathname);
    if (fromRowUndo && method === 'DELETE' && moneyFollows) {
      if (fromRowUndo[1] === CARD_PAYMENT_ASK.transactionId) {
        cardPaymentAsks = [...cardPaymentAsks, structuredClone(CARD_PAYMENT_ASK)];
      }
      return route.fulfill({ status: 204 });
    }
    // Undo of "Yes, that was it" (#176): the payment claims no date, so it is asked about again.
    const unclaimed = /^\/api\/debts\/([^/]+)\/payments\/([^/]+)\/claim$/.exec(url.pathname);
    if (unclaimed && method === 'DELETE' && moneyFollows) {
      if (unclaimed[2] === CLAIM_ASK.paymentId) {
        claimAsks = [...claimAsks, structuredClone(CLAIM_ASK)];
      }
      return route.fulfill({ status: 204 });
    }
    // Undo of "Yes, record it" (#176): the payment it logged goes, and the date is not asked again.
    if (
      method === 'DELETE' &&
      options.heldAsks === 'demo' &&
      url.pathname === `/api/debts/${HELD_ASK.debtId}/payments/pay-car-0805`
    ) {
      return route.fulfill({ status: 204 });
    }
    // A card payment toward a planned extra (#172): Needs you's answer and Stop counting this.
    const countExtra = /^\/api\/card-payments\/([^/]+)\/count-extra$/.exec(url.pathname);
    if (countExtra && cardExtras) {
      if (session === 'viewer') {
        return json(
          route,
          403,
          { status: 403, code: 'read-only-role', title: 'Read-only role' },
          'application/problem+json',
        );
      }
      const transfer = countExtra[1];
      if (method === 'POST') {
        const asked = (cardAsks as (typeof CARD_EXTRA_ASK)[]).find(
          (one) => one.transferGroupId === transfer,
        );
        if (!asked) {
          return json(
            route,
            409,
            { status: 409, code: 'conflict', title: 'Conflict' },
            'application/problem+json',
          );
        }
        if (field('count') === true) {
          counted.set(transfer, {
            plannedExtraId: asked.countExtra.plannedExtraId,
            month: asked.countExtra.month,
            part: asked.countExtra.amount,
          });
        }
        cardAsks = cardAsks.filter((one) => one !== asked);
        return route.fulfill({ status: 204 });
      }
      if (method === 'DELETE') {
        if (!counted.delete(transfer)) {
          return json(
            route,
            409,
            { status: 409, code: 'conflict', title: 'Conflict' },
            'application/problem+json',
          );
        }
        return route.fulfill({ status: 204 });
      }
    }
    if (payACard === 'demo') {
      if (at === `GET /api/accounts/${AMEX_ACCOUNT.id}/card`) {
        return json(route, 200, amexCard);
      }
      if (at === 'POST /api/card-payments') {
        const asked = ((field('cards') as { accountId: string; amount: string }[]) ?? []).map(
          (one) => ({ accountId: String(one.accountId), amount: String(one.amount) }),
        );
        const total = asked.reduce((sum, one) => sum + cents(one.amount), 0n);
        const from = DEMO_ACCOUNTS.find((one) => one.id === field('fromAccountId'));
        if (asked.length === 0 || asked.length > 5 || from === undefined) {
          return json(
            route,
            asked.length === 0 || asked.length > 5 ? 400 : 404,
            asked.length === 0 || asked.length > 5
              ? {
                  title: 'Invalid',
                  status: 400,
                  code: 'validation-failed',
                  params: { field: 'cards', reason: 'card-count' },
                }
              : DEMO_PROBLEMS.notFound,
            'application/problem+json',
          );
        }
        for (const one of asked) {
          if (one.accountId === card.accountId) {
            paidNow += cents(one.amount);
            card.owed = fromCents(cents(card.owed) - cents(one.amount));
            (card.payments as unknown[]).unshift({
              ...LUMP_SUM_PAYMENT,
              transferGroupId: 'tg-card-new-1',
              date: String(field('date') ?? PAY_A_CARD_TODAY),
              amount: one.amount,
              groupId: asked.length > 1 ? 'grp-new-0001' : null,
            });
          }
          cardsPaid.add(one.accountId);
        }
        const answer = lumpSumResponse(asked, fromCents(total));
        if (cardExtras) {
          // What Pay a card's toggle counted (#172), said in the answer and kept for the page.
          const sent =
            (field('cards') as { plannedExtraId?: string; plannedExtraPart?: string }[]) ?? [];
          answer.payments = answer.payments.map((one, index) => {
            const extra = sent[index]?.plannedExtraId;
            if (extra !== AUGUST_EXTRA) {
              return one;
            }
            const count = {
              plannedExtraId: extra,
              month: '2026-08',
              part: sent[index]?.plannedExtraPart ?? one.amount,
            };
            counted.set(one.transferGroupId, count);
            return { ...one, plannedExtra: count };
          });
        }
        return json(route, 201, answer);
      }
    }
    const cardPath = /^\/api\/accounts\/([^/]+)\/(card|card-payments|card-charges|debt)$/.exec(
      url.pathname,
    );
    if (cardPath) {
      if (cardPath[1] !== card.accountId) {
        return problem(route, DEMO_PROBLEMS.notFound);
      }
      if (method === 'GET' && cardPath[2] === 'card') {
        return json(route, 200, travelPage());
      }
      if (method === 'POST' && cardPath[2] === 'card-payments') {
        const amount = cents(String(field('amount') ?? '0'));
        const ticked = (field('itemIds') as string[] | undefined) ?? [];
        let left = amount;
        let paid = 0;
        for (const item of [
          ...card.items.filter((one) => ticked.includes(one.transactionId)),
          ...card.items.filter((one) => !ticked.includes(one.transactionId)),
        ]) {
          const owed = cents(item.owed);
          const part = owed < left ? owed : left;
          if (part <= 0n) break;
          item.owed = fromCents(owed - part);
          left -= part;
          paid += 1;
        }
        card.items = card.items.filter((one) => cents(one.owed) > 0n);
        card.unpaidCount = card.items.length;
        card.unpaidTotal = fromCents(card.items.reduce((sum, one) => sum + cents(one.owed), 0n));
        card.owed = fromCents(cents(card.owed) - amount);
        const from = DEMO_ACCOUNTS.find((one) => one.id === field('fromAccountId'));
        const payment = {
          transferGroupId: 'tg-card-0001',
          transactionId: 'txn-card-0001',
          date: (field('date') as string | undefined) ?? '2026-08-20',
          amount: fromCents(amount),
          currency: card.currency,
          fromAccountId: from?.id ?? 'acc-0001',
          fromAccountName: from?.name ?? 'Everyday Checking',
          itemsPaid: paid,
        };
        card.payments = [payment, ...card.payments];
        if (payACard === 'demo') {
          paidNow += amount;
          return json(route, 201, { ...payment, groupId: null, ...TRAVEL_CARD_EFFECTS });
        }
        return json(route, 201, payment);
      }
      if (method === 'POST' && cardPath[2] === 'card-charges') {
        const amount = (field('amount') as string | undefined) ?? '0';
        const charge = {
          transactionId: 'txn-charge-0001',
          date: (field('date') as string | undefined) ?? '2026-08-20',
          payeeName: null,
          note: null,
          charge: (field('kind') as string | undefined) ?? 'INTEREST',
          amount: `-${amount}`,
          owed: amount,
        };
        card.items = [...card.items, charge];
        card.unpaidCount = card.items.length;
        card.unpaidTotal = fromCents(cents(card.unpaidTotal) + cents(amount));
        card.owed = fromCents(cents(card.owed) + cents(amount));
        return json(route, 201, { ...DEMO_TRANSACTIONS[0], id: charge.transactionId });
      }
      if (method === 'POST' && cardPath[2] === 'debt') {
        card.debtId = 'deb-0001';
        return json(route, 201, DEMO_DEBT_DETAIL['deb-0001']);
      }
    }
    if (method === 'DELETE' && url.pathname === '/api/transfers/tg-card-0001') {
      card.payments = [];
      card.items = structuredClone(DEMO_CARD.items);
      card.unpaidCount = DEMO_CARD.unpaidCount;
      card.unpaidTotal = DEMO_CARD.unpaidTotal;
      card.owed = DEMO_CARD.owed;
      return route.fulfill({ status: 204 });
    }

    // ---- categories -----------------------------------------------------------------------
    // Enough of the real contract that a capture is honest: the tree arrives flat with a
    // `parentId`, the default list hides archived rows, and a write answers with a category so
    // the screen's own re-render is exercised rather than skipped.
    if (at === 'GET /api/categories') {
      const all = url.searchParams.get('includeArchived') === 'true';
      const rows = all ? DEMO_CATEGORIES : DEMO_CATEGORIES_ACTIVE;
      return json(route, 200, {
        content: rows,
        page: 0,
        size: 200,
        totalElements: rows.length,
        totalPages: 1,
      });
    }
    if (at === 'POST /api/categories') {
      const parentId = field('parentId') ?? null;
      const parent = DEMO_CATEGORIES.find((one) => one.id === parentId);
      return json(route, 201, {
        ...DEMO_CATEGORIES[0],
        id: 'cat-0099',
        name: field('name') ?? 'New category',
        // A child takes its parent's kind. The server decides this, so the mock must too, or a
        // capture would show a combination the real API cannot produce.
        kind: parent ? parent.kind : (field('kind') ?? 'EXPENSE'),
        parentId: parent ? parent.id : null,
        parentName: parent ? parent.name : null,
        archived: false,
        version: 0,
      });
    }
    const category = /^\/api\/categories\/([^/]+)(?:\/(archive|unarchive))?$/.exec(url.pathname);
    if (category) {
      const found = DEMO_CATEGORIES.find((one) => one.id === category[1]) ?? DEMO_CATEGORIES[0];
      if (method === 'DELETE') {
        // 204, and no transaction is touched: the server nulls their category_id instead.
        return route.fulfill({ status: 204 });
      }
      if (category[2]) {
        return json(route, 200, {
          ...found,
          archived: category[2] === 'archive',
          version: found.version + 1,
        });
      }
      if (method === 'PATCH') {
        const sent =
          typeof body === 'object' && body !== null ? (body as Record<string, unknown>) : {};
        const changes = { ...sent };
        delete changes['version'];
        // The three-way `parentId` is visible here: absent leaves the parent, null promotes it to
        // the top level, an id moves it.
        const parentId =
          'parentId' in changes ? (changes['parentId'] as string | null) : found.parentId;
        const parent = DEMO_CATEGORIES.find((one) => one.id === parentId);
        return json(route, 200, {
          ...found,
          ...changes,
          parentId: parent ? parent.id : null,
          parentName: parent ? parent.name : null,
          version: found.version + 1,
        });
      }
      return json(route, 200, found);
    }

    // ---- transactions ---------------------------------------------------------------------
    // The filters are the part worth modelling: each one narrows the fixture rows the way the
    // server's query does, so a capture of a filtered ledger shows what the real one would.
    if (at === 'GET /api/transactions') {
      const accountId = url.searchParams.get('accountId');
      const categoryId = url.searchParams.get('categoryId');
      const uncategorised = url.searchParams.get('uncategorised') === 'true';
      const from = url.searchParams.get('from');
      const to = url.searchParams.get('to');
      const search = (url.searchParams.get('search') ?? '').toLowerCase();
      const tagId = url.searchParams.get('tagId');
      // 0.9.0: where the row came from (a bank sync, or anything else) and one payee's rows.
      const source = url.searchParams.get('source');
      const payeeId = url.searchParams.get('payeeId');

      // A recorded correction has the fixture rows' shape; the cast keeps their field types.
      const rows = [
        ...(corrections as unknown as typeof DEMO_TRANSACTIONS),
        ...DEMO_TRANSACTIONS,
      ].filter((one) => {
        if (accountId && one.accountId !== accountId) return false;
        // Transfers have no category and never will: moving money between your own accounts is
        // neither income nor spending, so they stay out of the work queue (the server agrees).
        // A split row's lines are its categories (#96, rule 18): it needs one when a line has
        // none, and a category filter finds it by any line.
        const lines = categoryLinesOf(one);
        const needs = lines.some((line) => line.categoryId === null);
        if (uncategorised && (!needs || one.transfer)) return false;
        if (categoryId && !lines.some((line) => line.categoryId === categoryId)) return false;
        if (tagId && !tagsOfRow(one).some((tag) => tag.id === tagId)) return false;
        const synced = (one as { synced?: boolean }).synced === true;
        if (source === 'BANK' && !synced) return false;
        if (source === 'HAND' && synced) return false;
        if (payeeId && one.payeeId !== payeeId) return false;
        if (from && one.date < from) return false;
        if (to && one.date > to) return false;
        if (search) {
          const haystack = `${one.payeeName ?? ''} ${one.note ?? ''}`.toLowerCase();
          if (!haystack.includes(search)) return false;
        }
        return true;
      });

      // One currency across every fixture row, so there is always a total. A page that mixed them
      // would carry null here and the screen says so rather than converting (ADR-0022).
      const currencies = new Set(rows.map((one) => one.currency));
      const total =
        currencies.size === 1
          ? rows.reduce((sum, one) => sum + Number(one.amount), 0).toFixed(2)
          : null;

      // With a tag, the server also sums every matching row, in cents here so no double is used.
      const tagTotals = tagId
        ? {
            tagTotal:
              currencies.size === 1
                ? fromCents(rows.reduce((sum, one) => sum + cents(one.amount), 0n))
                : null,
            tagTotalCurrency: currencies.size === 1 ? [...currencies][0] : null,
          }
        : {};

      // One per day, newest first, every matching row of that day summed in cents; a day in two
      // currencies carries nulls, never a converted figure (the server's rule, ADR-0022).
      const days = [...new Set(rows.map((one) => one.date))];
      const dayTotals = days.map((date) => {
        const ofDay = rows.filter((one) => one.date === date);
        const kinds = new Set(ofDay.map((one) => one.currency));
        return kinds.size === 1
          ? {
              date,
              total: fromCents(ofDay.reduce((sum, one) => sum + cents(one.amount), 0n)),
              currency: [...kinds][0],
            }
          : { date, total: null, currency: null };
      });

      return json(route, 200, {
        content: rows,
        pageTotal: total,
        pageTotalCurrency: currencies.size === 1 ? [...currencies][0] : null,
        ...tagTotals,
        dayTotals,
        page: 0,
        size: 50,
        totalElements: rows.length,
        totalPages: rows.length === 0 ? 0 : 1,
      });
    }
    // The timeline's row questions (transactions.md, *Redesign (A)*): the bank's "same one?"
    // questions and its pairs, joined into one chip a row. A household with no bank connection has
    // neither, which is what the real server answers. `mockBank` registers after this and answers
    // both with its own, so a spec with a connection still sees its questions.
    if (at === 'GET /api/bank-matches') {
      return json(route, 200, { content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
    }
    if (at === 'GET /api/bank-pairs') {
      return json(route, 200, { paired: [], questions: [], waiting: [] });
    }
    // The Rules page's *Ask again* (#196): takes back a remembered bank-row answer.
    const forgotten = /^\/api\/bank-pairs\/rows\/([^/]+)\/answer$/.exec(url.pathname);
    if (forgotten && method === 'DELETE' && rulesMode === 'demo') {
      ruleBankRows = ruleBankRows.filter((one) => one.transactionId !== forgotten[1]);
      return route.fulfill({ status: 204 });
    }
    if (at === 'GET /api/transactions/payee-suggestions') {
      const typed = (url.searchParams.get('typed') ?? '').toLowerCase();
      return json(
        route,
        200,
        DEMO_PAYEE_SUGGESTIONS.filter((name) => name.toLowerCase().startsWith(typed)),
      );
    }
    // ---- the form's bill list and "Already recorded?" (#115) -----------------------------------
    // A server a release behind has neither route, and answers a missing one with 404
    // `request-rejected`, which is what tells a client to leave the field out.
    if (
      !planFormOn &&
      (at === 'GET /api/plan-candidates' || at === 'GET /api/transactions/duplicates')
    ) {
      return json(route, 404, {
        type: 'https://budgetowl.app/errors/request-rejected',
        title: 'Request rejected',
        status: 404,
        code: 'request-rejected',
        correlationId: 'demo0000000000000000000000000099',
      });
    }
    if (at === 'GET /api/plan-candidates') {
      const direction = url.searchParams.get('direction');
      const payee = (url.searchParams.get('payeeName') ?? '').toLowerCase();
      const amount = url.searchParams.get('amount') ?? '';
      const base = {
        transactionId: null,
        currency: 'USD',
        bills: [] as unknown[],
        income: [] as unknown[],
        truncated: false,
      };
      if (direction === 'IN') {
        const named = payee.includes('northwind');
        return json(route, 200, {
          ...base,
          kind: 'INCOME',
          reason: null,
          income: [
            {
              incomeSourceId: 'inc-0001',
              incomeSourceName: 'Salary',
              payDate: '2026-08-28',
              plannedAmount: '3200.0000',
              amountMatches: amount.startsWith('3200'),
              suggested: named,
              suggestedBy: named ? 'NAME_MATCH' : null,
            },
          ],
        });
      }
      const car = payee.includes('ally');
      const council = payee.includes('council');
      return json(route, 200, {
        ...base,
        kind: 'BILL',
        reason: null,
        bills: [
          {
            billId: 'bil-0004',
            billName: 'Council tax',
            dueDate: '2026-08-10',
            expectedAmount: '186.0000',
            tolerance: null,
            overdue: true,
            amountMatches: amount.startsWith('186'),
            suggested: council,
            suggestedBy: council ? 'NAME_MATCH' : null,
            debtId: null,
            debtName: null,
            debtPrompt: false,
          },
          {
            billId: 'bil-0002',
            billName: 'Cleaner',
            dueDate: '2026-08-21',
            expectedAmount: '45.0000',
            tolerance: null,
            overdue: false,
            amountMatches: amount.startsWith('45'),
            suggested: false,
            suggestedBy: null,
            debtId: null,
            debtName: null,
            debtPrompt: false,
          },
          {
            billId: 'bil-0008',
            billName: 'Car payment',
            dueDate: '2026-08-05',
            expectedAmount: '342.0000',
            tolerance: null,
            overdue: true,
            amountMatches: amount.startsWith('342'),
            suggested: car,
            suggestedBy: car ? 'RULE_MATCH' : null,
            debtId: 'deb-0002',
            debtName: 'Car loan',
            debtPrompt: true,
          },
        ],
      });
    }
    if (at === 'GET /api/transactions/duplicates') {
      // The same account, amount and payee within three days: here, the grocery row the ledger
      // already holds.
      const same =
        url.searchParams.get('payeeName') === 'Greenfield Market' &&
        url.searchParams.get('amount') === '-92.15';
      return json(route, 200, {
        windowDays: 3,
        duplicates: same
          ? [
              {
                id: 'txn-0010',
                accountId: 'acc-0001',
                accountName: 'Everyday Checking',
                date: '2026-08-20',
                amount: '-92.1500',
                currency: 'USD',
                payeeName: 'Greenfield Market',
                status: 'PENDING',
                transfer: false,
                daysApart: 1,
              },
            ]
          : [],
        truncated: false,
      });
    }
    if (at === 'POST /api/transactions') {
      const sentLink = field('planLink');
      const linked =
        typeof sentLink === 'object' && sentLink !== null
          ? (sentLink as Record<string, unknown>)
          : null;
      lastCreated = {
        amount: String(field('amount') ?? '-1.00'),
        payeeName: (field('payeeName') as string | undefined) ?? null,
      };
      const account = DEMO_ACCOUNTS.find((one) => one.id === field('accountId'));
      const categoryId = field('categoryId') ?? null;
      const chosen = DEMO_CATEGORIES.find((one) => one.id === categoryId);
      const chosenEnvelope = DEMO_ENVELOPES.find((one) => one.id === field('envelopeId'));
      return json(route, 201, {
        ...DEMO_TRANSACTIONS[0],
        id: 'txn-0099',
        accountId: account?.id ?? DEMO_ACCOUNTS[0].id,
        accountName: account?.name ?? DEMO_ACCOUNTS[0].name,
        date: field('date') ?? '2026-08-21',
        // The string the client sent, unparsed: a mock that re-formatted an amount would hide the
        // one defect ADR-0006 exists to prevent.
        amount: field('amount') ?? '-1.00',
        currency: account?.currency ?? 'USD',
        payeeId: field('payeeName') ? 'pay-0099' : null,
        payeeName: field('payeeName') ?? null,
        categoryId: chosen?.id ?? null,
        categoryName: chosen?.name ?? null,
        categoryParentName: chosen?.parentName ?? null,
        note: field('note') ?? null,
        status: field('status') ?? 'CLEARED',
        transfer: false,
        // "Envelope" on the form files it in the same save, as the server does.
        envelope: chosenEnvelope
          ? {
              envelopeId: chosenEnvelope.id,
              entryId: 'ent-0099',
              name: chosenEnvelope.name,
              period: chosenEnvelope.period,
            }
          : null,
        // "Pays a bill" on the form attaches in the same save (#115): the row comes back with the
        // chip the attach gives it, and the request carried an owner and no amount of its own.
        bill:
          linked && typeof linked['billId'] === 'string'
            ? {
                billId: linked['billId'],
                name: DEMO_BILLS.find((one) => one.id === linked['billId'])?.name ?? 'Bill',
                dueDate: linked['dueDate'],
              }
            : null,
        income:
          linked && typeof linked['incomeSourceId'] === 'string'
            ? {
                incomeSourceId: linked['incomeSourceId'],
                name: 'Salary',
                payDate: linked['payDate'],
              }
            : null,
        version: 0,
      });
    }
    // ---- bill or paycheck link (#112) ------------------------------------------------------
    // What a transaction could settle, worked out from the fixture the way the server's rules read:
    // a transfer or an already-owned row gets NONE with its reason, money in gets the expected
    // paycheck, money out gets the unpaid bills, and the one whose amount fits is the suggestion.
    const billPicks = /^\/api\/bills\/([^/]+)\/occurrences\/([^/]+)\/transaction-candidates$/.exec(
      url.pathname,
    );
    if (billPicks && method === 'GET') {
      const due = billPicks[2];
      const near = (days: number): string => {
        const [y, m, d] = due.split('-').map(Number);
        return new Date(Date.UTC(y, m - 1, d + days)).toISOString().slice(0, 10);
      };
      const pick = (
        id: string,
        days: number,
        amount: string,
        payeeName: string,
        account: string,
      ) => ({
        id,
        accountId: account === 'Travel Card' ? 'acc-0003' : 'acc-0001',
        accountName: account,
        date: near(days),
        amount,
        currency: 'USD',
        payeeName,
        daysFromDue: days,
      });
      const accountId = url.searchParams.get('accountId');
      const bill = DEMO_BILLS.find((one) => one.id === billPicks[1]);
      const all = [
        ...(options.recorded === 'suggest' && bill
          ? [
              {
                ...DEMO_RECORDED_PAYMENT,
                date: near(DEMO_RECORDED_PAYMENT.daysFromDue),
                amount: `-${bill.expectedAmount.replace(/(\.\d\d)00$/, '$1')}`,
                payeeName: bill.name,
              },
            ]
          : []),
        {
          ...pick('txn-5001', -2, '-186.00', 'Greenfield Market', 'Everyday Checking'),
          suggestedBy: null,
        },
        { ...pick('txn-5002', 3, '-41.20', 'Corner Kitchen', 'Travel Card'), suggestedBy: null },
      ];
      all.forEach((one) => offeredDates.set(one.id, one.date));
      return json(route, 200, {
        currency: 'USD',
        transactions: all.filter((one) => !accountId || one.accountId === accountId),
        truncated: false,
      });
    }
    // "Use a deposit already recorded" (#115): unowned money in within 14 days, nearest first.
    const depositPicks = /^\/api\/income\/([^/]+)\/paychecks\/([^/]+)\/deposit-candidates$/.exec(
      url.pathname,
    );
    if (depositPicks && method === 'GET') {
      if (options.recorded === 'unsupported') {
        return json(route, 404, {
          type: 'https://budgetowl.app/errors/request-rejected',
          title: 'Request rejected',
          status: 404,
          code: 'request-rejected',
          correlationId: 'demo0000000000000000000000000098',
        });
      }
      const payDate = depositPicks[2];
      const accountId = url.searchParams.get('accountId');
      const daysFrom = (date: string): number =>
        Math.round(
          (Date.parse(`${date}T00:00:00Z`) - Date.parse(`${payDate}T00:00:00Z`)) / 86_400_000,
        );
      const ledger = DEMO_TRANSACTIONS.filter(
        (row) =>
          !row.amount.startsWith('-') &&
          !row.transfer &&
          !('bill' in row && row.bill) &&
          !('income' in row && row.income) &&
          Math.abs(daysFrom(row.date)) <= 14,
      ).map((row) => ({
        id: row.id,
        accountId: row.accountId,
        accountName: row.accountName,
        date: row.date,
        amount: row.amount,
        currency: row.currency,
        payeeName: row.payeeName,
        daysFromDue: daysFrom(row.date),
        suggestedBy: null,
      }));
      const rows = [
        ...(options.recorded === 'suggest' ? [{ ...DEMO_RECORDED_DEPOSIT, date: payDate }] : []),
        ...ledger,
      ]
        .filter((row) => !accountId || row.accountId === accountId)
        .sort((a, b) => Math.abs(a.daysFromDue) - Math.abs(b.daysFromDue));
      return json(route, 200, {
        currency: 'USD',
        transactions: rows,
        truncated: false,
        debtPrompt: false,
        existingPayment: null,
      });
    }
    const planPath = /^\/api\/transactions\/([^/]+)\/plan-(candidates|link)$/.exec(url.pathname);
    if (planPath) {
      const [, id, which] = planPath;
      const row =
        id === 'txn-0099'
          ? { ...lastCreated, transfer: false, bill: null }
          : DEMO_TRANSACTIONS.find((one) => one.id === id);
      if (which === 'candidates' && method === 'GET') {
        const base = {
          transactionId: id,
          currency: 'USD',
          bills: [] as unknown[],
          income: [] as unknown[],
          truncated: false,
        };
        if (!row) {
          return problem(route, DEMO_PROBLEMS.notFound);
        }
        if (row.transfer) {
          return json(route, 200, { ...base, kind: 'NONE', reason: 'TRANSFER' });
        }
        if ('bill' in row && row.bill) {
          return json(route, 200, { ...base, kind: 'NONE', reason: 'ALREADY_PLANNED' });
        }
        if (!row.amount.startsWith('-')) {
          return json(route, 200, {
            ...base,
            kind: 'INCOME',
            reason: null,
            income: [
              {
                incomeSourceId: 'inc-0001',
                incomeSourceName: 'Salary',
                payDate: '2026-08-28',
                plannedAmount: '3200.0000',
                amountMatches: row.amount.startsWith('3200'),
                suggested: row.amount.startsWith('3200'),
                suggestedBy: row.amount.startsWith('3200') ? 'NAME_MATCH' : null,
              },
            ],
          });
        }
        if (row.payeeName === 'Ally Auto') {
          // A bill that pays a debt in the plan: the client asks the check-in's debt question.
          return json(route, 200, {
            ...base,
            kind: 'BILL',
            reason: null,
            bills: [
              {
                billId: 'bil-0008',
                billName: 'Car payment',
                dueDate: '2026-08-05',
                expectedAmount: '342.0000',
                tolerance: null,
                overdue: false,
                amountMatches: true,
                suggested: true,
                suggestedBy: 'NAME_MATCH',
                debtId: 'deb-0002',
                debtName: 'Car loan',
                debtPrompt: true,
              },
            ],
          });
        }
        const fits = row.amount.startsWith('-186');
        return json(route, 200, {
          ...base,
          kind: 'BILL',
          reason: null,
          bills: [
            {
              billId: 'bil-0004',
              billName: 'Council tax',
              dueDate: '2026-08-10',
              expectedAmount: '186.0000',
              tolerance: null,
              overdue: true,
              amountMatches: fits,
              suggested: fits,
              suggestedBy: fits ? 'RULE_MATCH' : null,
              debtId: null,
              debtName: null,
              debtPrompt: false,
            },
            {
              billId: 'bil-0002',
              billName: 'Cleaner',
              dueDate: '2026-08-21',
              expectedAmount: '45.0000',
              tolerance: null,
              overdue: false,
              amountMatches: false,
              suggested: false,
              suggestedBy: null,
              debtId: null,
              debtName: null,
              debtPrompt: false,
            },
          ],
        });
      }
      if (which === 'link' && method === 'POST') {
        return json(route, 200, {
          transactionId: id,
          kind: field('billId') ? 'BILL' : 'INCOME',
          billId: field('billId') ?? null,
          billName: field('billId') ? 'Council tax' : null,
          dueDate: field('dueDate') ?? null,
          incomeSourceId: field('incomeSourceId') ?? null,
          incomeSourceName: field('incomeSourceId') ? 'Salary' : null,
          payDate: field('payDate') ?? null,
          amount: row?.amount.replace('-', '') ?? '0',
          currency: 'USD',
          statusSource: field('billId') ? 'MANUAL' : null,
          ruleRemembered: field('rememberRule') === true,
          debtPaymentRecorded: field('recordDebtPayment') === true,
        });
      }
      if (which === 'link' && method === 'DELETE') {
        return route.fulfill({ status: 204 });
      }
    }
    const transaction = /^\/api\/transactions\/([^/]+)$/.exec(url.pathname);
    if (transaction) {
      const found =
        DEMO_TRANSACTIONS.find((one) => one.id === transaction[1]) ?? DEMO_TRANSACTIONS[0];
      if (method === 'DELETE') {
        return route.fulfill({ status: 204 });
      }
      if (method === 'PATCH') {
        const sent =
          typeof body === 'object' && body !== null ? (body as Record<string, unknown>) : {};
        const changes = { ...sent };
        delete changes['version'];
        return json(route, 200, { ...found, ...changes, version: found.version + 1 });
      }
      return json(route, 200, found);
    }

    // ---- transfers ------------------------------------------------------------------------
    // Addressed by the GROUP id, never by either leg's transaction id: the pair is the object, and
    // editing or deleting half of one is refused by the real API (ADR-0033). The fixture household
    // moves money between two USD accounts, so there is one figure; a cross-currency pair would
    // carry two and an implied rate.
    if (at === 'POST /api/transfers') {
      const from = DEMO_ACCOUNTS.find((one) => one.id === field('fromAccountId'));
      const to = DEMO_ACCOUNTS.find((one) => one.id === field('toAccountId'));
      const sent = (field('amount') as string | undefined) ?? '0.00';
      // The strings the client sent, unparsed: a mock that re-formatted an amount would hide the
      // one defect ADR-0006 exists to prevent.
      const received = (field('amountReceived') as string | undefined) ?? sent;
      return json(route, 201, {
        ...DEMO_TRANSFER,
        id: 'tgr-0099',
        fromAccountId: from?.id ?? DEMO_TRANSFER.fromAccountId,
        fromAccountName: from?.name ?? DEMO_TRANSFER.fromAccountName,
        toAccountId: to?.id ?? DEMO_TRANSFER.toAccountId,
        toAccountName: to?.name ?? DEMO_TRANSFER.toAccountName,
        fromDate: (field('date') as string | undefined) ?? DEMO_TRANSFER.fromDate,
        toDate: (field('date') as string | undefined) ?? DEMO_TRANSFER.toDate,
        sent,
        sentCurrency: from?.currency ?? 'USD',
        received,
        receivedCurrency: to?.currency ?? 'USD',
        crossCurrency: (from?.currency ?? 'USD') !== (to?.currency ?? 'USD'),
        fromNote: (field('note') as string | undefined) ?? null,
        toNote: (field('note') as string | undefined) ?? null,
      });
    }
    const transfer = /^\/api\/transfers\/([^/]+)$/.exec(url.pathname);
    if (transfer) {
      if (method === 'DELETE') {
        return route.fulfill({ status: 204 });
      }
      if (method === 'PATCH') {
        const sent = (field('amount') as string | undefined) ?? DEMO_TRANSFER.sent;
        return json(route, 200, {
          ...DEMO_TRANSFER,
          // Only what was sent is written: an absent date leaves each leg's own alone.
          fromDate: (field('date') as string | undefined) ?? DEMO_TRANSFER.fromDate,
          toDate: (field('date') as string | undefined) ?? DEMO_TRANSFER.toDate,
          sent,
          // Within one currency the legs are equal, and the real API refuses a second figure here.
          received: (field('amountReceived') as string | undefined) ?? sent,
          fromNote:
            field('note') === undefined ? DEMO_TRANSFER.fromNote : (field('note') as string | null),
          toNote:
            field('note') === undefined ? DEMO_TRANSFER.toNote : (field('note') as string | null),
          // The pair's version moves by two: both legs are written together.
          version: DEMO_TRANSFER.version + 2,
        });
      }
      return json(route, 200, DEMO_TRANSFER);
    }

    // ---- file import (docs/features/file-import.md) ------------------------------------------
    // The preview writes nothing and the commit resends the file (ADR-0037), so the mock answers
    // from the request alone. A CSV with no column mapping gets the "how do I read this?" answer,
    // as the real server gives; anything else gets the statement preview. Payees and amounts are
    // the fixture's, never parsed from the base64 the page sent: nothing here reads the file.
    // Above the household section on purpose: its catch-all DELETE would answer an undo with a
    // 204 and never reach the handler below, so the history would never show it.
    if (at === 'POST /api/imports/preview') {
      const options = (field('options') ?? {}) as Record<string, unknown>;
      if (field('format') === 'CSV') {
        return json(
          route,
          200,
          options['columns'] === undefined ? DEMO_IMPORT_CSV_ASKING : DEMO_IMPORT_CSV_PREVIEW,
        );
      }
      return json(route, 200, {
        ...DEMO_IMPORT_PREVIEW,
        format: field('format') ?? 'OFX',
        ...(rulesMode === 'demo' ? { rules: DEMO_IMPORT_RULED, rulesTruncated: false } : {}),
      });
    }
    if (at === 'POST /api/imports') {
      // What the decisions sent would write: the new rows, plus each suspected one included.
      const included =
        field('suspectedDuplicates') === 'INCLUDE'
          ? DEMO_IMPORT_PREVIEW.counts.suspected
          : ((field('overrides') as { include: boolean }[] | undefined) ?? []).filter(
              (override) => override.include,
            ).length;
      const batch = {
        ...DEMO_IMPORT_BATCH,
        format: field('format') ?? 'OFX',
        imported: DEMO_IMPORT_BATCH.imported + included,
        excluded: DEMO_IMPORT_BATCH.excluded - included,
        removable: DEMO_IMPORT_BATCH.removable + included,
      };
      importedBatches.unshift(batch);
      return json(route, 201, batch);
    }
    if (at === 'GET /api/imports') {
      return json(route, 200, {
        content: importedBatches,
        page: 0,
        size: 10,
        totalElements: importedBatches.length,
        totalPages: 1,
      });
    }
    const importBatch = /^\/api\/imports\/([^/]+)$/.exec(url.pathname);
    if (importBatch) {
      const index = importedBatches.findIndex((one) => one.id === importBatch[1]);
      if (index < 0) {
        return problem(route, DEMO_PROBLEMS.notFound);
      }
      if (method === 'DELETE') {
        // Undo: the rows go, and the batch stays in the history with nothing left to remove.
        importedBatches[index] = { ...importedBatches[index], removable: 0 };
        return route.fulfill({ status: 204 });
      }
      return json(route, 200, importedBatches[index]);
    }
    // No card has an import rule in the fixture household; a spec that needs some routes them in.
    if (/^\/api\/accounts\/[^/]+\/import-card-rules$/.test(url.pathname) && method === 'GET') {
      return json(route, 200, { content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
    }
    if (/^\/api\/accounts\/[^/]+\/import-mapping$/.test(url.pathname)) {
      // No account in the fixture household has a saved mapping yet.
      return method === 'GET'
        ? problem(route, DEMO_PROBLEMS.notFound)
        : json(route, 200, { ok: true });
    }

    // ---- pairing two rows into a transfer (file-import.md rule 12) -------------------------
    const pair = /^\/api\/transactions\/([^/]+)\/pair$/.exec(url.pathname);
    if (method === 'POST' && pair) {
      const rows = [...DEMO_PAIRING_ROWS, ...DEMO_TRANSACTIONS];
      const one = rows.find((row) => row.id === pair[1]);
      const other = rows.find((row) => row.id === field('withTransactionId'));
      if (!one || !other) {
        return problem(route, DEMO_PROBLEMS.notFound);
      }
      const [out, into] = one.amount.startsWith('-') ? [one, other] : [other, one];
      // Each leg keeps its own date and note; the figures are the two rows' own, unparsed.
      return json(route, 200, {
        ...DEMO_TRANSFER,
        id: 'tgr-0099',
        fromAccountId: out.accountId,
        fromAccountName: out.accountName,
        toAccountId: into.accountId,
        toAccountName: into.accountName,
        fromDate: out.date,
        toDate: into.date,
        sent: out.amount.replace(/^-/, ''),
        received: into.amount.replace(/^-/, ''),
        fromNote: out.note,
        toNote: into.note,
        version: out.version + into.version + 2,
      });
    }
    const split = /^\/api\/transfers\/([^/]+)\/split$/.exec(url.pathname);
    if (method === 'POST' && split) {
      const legs = DEMO_TRANSACTIONS.filter((row) => row.transferGroupId === split[1]);
      return json(route, 200, {
        transactions: legs.map((leg) => ({
          ...leg,
          transfer: false,
          transferGroupId: null,
          version: leg.version + 1,
        })),
      });
    }

    // ---- bills, income and the month's summary ---------------------------------------------
    // An occurrence is addressed by its DUE DATE, not an id (ADR-0032), because for most of its
    // life it has no row. The routes below are matched in that shape so a spec can assert that a
    // tap on one Friday's "Mark paid" went to that Friday and to no other.
    if (at === 'GET /api/bills') {
      const all = url.searchParams.get('includeInactive') === 'true';
      const period = url.searchParams.get('period') ?? '2026-08';
      const phone = DEMO_BILLS.find((bill) => bill.id === 'bil-0003');
      const listed = all ? DEMO_BILLS : DEMO_BILLS_ACTIVE;
      const withCardBill =
        payACard === 'demo' && phone
          ? [...listed, travelCardBill(phone) as unknown as (typeof DEMO_BILLS)[number]]
          : listed;
      const withOneTime = options.oneTime ? [...withCardBill, oneTimeBill(period)] : withCardBill;
      const withQuarterly = options.everyFewMonths ? [...withOneTime, quarterlyBill()] : withOneTime;
      const rows = withQuarterly.map((bill) => ({
        ...billAsOfToday(bill),
        occurrences: occurrencesIn(bill, period, recordedOccurrences, options.today),
      }));
      const sent = structuredClone(rows) as Array<Record<string, any>>;
      if (options.saveUp) {
        const saving = sent.find((bill) => bill.id === DEMO_SAVE_UP.billId);
        if (saving) {
          saving.saveUp = {
            ...DEMO_SAVE_UP.saveUp,
            ...(options.saveUp === 'behind' ? { behind: '40.0000' } : {}),
            ...(savedAside ? { setAside: '40.0000', toSetAside: '0.0000', saved: '160.0000' } : {}),
          };
        }
        if (saving && (options.saveUp === 'due' || options.saveUp === 'paid')) {
          Object.assign(saving, savingDueMonth(period));
        }
      }
      options.adjustBills?.(sent);
      return json(route, 200, {
        content: sent,
        total: DEMO_PERIOD_SUMMARY.bills,
        outstanding: DEMO_PERIOD_SUMMARY.billsOutstanding,
        overdue: DEMO_PERIOD_SUMMARY.billsOverdue,
        currency: 'USD',
        byAccount: DEMO_BILLS_BY_ACCOUNT,
        ...(options.saveUp ? { saveUpOffered: true } : {}),
      });
    }
    const setAsideRoute = /^\/api\/bills\/([^/]+)\/set-asides$/.exec(url.pathname);
    if (method === 'POST' && setAsideRoute && options.saveUp) {
      savedAside = true;
      return json(route, 201, {
        id: 'sa-0001',
        date: field('date') ?? '2026-08-20',
        month: '2026-08',
        amount: field('amount') ?? '40.0000',
        currency: 'USD',
        transactionId: 'txn-0097',
        recordedTransaction: true,
      });
    }
    if (at === 'POST /api/bills') {
      return json(route, 201, {
        ...DEMO_BILLS[0],
        id: 'bil-0099',
        name: field('name') ?? 'New bill',
        expectedAmount: field('expectedAmount') ?? '0.0000',
        categoryId: field('categoryId') ?? null,
        categoryName: null,
        categoryParentName: null,
        amountVaries: field('amountVaries') === true,
        tolerance: field('tolerance') ?? null,
        // A write answers with no occurrences: which month the client is looking at is the
        // client's question, and the list endpoint is where it asks.
        occurrences: [],
        version: 0,
      });
    }
    const moveRoute = /^\/api\/bills\/([^/]+)\/occurrences\/([^/]+)\/move-from-savings$/.exec(
      url.pathname,
    );
    if (method === 'POST' && moveRoute && moveRoute[1] === DEMO_SAVE_UP_DUE.billId && savingDue()) {
      // Move later (#212): the paid date, now with its move back, recorded or the bank's linked.
      const key = `${moveRoute[1]}|${moveRoute[2]}`;
      const { bankTransferToLink: _offered, ...before }: Record<string, unknown> =
        recordedOccurrences.get(key) ?? savingDueMonth('2026-08').occurrences[0];
      const moved = {
        ...before,
        ...moveBack(DEMO_SAVE_UP_DUE.paidFromAccountId, true),
        version: Number(before['version'] ?? 0) + 1,
      };
      recordedOccurrences.set(key, moved);
      return json(route, 200, moved);
    }
    const occurrenceRoute = /^\/api\/bills\/([^/]+)\/occurrences\/([^/]+)$/.exec(url.pathname);
    if (occurrenceRoute) {
      const [, billId, dueDate] = occurrenceRoute;
      if (method === 'DELETE') {
        // Forgetting: the row goes back to whatever the schedule projects, and the payment it
        // recorded leaves its account (ADR-0045).
        const forgotten = recordedOccurrences.get(`${billId}|${dueDate}`);
        if (forgotten?.recordedTransaction && typeof forgotten.paidFromAccountId === 'string') {
          moveBalance(forgotten.paidFromAccountId, cents(String(forgotten.actualAmount)));
        }
        recordedOccurrences.delete(`${billId}|${dueDate}`);
        return route.fulfill({ status: 204 });
      }
      const bill = DEMO_BILLS.find((one) => one.id === billId) ?? DEMO_BILLS[0];
      const status = field('status') ?? 'PAID';
      const paid = status === 'PAID';
      const tolerance = Number(bill.tolerance ?? 0);
      const actualAmount = paid ? (field('actualAmount') ?? bill.expectedAmount) : null;
      // "Paid from" records the transaction in the same save; without it nothing is linked.
      const paidFrom = paid
        ? DEMO_ACCOUNTS.find((one) => one.id === field('paidFromAccountId'))
        : undefined;
      // "Use a transaction already recorded" (#115): linked, so nothing is recorded and the
      // amount and date are the transaction's own.
      const linkedId =
        paid && typeof field('transactionId') === 'string'
          ? (field('transactionId') as string)
          : null;
      const written = {
        billId,
        dueDate,
        expectedAmount: bill.expectedAmount,
        status,
        actualAmount,
        // Linked, the server dates the payment by the transaction (PlanLinkIT), not by the tap.
        paidDate: !paid
          ? null
          : linkedId !== null
            ? (offeredDates.get(linkedId) ??
              DEMO_TRANSACTIONS.find((one) => one.id === linkedId)?.date ??
              dueDate)
            : (field('paidDate') ?? dueDate),
        transactionId: paidFrom ? 'txn-0098' : linkedId,
        paidFromAccountId: paidFrom?.id ?? null,
        paidFromAccountName: paidFrom?.name ?? null,
        recordedTransaction: paidFrom !== undefined,
        // A bare tick from a client that does not say otherwise (#115).
        paidWithoutTransaction: paid && paidFrom === undefined && linkedId === null,
        statusSource: 'MANUAL',
        recorded: true,
        overdue: false,
        surprising:
          paid && Math.abs(Number(actualAmount) - Number(bill.expectedAmount)) > tolerance,
        version: 0,
        ...(paid && paidFrom && billId === DEMO_SAVE_UP_DUE.billId && savingDue()
          ? moveBack(paidFrom.id, field('moveFromSavings') === true)
          : {}),
      };
      recordedOccurrences.set(`${billId}|${dueDate}`, written);
      // The recorded payment moves the account it came from (CLAUDE.md #13).
      if (paidFrom && actualAmount !== null) {
        moveBalance(paidFrom.id, -cents(String(actualAmount)));
      }
      return json(route, 200, written);
    }
    // ---- a bill's amount history (#61, ADR-0056) -------------------------------------------
    const billTermsList = /^\/api\/bills\/([^/]+)\/terms$/.exec(url.pathname);
    if (billTermsList && method === 'GET') {
      const bill = DEMO_BILLS.find((one) => one.id === billTermsList[1]);
      if (!termsOn || !bill) {
        return problem(route, DEMO_PROBLEMS.notFound);
      }
      return json(
        route,
        200,
        billTerms.get(bill.id) ?? [
          {
            id: `bt-${bill.id}-0`,
            effectiveFrom: null,
            expectedAmount: bill.expectedAmount,
            currency: bill.currency,
            amountVaries: bill.amountVaries,
            tolerance: bill.tolerance,
          },
        ],
      );
    }
    const billTermsRow = /^\/api\/bills\/([^/]+)\/terms\/([^/]+)$/.exec(url.pathname);
    if (billTermsRow && method === 'DELETE') {
      const rows = billTerms.get(billTermsRow[1]);
      const at = rows?.findIndex((row) => row.id === billTermsRow[2]) ?? -1;
      if (!termsOn || !rows || at < 0) {
        return problem(route, DEMO_PROBLEMS.notFound);
      }
      if (at === 0) {
        return problem(route, DEMO_PROBLEMS.termsFirstRowRequired);
      }
      rows.splice(at, 1);
      return route.fulfill({ status: 204 });
    }
    const billRoute = /^\/api\/bills\/([^/]+)$/.exec(url.pathname);
    if (billRoute) {
      const found = DEMO_BILLS.find((one) => one.id === billRoute[1]) ?? DEMO_BILLS[0];
      if (method === 'DELETE') {
        return route.fulfill({ status: 204 });
      }
      if (method === 'PATCH') {
        const sent =
          typeof body === 'object' && body !== null ? (body as Record<string, unknown>) : {};
        const changes = { ...sent };
        delete changes['version'];
        delete changes['schedule'];
        delete changes['effectiveFrom'];
        const dated = ['expectedAmount', 'amountVaries', 'tolerance'].some((key) => key in sent);
        // The server's rule: a date with nothing to date is a 400, not something to ignore.
        if ('effectiveFrom' in sent && !dated) {
          return problem(route, DEMO_PROBLEMS.validationFailed);
        }
        if (dated && termsOn) {
          const rows = billTerms.get(found.id) ?? [
            {
              id: `bt-${found.id}-0`,
              effectiveFrom: null,
              expectedAmount: found.expectedAmount,
              currency: found.currency,
              amountVaries: found.amountVaries,
              tolerance: found.tolerance,
            },
          ];
          const from = String(sent['effectiveFrom'] ?? DEMO_TERMS_TODAY);
          const before = billRowInForce(rows, from);
          // A change from a date replaces every row that starts on or after it.
          const kept = rows.filter((row) => row.effectiveFrom === null || row.effectiveFrom < from);
          kept.push({
            id: `bt-${found.id}-${rows.length}-${from}`,
            effectiveFrom: from,
            currency: found.currency,
            expectedAmount: String(sent['expectedAmount'] ?? before.expectedAmount),
            amountVaries: Boolean(sent['amountVaries'] ?? before.amountVaries),
            tolerance:
              String(sent['amountVaries']) === 'false'
                ? null
                : ((sent['tolerance'] as string | undefined) ?? before.tolerance),
          });
          billTerms.set(found.id, kept);
        }
        return json(route, 200, {
          ...billAsOfToday({ ...found, ...changes }),
          version: found.version + 1,
        });
      }
      // Read back as the list is: what this run recorded shows in the month asked for.
      return json(route, 200, {
        ...billAsOfToday(found),
        occurrences: occurrencesIn(
          found,
          url.searchParams.get('period') ?? '2026-08',
          recordedOccurrences,
          options.today,
        ),
      });
    }

    // Any month, answered with August's figures. The screen opens on the CURRENT month — right
    // for bills, which recur, unlike envelopes which have to find a month that has any — so a
    // mock keyed on one month would answer nothing on every run after August 2026.
    // ---- over by and tips (#30, #31) -------------------------------------------------------
    const adviceRoute = /^\/api\/periods\/([^/]+)\/advice$/.exec(url.pathname);
    if ((adviceRoute && method === 'GET') || at === 'POST /api/tips/dismissals') {
      const mode = options.advice ?? 'unsupported';
      if (mode === 'unsupported') {
        return problem(route, DEMO_PROBLEMS.notFound);
      }
      if (adviceRoute) {
        return json(route, 200, demoAdvice(mode, adviceRoute[1], dismissedTips));
      }
      if (session === 'viewer') {
        return problem(route, DEMO_PROBLEMS.notAMember);
      }
      const key = String(field('key') ?? '');
      const offered = demoAdvice(mode, '2026-08', dismissedTips).tips.some(
        (tip) => tip.key === key,
      );
      if (!offered) {
        return problem(route, DEMO_PROBLEMS.notFound);
      }
      dismissedTips.add(key);
      return route.fulfill({ status: 204 });
    }

    const summaryRoute = /^\/api\/periods\/([^/]+)\/summary$/.exec(url.pathname);
    if (
      summaryRoute &&
      method === 'GET' &&
      options.advice === 'over' &&
      summaryRoute[1] === '2026-08'
    ) {
      return json(route, 200, DEMO_PERIOD_SUMMARY_OVERSPENT);
    }
    if (summaryRoute && method === 'GET') {
      // July is the month before Groceries began repeating: no envelopes, and the Envelopes part
      // says when the repeat starts. Its committed figure and what is left move by exactly that.
      if (summaryRoute[1] === '2026-07') {
        const allocated = Number(DEMO_PERIOD_SUMMARY.envelopesAllocated);
        return json(
          route,
          200,
          summaryWithExtras(
            {
              ...DEMO_PERIOD_SUMMARY,
              period: '2026-07',
              envelopesAllocated: '0.0000',
              committed: (Number(DEMO_PERIOD_SUMMARY.committed) - allocated).toFixed(4),
              left: (Number(DEMO_PERIOD_SUMMARY.left) + allocated).toFixed(4),
              breakdown: {
                ...DEMO_PERIOD_SUMMARY.breakdown,
                envelopes: {
                  amount: '0.0000',
                  items: [],
                  notCounted: [
                    {
                      id: 'ser-0001',
                      name: 'Groceries',
                      reason: 'NOTHING_THIS_MONTH',
                      repeatsFrom: '2026-08',
                    },
                  ],
                },
              },
            },
            '2026-07',
          ),
        );
      }
      return json(
        route,
        200,
        summaryWithExtras({ ...DEMO_PERIOD_SUMMARY, period: summaryRoute[1] }, summaryRoute[1]),
      );
    }

    if (at === 'GET /api/income') {
      const all = url.searchParams.get('includeInactive') === 'true';
      const period = url.searchParams.get('period') ?? '2026-08';
      const base = all ? DEMO_INCOME : DEMO_INCOME_ACTIVE;
      const withTag =
        options.oneTime === 'check-in' && period === DEMO_CHECK_IN_ONE_TIME_INCOME.period
          ? [...base, checkInOneTimeIncome()]
          : base;
      const withOneTime = options.oneTime ? [...withTag, oneTimeIncome(period)] : withTag;
      const withBonuses = options.twoBonuses
        ? [
            ...withOneTime,
            bonusIncome(period, 'inc-1051', '05', '300.0000'),
            bonusIncome(period, 'inc-1052', '20', '450.0000'),
          ]
        : withOneTime;
      const rows = withBonuses.map((source) => {
        const dates = source.active ? datesIn(source.schedule, period) : [];
        return {
          ...source,
          ...(options.incomeWithoutAccount ? { accountId: null, accountName: null } : {}),
          dates,
          // A paycheck the run marked received (or undid) wins; otherwise the fixture's own row
          // for that date, or the plan figure.
          paychecks: dates.map((payDate) => {
            const key = `${source.id}|${payDate}`;
            const recorded = recordedPaychecks.get(key);
            const fixture = source.paychecks.find((one) => one.payDate === payDate);
            const planned = {
              incomeSourceId: source.id,
              payDate,
              plannedAmount: source.amount,
              receivedAmount: null,
              currency: 'USD',
              transactionId: null,
              received: false,
            };
            if (recordedPaychecks.has(key)) {
              return recorded ?? planned;
            }
            return fixture ?? planned;
          }),
        };
      });
      return json(route, 200, {
        content: rows,
        total: DEMO_PERIOD_SUMMARY.income,
        currency: 'USD',
      });
    }
    if (at === 'POST /api/income') {
      return json(route, 201, {
        ...DEMO_INCOME[0],
        id: 'inc-0099',
        name: field('name') ?? 'New income',
        amount: field('amount') ?? '0.0000',
        accountId: field('accountId') ?? null,
        accountName: null,
        dates: [],
        expectedForPeriod: '0.0000',
        version: 0,
      });
    }
    const paycheckRoute = /^\/api\/income\/([^/]+)\/paychecks\/([^/]+)$/.exec(url.pathname);
    if (paycheckRoute) {
      const [, sourceId, payDate] = paycheckRoute;
      const key = `${sourceId}|${payDate}`;
      if (method === 'DELETE') {
        // Undo: the paycheck counts its plan figure again.
        recordedPaychecks.set(key, null);
        return route.fulfill({ status: 204 });
      }
      const source =
        sourceId === 'inc-1040'
          ? oneTimeIncome(payDate.slice(0, 7))
          : (DEMO_INCOME.find((one) => one.id === sourceId) ?? DEMO_INCOME[0]);
      const written = {
        incomeSourceId: sourceId,
        payDate,
        plannedAmount: source.amount,
        receivedAmount: field('receivedAmount') ?? source.amount,
        currency: 'USD',
        transactionId: field('transactionId') ?? null,
        received: true,
        // #87: a deposit the receipt recorded, so the row can say where it went.
        recordedTransaction: field('recordDeposit') === true,
      };
      recordedPaychecks.set(key, written);
      return json(route, 200, written);
    }
    const incomeRoute = /^\/api\/income\/([^/]+)$/.exec(url.pathname);
    if (incomeRoute) {
      const found = DEMO_INCOME.find((one) => one.id === incomeRoute[1]) ?? DEMO_INCOME[0];
      if (method === 'DELETE') {
        return route.fulfill({ status: 204 });
      }
      if (method === 'PATCH') {
        const sent =
          typeof body === 'object' && body !== null ? (body as Record<string, unknown>) : {};
        const changes = { ...sent };
        delete changes['version'];
        delete changes['schedule'];
        return json(route, 200, { ...found, ...changes, version: found.version + 1 });
      }
      return json(route, 200, found);
    }

    // ---- envelopes ------------------------------------------------------------------------
    // The period filter is the part worth modelling: a month that has no envelopes must come back
    // empty rather than showing August's, or the empty state would never be capturable.
    if (at === 'GET /api/envelopes') {
      const period = url.searchParams.get('period') ?? '2026-08';
      const all = url.searchParams.get('includeArchived') === 'true';
      const rows = (all ? DEMO_ENVELOPES : DEMO_ENVELOPES_ACTIVE).filter(
        (envelope) => envelope.period === period,
      );
      // Archived envelopes are returned but never totalled: a retired envelope is not part of
      // the month's plan, and the server agrees.
      const planned = rows.filter((envelope) => !envelope.archived);
      const sum = (pick: (e: (typeof DEMO_ENVELOPES)[number]) => string) =>
        planned.reduce((total, envelope) => total + Number(pick(envelope)), 0).toFixed(4);
      return json(route, 200, {
        content: rows,
        totalAllocated: sum((e) => e.amount),
        totalSpent: sum((e) => e.spent),
        totalRemaining: sum((e) => e.remaining),
        currency: 'USD',
        page: 0,
        size: 200,
        totalElements: rows.length,
        totalPages: rows.length === 0 ? 0 : 1,
        couldRepeat: period === '2026-08' ? [DEMO_ENVELOPE_OFFER] : [],
      });
    }
    if (at === 'POST /api/envelopes') {
      return json(route, 201, {
        ...DEMO_ENVELOPES[1],
        id: 'env-0099',
        name: field('name') ?? 'New envelope',
        period: field('period') ?? '2026-08',
        amount: field('amount') ?? '0.0000',
        spent: '0.0000',
        // Everything remaining, nothing logged — what a new envelope actually looks like.
        remaining: field('amount') ?? '0.0000',
        categoryId: field('categoryId') ?? null,
        categoryName: null,
        categoryParentName: null,
        entryCount: 0,
        empty: true,
        archived: false,
        version: 0,
      });
    }
    const entryRoute = /^\/api\/envelopes\/([^/]+)\/entries(?:\/([^/]+))?$/.exec(url.pathname);
    if (entryRoute) {
      const envelopeId = entryRoute[1];
      if (method === 'GET') {
        const rows = DEMO_ENVELOPE_ENTRIES.filter((entry) => entry.envelopeId === envelopeId);
        return json(route, 200, {
          content: rows,
          page: 0,
          size: 50,
          totalElements: rows.length,
          totalPages: rows.length === 0 ? 0 : 1,
        });
      }
      if (method === 'DELETE') {
        return route.fulfill({ status: 204 });
      }
      if (method === 'POST') {
        // "Paid with" records the transaction in the same save, and the entry is linked to it.
        const paidWith = DEMO_ACCOUNTS.find((one) => one.id === field('paidFromAccountId'));
        const attached = DEMO_TRANSACTIONS.find((one) => one.id === field('transactionId'));
        const paidFrom = paidWith ?? DEMO_ACCOUNTS.find((one) => one.id === attached?.accountId);
        return json(route, 201, {
          ...DEMO_ENVELOPE_ENTRIES[1],
          id: 'ent-0099',
          envelopeId,
          date: field('date') ?? '2026-08-20',
          // The string the client sent, unparsed: a mock that re-formatted an amount would hide
          // the one defect ADR-0006 exists to prevent.
          amount: field('amount') ?? '1.0000',
          payeeName: field('payeeName') ?? null,
          payeeId: field('payeeName') ? 'pay-0099' : null,
          note: field('note') ?? null,
          // A linked transaction is what makes an entry SYNCED; typing one alone never does.
          source: field('transactionId') || paidWith ? 'SYNCED' : 'MANUAL',
          transactionId: field('transactionId') ?? (paidWith ? 'txn-0099' : null),
          paidFromAccountId: paidFrom?.id ?? null,
          paidFromAccountName: paidFrom?.name ?? null,
          recordedTransaction: paidWith !== undefined,
          version: 0,
        });
      }
      if (method === 'PATCH') {
        const found =
          DEMO_ENVELOPE_ENTRIES.find((entry) => entry.id === entryRoute[2]) ??
          DEMO_ENVELOPE_ENTRIES[0];
        const sent =
          typeof body === 'object' && body !== null ? (body as Record<string, unknown>) : {};
        const changes = { ...sent };
        delete changes['version'];
        return json(route, 200, { ...found, ...changes, version: found.version + 1 });
      }
    }
    const envelope = /^\/api\/envelopes\/([^/]+)(?:\/(archive|unarchive))?$/.exec(url.pathname);
    if (envelope && envelope[1] !== 'periods') {
      const found = DEMO_ENVELOPES.find((one) => one.id === envelope[1]) ?? DEMO_ENVELOPES[0];
      if (method === 'DELETE') {
        return route.fulfill({ status: 204 });
      }
      if (envelope[2]) {
        return json(route, 200, {
          ...found,
          archived: envelope[2] === 'archive',
          version: found.version + 1,
        });
      }
      if (method === 'PATCH') {
        const sent =
          typeof body === 'object' && body !== null ? (body as Record<string, unknown>) : {};
        const changes = { ...sent };
        delete changes['version'];
        return json(route, 200, { ...found, ...changes, version: found.version + 1 });
      }
      return json(route, 200, found);
    }

    // ---- the weekly check-in (slice 14) ------------------------------------------------------
    // Served from check-in-api.generated.ts, which `DemoFixtureIT` GENERATES from the real
    // application by answering the canvas week in the canvas's order, and guards against drift.
    // Each answer is keyed on exactly what the page sent and answered with what the real server
    // returned for it; anything it was not generated for is a loud 501. The mock keeps the week
    // the last write returned, because the page shows the server's answer after every write.
    // Above the household section, whose DELETE catch-all would otherwise answer a discard.
    // Answer in the canvas's order: each generated week carries every answer before it.
    if (/^\/api\/(check-ins|payee-rules|charge-rules)(\/|$)/.test(url.pathname)) {
      if (session === 'anonymous') {
        return problem(route, DEMO_PROBLEMS.notAuthenticated);
      }
      if (session === 'no-household') {
        return problem(route, DEMO_PROBLEMS.notAMember);
      }
      const notGenerated = (key: string) =>
        json(
          route,
          501,
          {
            title: 'Not generated',
            status: 501,
            detail: `No generated check-in response for "${key}". Add it to DemoFixtureIT and regenerate.`,
          },
          'application/problem+json',
        );
      if (session === 'viewer') {
        if (method !== 'GET') {
          // The server checks the role before it looks anything up, so a VIEWER's write is a 403
          // whatever it names. The page shows no write control; this is the backstop it relies on.
          return json(
            route,
            403,
            { title: 'Read-only role', status: 403, code: 'read-only-role' },
            'application/problem+json',
          );
        }
        const key = `${at} VIEWER`;
        const answer = generatedCheckIn(key) ?? generatedCheckIn(at);
        return answer === undefined
          ? notGenerated(key)
          : json(route, 200, withCardQuestions(answer));
      }
      if (at === 'GET /api/check-ins/current' || at === 'GET /api/check-ins/2026-W34') {
        return json(
          route,
          200,
          withCardQuestions(checkInWeek ?? generatedCheckIn('GET /api/check-ins/current')),
        );
      }
      if (at === 'PUT /api/check-ins/2026-W34') {
        const created = checkInWeek === null;
        checkInWeek ??= generatedCheckIn(at) ?? null;
        return json(route, created ? 201 : 200, withCardQuestions(checkInWeek));
      }
      if (at === 'DELETE /api/check-ins/2026-W34') {
        // Discarding writes nothing outside the check-in: the week reads as it did before it began.
        checkInWeek = null;
        return route.fulfill({ status: 204 });
      }
      if (method === 'PUT' && url.pathname.startsWith('/api/check-ins/2026-W34/answers/')) {
        const key = `${at} ${checkInLabel(body)}`;
        const answer = generatedCheckIn(key);
        if (answer === undefined) {
          return notGenerated(key);
        }
        checkInWeek = answer;
        return json(route, 200, withCardQuestions(answer));
      }
      if (at === 'POST /api/check-ins/2026-W34/complete') {
        checkInWeek = generatedCheckIn(at) ?? null;
        return json(route, 200, checkInWeek);
      }
      if (method === 'DELETE' && /^\/api\/(payee|charge)-rules\/[^/]+$/.test(url.pathname)) {
        return route.fulfill({ status: 204 });
      }
      if (method === 'GET') {
        const answer = generatedCheckIn(at);
        return answer === undefined ? notGenerated(at) : json(route, 200, answer);
      }
      return notGenerated(`${at} ${checkInLabel(body)}`);
    }

    // ---- household ------------------------------------------------------------------------
    if (url.pathname.startsWith('/api/households/current') && session === 'no-household') {
      return problem(route, DEMO_PROBLEMS.notAMember);
    }
    if (at === 'GET /api/households/current') {
      return json(route, 200, {
        ...DEMO_HOUSEHOLD,
        role: session === 'member' ? 'MEMBER' : session === 'viewer' ? 'VIEWER' : 'OWNER',
      });
    }
    if (at === 'PUT /api/households/current') {
      return json(route, 200, {
        ...DEMO_HOUSEHOLD,
        name: field('name'),
        baseCurrency: field('baseCurrency'),
        role: 'OWNER',
      });
    }
    const memberId = /^\/api\/households\/current\/members\/([^/]+)$/.exec(url.pathname);
    if (method === 'PATCH' && memberId) {
      const target = memberId[1] === 'me' ? DEMO_ME.household.membershipId : memberId[1];
      const found = DEMO_MEMBERS.find((m) => m.id === target) ?? DEMO_MEMBERS[0];
      if (memberId[1] === 'me') {
        ownPreferences = {
          displayCurrency: field('displayCurrency') ?? null,
          locale: field('locale') ?? null,
        };
        return json(route, 200, { ...found, ...ownPreferences });
      }
      return json(route, 200, { ...found, role: field('role') });
    }
    // ---- planned extra payments (#68, ADR-0057) ---------------------------------------------
    // Registered ahead of the catch-alls, so a write changes what the screen reads back.
    if (url.pathname === '/api/debt-plan/planned-extras/limits') {
      if (extrasMode === 'unsupported' || !options.plannedExtraLimits) {
        return json(route, 404, DEMO_PROBLEMS.notFound, 'application/problem+json');
      }
      const month = url.searchParams.get('month') ?? '';
      return json(route, 200, {
        month,
        limits: extraLimitsFor(month, url.searchParams.get('excludeId')).map((limit) => {
          const sent: Record<string, unknown> = { ...limit, currency: 'USD' };
          // A server a release behind sends the ceiling without saying how it is reached.
          if (options.plannedExtraLimits === 'no-figures') {
            delete sent['figures'];
          }
          return sent;
        }),
      });
    }
    const extrasRoute = /^\/api\/debt-plan\/planned-extras(?:\/([^/]+))?$/.exec(url.pathname);
    if (extrasRoute) {
      if (extrasMode === 'unsupported') {
        return json(route, 404, DEMO_PROBLEMS.notFound, 'application/problem+json');
      }
      const thisMonth = DEMO_TERMS_TODAY.slice(0, 7);
      const row = extraRows.find((one) => one.id === extrasRoute[1]);
      if (method === 'GET' && extrasRoute[1] === undefined) {
        const debtId = url.searchParams.get('debtId');
        const from = url.searchParams.get('from');
        const month = url.searchParams.get('month');
        const content = extraRows
          .filter(
            (one) =>
              (debtId === null || one.debtId === debtId) &&
              (from === null || one.month >= from) &&
              (month === null || one.month === month),
          )
          .sort((a, b) => a.month.localeCompare(b.month))
          .map(plannedExtraView);
        return json(route, 200, {
          content,
          page: 0,
          size: 100,
          totalElements: content.length,
          totalPages: 1,
        });
      }
      if ((method === 'POST' || method === 'PATCH') && options.plannedExtraLimits) {
        const target = (field('debtId') as string | null | undefined) ?? row?.debtId ?? null;
        const month = String(field('month') ?? row?.month);
        const ceiling = extraLimitsFor(month).find((limit) => limit.debtId === target)?.maximum;
        const sent = field('amount');
        if (ceiling !== undefined && typeof sent === 'string' && Number(sent) > Number(ceiling)) {
          return json(
            route,
            422,
            {
              title: 'Unprocessable',
              status: 422,
              code: 'planned-extra-over-balance',
              params: {
                field: 'amount',
                maximum: ceiling,
                month,
              },
            },
            'application/problem+json',
          );
        }
      }
      if (method === 'POST') {
        const month = String(field('month') ?? '');
        if (month < thisMonth) {
          return json(
            route,
            422,
            { title: 'Unprocessable', status: 422, code: 'planned-extra-month-past' },
            'application/problem+json',
          );
        }
        const debtId = (field('debtId') as string | undefined) ?? null;
        const debt = debtId === null ? null : debtDetailOf(debtId)?.debt;
        if (debtId !== null && !debt) {
          return json(route, 404, DEMO_PROBLEMS.notFound, 'application/problem+json');
        }
        extraCount += 1;
        const created: PlannedExtraRow = {
          id: `pe-${String(extraCount).padStart(4, '0')}`,
          debtId,
          debtName: debt ? String(debt['name']) : null,
          month,
          currency: 'USD',
          amount: canonicalAmount(String(field('amount') ?? '0')),
          note: (field('note') as string | undefined) ?? null,
          paid: '0.0000',
          version: 0,
        };
        extraRows.push(created);
        return json(route, 201, plannedExtraView(created));
      }
      if (!row) {
        return json(route, 404, DEMO_PROBLEMS.notFound, 'application/problem+json');
      }
      if (method === 'PATCH') {
        const sent =
          typeof body === 'object' && body !== null ? (body as Record<string, unknown>) : {};
        const pinned = row.paid !== '0.0000';
        const moves =
          ('month' in sent && sent['month'] !== row.month) ||
          ('debtId' in sent && sent['debtId'] !== row.debtId);
        if (row.month < thisMonth) {
          return json(
            route,
            422,
            { title: 'Unprocessable', status: 422, code: 'planned-extra-month-past' },
            'application/problem+json',
          );
        }
        if (pinned && moves) {
          return json(
            route,
            422,
            {
              title: 'Unprocessable',
              status: 422,
              code: 'planned-extra-has-payments',
              params: { reason: 'has-payments' },
            },
            'application/problem+json',
          );
        }
        const amount = 'amount' in sent ? canonicalAmount(String(field('amount'))) : null;
        if (
          pinned &&
          amount !== null &&
          (minorUnits(amount) ?? 0n) < (minorUnits(row.paid) ?? 0n)
        ) {
          return json(
            route,
            422,
            {
              title: 'Unprocessable',
              status: 422,
              code: 'planned-extra-has-payments',
              params: { reason: 'below-paid' },
            },
            'application/problem+json',
          );
        }
        if (amount !== null) {
          row.amount = amount;
        }
        if ('month' in sent) {
          row.month = String(field('month'));
        }
        if ('note' in sent) {
          row.note = (field('note') as string | null) ?? null;
        }
        row.version += 1;
        return json(route, 200, plannedExtraView(row));
      }
      if (method === 'DELETE') {
        extraRows.splice(extraRows.indexOf(row), 1);
        return route.fulfill({ status: 204 });
      }
    }
    // ---- metals over time, and a holding's Bought and Sold entries (#80) ------------------
    // Ahead of the catch-all DELETE below, so a delete changes what the list reads back.
    if (at === 'GET /api/assets/metals/history') {
      if (options.metalHistory === 'unsupported') {
        return json(route, 404, DEMO_PROBLEMS.notFound, 'application/problem+json');
      }
      if (options.metalHistory === 'error') {
        return problem(route, DEMO_PROBLEMS.internal);
      }
      return json(
        route,
        200,
        demoMetalHistory(url.searchParams.get('range'), new Date(), options.metalHistory ?? 'demo'),
      );
    }
    const metalEntriesPath = url.pathname.match(
      /^\/api\/assets\/([^/]+)\/metal-entries(?:\/([^/]+))?$/,
    );
    if (metalEntriesPath) {
      const [, holding, entryId] = metalEntriesPath;
      if (!metalEntries.has(holding)) {
        return json(route, 404, DEMO_PROBLEMS.notFound, 'application/problem+json');
      }
      const negative = ({ negativeOn: date, short }: { negativeOn: string; short: string }) =>
        json(
          route,
          400,
          {
            type: 'https://budgetowl.app/errors/metal-quantity-negative',
            title: 'Metal quantity would be negative',
            status: 400,
            code: 'metal-quantity-negative',
            params: { field: 'quantity', date, short },
            correlationId: 'demo0000000000000000000000000002',
          },
          'application/problem+json',
        );
      if (method === 'GET' && entryId === undefined) {
        const content = metalEntries.list(holding);
        return json(route, 200, {
          content,
          page: 0,
          size: 200,
          totalElements: content.length,
          totalPages: 1,
        });
      }
      if (session === 'viewer' && method !== 'GET') {
        return problem(route, DEMO_PROBLEMS.notAMember);
      }
      if (method === 'POST' && entryId === undefined) {
        const recorded = metalEntries.add(holding, {
          kind: field('kind') === 'SOLD' ? 'SOLD' : 'BOUGHT',
          date: String(field('date')),
          quantity: String(field('quantity')),
          amount: typeof field('amount') === 'string' ? String(field('amount')) : undefined,
          accountId:
            typeof field('fromAccountId') === 'string' ? String(field('fromAccountId')) : undefined,
        });
        return 'negativeOn' in recorded
          ? negative(recorded)
          : json(route, 201, { ...recorded.entry, holdingQuantity: recorded.holdingQuantity });
      }
      if (method === 'PATCH' && entryId !== undefined) {
        const priced = metalEntries.setOpeningPrice(holding, entryId, String(field('amount')));
        return priced
          ? json(route, 200, priced)
          : json(
              route,
              400,
              {
                type: 'https://budgetowl.app/errors/validation-failed',
                title: 'Validation failed',
                status: 400,
                code: 'validation-failed',
                params: { field: 'entryId', reason: 'not-opening' },
                correlationId: 'demo0000000000000000000000000003',
              },
              'application/problem+json',
            );
      }
      if (method === 'DELETE' && entryId !== undefined) {
        const refused = metalEntries.remove(holding, entryId);
        return refused ? negative(refused) : route.fulfill({ status: 204 });
      }
    }
    // ---- sell an asset, or undo the sale of a non-metal one (#103) -----------------------------
    const salePath = url.pathname.match(/^\/api\/assets\/([^/]+)\/sale$/);
    if (salePath) {
      const [, soldId] = salePath;
      const refuse = (status: number, code: string, params: Record<string, unknown> = {}) =>
        json(
          route,
          status,
          {
            type: `https://budgetowl.app/errors/${code}`,
            title: code,
            status,
            code,
            params,
            correlationId: 'demo0000000000000000000000000004',
          },
          'application/problem+json',
        );
      if (session === 'viewer') {
        return problem(route, DEMO_PROBLEMS.notAMember);
      }
      const isMetal = metalEntries.has(soldId);
      const isOther =
        !isMetal &&
        [
          ...ASSET_API['GET /api/assets'].content,
          ...(options.withHome ? [DEMO_HOME] : []),
          ...(options.withSold ? demoSoldAssets() : []),
        ].some((asset) => asset.id === soldId);
      if (!isMetal && !isOther) {
        return json(route, 404, DEMO_PROBLEMS.notFound, 'application/problem+json');
      }
      if (method === 'POST') {
        const date = String(field('date'));
        const amount = String(field('amount'));
        const into =
          typeof field('intoAccountId') === 'string' ? String(field('intoAccountId')) : undefined;
        const received = `${amount.split('.')[0]}.${(amount.split('.')[1] ?? '').padEnd(4, '0').slice(0, 4)}`;
        if (isMetal) {
          const quantity =
            typeof field('quantity') === 'string' ? String(field('quantity')) : undefined;
          const sold = metalEntries.sell(soldId, { date, amount, quantity, intoAccountId: into });
          if ('negativeOn' in sold) {
            return refuse(400, 'metal-quantity-negative', {
              field: 'quantity',
              date: sold.negativeOn,
              short: sold.short,
            });
          }
          return json(route, 200, {
            assetId: soldId,
            kind: 'PRECIOUS_METAL',
            date,
            received,
            currency: 'USD',
            entryId: sold.entry.id,
            quantity: sold.entry.quantity,
            holdingQuantity: sold.holdingQuantity,
            soldOut: /^0\.0+$/.test(sold.holdingQuantity),
            transactionId: sold.entry.transactionId,
            accountId: sold.entry.accountId,
            costBasis: sold.entry.costBasis,
            gain: sold.entry.gain,
            version: 2,
          });
        }
        if (assetSales.get(soldId)) {
          return refuse(409, 'asset-already-sold');
        }
        if (field('quantity') !== undefined) {
          return refuse(400, 'validation-failed', {
            field: 'quantity',
            reason: 'not-for-whole-sale',
          });
        }
        const sale = assetSales.sell(soldId, { date, amount, intoAccountId: into });
        return json(route, 200, {
          assetId: soldId,
          kind: 'PROPERTY',
          date,
          received,
          currency: 'USD',
          entryId: null,
          quantity: null,
          holdingQuantity: null,
          soldOut: true,
          transactionId: sale.transactionId,
          accountId: sale.accountId,
          costBasis: null,
          gain: null,
          version: 2,
        });
      }
      if (method === 'DELETE' && !isMetal) {
        if (!assetSales.get(soldId)) {
          return refuse(409, 'asset-not-sold');
        }
        assetSales.undo(soldId);
        return route.fulfill({ status: 204 });
      }
    }
    // ---- money moved to and from an investment (#161) ---------------------------------------
    const movesPath = /^\/api\/assets\/([^/]+)\/moves(?:\/([^/]+))?$/.exec(url.pathname);
    const rowMovePath = /^\/api\/transactions\/([^/]+)\/investment-move$/.exec(url.pathname);
    if (movesPath || rowMovePath) {
      if (movesMode === 'unsupported') {
        return json(route, 404, DEMO_PROBLEMS.notFound, 'application/problem+json');
      }
      if (rowMovePath) {
        return method === 'DELETE'
          ? route.fulfill({ status: 204 })
          : json(route, 200, { ...DEMO_MOVE_ADDED, id: 'mov-row', recordedTransaction: false });
      }
      if (method === 'GET') {
        return json(route, 200, moves);
      }
      if (method === 'POST') {
        const contribution = field('kind') === 'CONTRIBUTION';
        const account = DEMO_ACCOUNTS.find((one) => one.id === field('accountId'));
        const recorded = {
          ...DEMO_MOVE_ADDED,
          id: `mov-new-${moves.moves.length + 1}`,
          kind: contribution ? 'CONTRIBUTION' : 'WITHDRAWAL',
          date: String(field('date') ?? '2026-08-20'),
          amount: String(field('amount') ?? '0'),
          accountId: account?.id ?? 'acc-0001',
          accountName: account?.name ?? 'Everyday Checking',
        };
        moves.moves = [recorded, ...moves.moves];
        moves.count = moves.moves.length;
        resumMoves();
        return json(route, 201, recorded);
      }
      if (method === 'DELETE') {
        moves.moves = moves.moves.filter((one) => one.id !== movesPath![2]);
        moves.count = moves.moves.length;
        resumMoves();
        return route.fulfill({ status: 204 });
      }
    }
    // ---- an investment's holdings (#99) -------------------------------------------------------
    // Served from investment-api.generated.ts, which `DemoFixtureIT` GENERATES from the real
    // application; nothing here computes a value, a change or a share.
    if (options.investments) {
      const answer = (INVESTMENT_API as Record<string, unknown>)[
        `${method} ${url.pathname}${url.search}`
      ];
      if (url.pathname.startsWith('/api/assets/ast-0010/') && answer !== undefined) {
        return json(route, 200, investmentAnswer(answer, options.investments === 'bank'));
      }
      if (at === 'GET /api/security-prices') {
        return json(route, 200, INVESTMENT_API['GET /api/security-prices']);
      }
      if (
        at === 'GET /api/assets/values/history' &&
        url.searchParams.get('kind') === 'INVESTMENT'
      ) {
        const key = `GET /api/assets/values/history?kind=INVESTMENT&range=${url.searchParams.get('range')}`;
        const kind = (INVESTMENT_API as Record<string, unknown>)[key];
        if (kind !== undefined) {
          return json(route, 200, kind);
        }
      }
    }
    // ---- a non-metal asset's dated values and their history (#102) ---------------------------
    const valueRoute =
      /^\/api\/assets\/(values\/history|[^/]+\/value-history|[^/]+\/value-entries(?:\/[^/]+)?)$/.exec(
        url.pathname,
      );
    if (valueRoute) {
      if (options.assetValues === 'unsupported') {
        return json(route, 404, DEMO_PROBLEMS.notFound, 'application/problem+json');
      }
      const known = [
        ...ASSET_API['GET /api/assets'].content,
        ...(options.withHome ? [DEMO_HOME] : []),
      ];
      if (url.pathname === '/api/assets/values/history') {
        return json(
          route,
          200,
          assetValues.kindHistory(
            String(url.searchParams.get('kind')),
            known,
            url.searchParams.get('range'),
          ),
        );
      }
      const [, owner, tail] = /^\/api\/assets\/([^/]+)\/(.+)$/.exec(url.pathname)!;
      const asset = known.find((candidate) => candidate.id === owner);
      if (!asset || !assetValues.has(owner)) {
        return json(route, 404, DEMO_PROBLEMS.notFound, 'application/problem+json');
      }
      if (tail === 'value-history') {
        return json(route, 200, assetValues.assetHistory(asset, url.searchParams.get('range')));
      }
      const entryId = tail.split('/')[1];
      if (method === 'GET') {
        const content = assetValues.list(owner);
        return json(route, 200, {
          content,
          page: 0,
          size: 200,
          totalElements: content.length,
          totalPages: 1,
        });
      }
      if (session === 'viewer') {
        return problem(route, DEMO_PROBLEMS.notAMember);
      }
      if (method === 'POST') {
        return json(
          route,
          201,
          assetValues.add(owner, { date: String(field('date')), value: String(field('value')) }),
        );
      }
      if (method === 'DELETE' && entryId !== undefined) {
        const outcome = assetValues.remove(owner, entryId);
        if (outcome === 'last') {
          return json(
            route,
            409,
            {
              type: 'https://budgetowl.app/errors/asset-value-last',
              title: 'An asset keeps at least one value',
              status: 409,
              code: 'asset-value-last',
              correlationId: 'demo0000000000000000000000000004',
            },
            'application/problem+json',
          );
        }
        return outcome === 'ok'
          ? route.fulfill({ status: 204 })
          : json(route, 404, DEMO_PROBLEMS.notFound, 'application/problem+json');
      }
    }
    // ---- the plan's history and a debt's kept balances (#73) --------------------------------
    // Registered ahead of the catch-all DELETE below, so a remove changes what the list reads back.
    if (at === 'GET /api/debt-plan/history') {
      if (options.debtPlanHistory === 'unsupported') {
        return json(route, 404, DEMO_PROBLEMS.notFound, 'application/problem+json');
      }
      const history =
        options.debtPlanHistory === 'empty'
          ? emptyPlanHistory()
          : demoPlanHistory(url.searchParams.get('range'));
      return json(route, 200, extrasMode === 'demo' ? historyWithPlannedExtras(history) : history);
    }
    const keptList = /^\/api\/debts\/([^/]+)\/balances$/.exec(url.pathname);
    if (method === 'GET' && keptList) {
      if (options.debtPlanHistory === 'unsupported') {
        return json(route, 404, DEMO_PROBLEMS.notFound, 'application/problem+json');
      }
      const content = keptList[1] === 'deb-0001' ? keptBalances : [];
      return json(route, 200, {
        content,
        page: 0,
        size: 50,
        totalElements: content.length,
        totalPages: content.length === 0 ? 0 : 1,
      });
    }
    if (method === 'POST' && /^\/api\/debts\/[^/]+\/past-balances$/.test(url.pathname)) {
      const added = {
        id: `anc-new-${keptBalances.length}`,
        date: String(field('date') ?? ''),
        balance: String(field('balance') ?? '0'),
        source: 'PAST_STATEMENT',
        removable: true,
      };
      keptBalances.push(added);
      keptBalances.sort((a, b) => String(b['date']).localeCompare(String(a['date'])));
      return json(route, 201, added);
    }
    const pastBalance = /^\/api\/debts\/[^/]+\/past-balances\/([^/]+)$/.exec(url.pathname);
    if (method === 'DELETE' && pastBalance) {
      const index = keptBalances.findIndex((kept) => kept['id'] === pastBalance[1]);
      if (index >= 0) {
        keptBalances.splice(index, 1);
      }
      return route.fulfill({ status: 204 });
    }
    // ---- a debt's history of terms (#61, ADR-0056) ----------------------------------------
    const debtTermsList = /^\/api\/debts\/([^/]+)\/terms$/.exec(url.pathname);
    if (debtTermsList && method === 'GET') {
      const id = debtTermsList[1];
      const known = debtDetailOf(id);
      if (!termsOn || !known) {
        return problem(route, DEMO_PROBLEMS.notFound);
      }
      return json(route, 200, debtTerms.get(id) ?? [startingDebtRow(id, known.debt)]);
    }
    const debtTermsRow = /^\/api\/debts\/([^/]+)\/terms\/([^/]+)$/.exec(url.pathname);
    if (debtTermsRow && method === 'DELETE') {
      const id = debtTermsRow[1];
      const rows = debtTerms.get(id);
      const at = rows?.findIndex((row) => row.id === debtTermsRow[2]) ?? -1;
      if (!termsOn || !rows || at < 0) {
        return problem(route, DEMO_PROBLEMS.notFound);
      }
      if (debtDetailOf(id)?.debt['paidOffAt']) {
        return problem(route, DEMO_PROBLEMS.debtPaidOff);
      }
      if (at === 0) {
        return problem(route, DEMO_PROBLEMS.termsFirstRowRequired);
      }
      rows.splice(at, 1);
      return route.fulfill({ status: 204 });
    }
    if (method === 'DELETE') {
      return route.fulfill({ status: 204 });
    }

    // ---- debts and the payoff plan ----------------------------------------------------------
    // Served from debt-api.json, which `DemoFixtureIT` GENERATES from the real application and
    // then guards against drift. Nothing here computes a projection: a mock that did its own
    // solver arithmetic would be a second implementation, and the guide would document whichever
    // of the two happened to be wrong.
    if (at === 'GET /api/debts') {
      const listed = customOrder ? generated(`GET /api/debts CUSTOM ${customOrder}`) : DEMO_DEBTS;
      if (options.adjustDebts && listed) {
        const copy = structuredClone(listed) as { debts: Array<Record<string, any>> };
        options.adjustDebts(copy.debts);
        return json(route, 200, copy);
      }
      return json(route, 200, listed);
    }
    if (at === 'GET /api/debt-plan') {
      return json(
        route,
        200,
        planWithExtras(
          customOrder ? generated(`PUT /api/debt-plan CUSTOM ${customOrder}`) : DEMO_DEBT_PLAN,
        ),
      );
    }
    if (at === 'PUT /api/debt-plan' && field('strategy') === 'CUSTOM') {
      // The household's own order. Answered only for an order the generator produced — all six a
      // three-debt household can choose — and loudly refused otherwise, never answered with a
      // plan for some other order. A PUT that keeps CUSTOM without naming an order (changing the
      // extra, say) keeps the order already chosen.
      const sent = field('customOrder');
      const order = Array.isArray(sent) ? sent.join(',') : customOrder;
      const answer = order ? generated(`PUT /api/debt-plan CUSTOM ${order}`) : undefined;
      if (answer === undefined) {
        return json(
          route,
          501,
          {
            title: 'Not mocked',
            status: 501,
            detail: `No generated plan for the custom order "${order ?? ''}". Add it to DemoFixtureIT and regenerate.`,
          },
          'application/problem+json',
        );
      }
      customOrder = order;
      return json(route, 200, answer);
    }
    if (at === 'PUT /api/debt-plan') {
      // Leaving "Your own order" returns the plan to the generated avalanche one.
      customOrder = null;
    }
    const preview = url.pathname.match(/^\/api\/debts\/([^/]+)\/payments\/preview$/);
    if (method === 'POST' && preview) {
      // What logging an amount WOULD record. Keyed on the debt and the amount actually sent, for
      // the same reason the what-if is: answering an amount nobody generated with a plausible
      // split is a screenshot of arithmetic the application never did.
      const amount = canonicalAmount(String(field('amount') ?? ''));
      const answer = generated(`POST /api/debts/${preview[1]}/payments/preview ${amount}`);
      if (moneyFollows && preview[1] === CAR_LOAN && answer !== undefined) {
        // The bank paid August's bill (#176): near 5 August the sheet is told so, elsewhere it asks
        // which payment this is. The split is the generated one; only these fields are the story's.
        const paidDate = String(field('paidDate') ?? '');
        const near = paidDate >= AUGUST_WINDOW.from && paidDate <= AUGUST_WINDOW.to;
        return json(route, 200, {
          ...(answer as Record<string, unknown>),
          billDatesDue: [],
          paidByItsBill: near ? PAID_BY_ITS_BILL : null,
          possibleDueDate: near ? null : NEXT_DUE,
        });
      }
      if (answer === undefined && extrasMode === 'demo') {
        // Pay extra opens on what is left of a planned extra, an amount nobody generated a split
        // for. The sheet treats a refused preview as a convenience that failed, which is the point.
        return json(route, 404, DEMO_PROBLEMS.notFound, 'application/problem+json');
      }
      return answer === undefined
        ? json(
            route,
            501,
            {
              title: 'Not mocked',
              status: 501,
              detail: `No generated preview for ${preview[1]} at ${amount}. Add it to DemoFixtureIT's PREVIEW_AMOUNTS and regenerate.`,
            },
            'application/problem+json',
          )
        : json(route, 200, answer);
    }
    if (at === 'GET /api/debt-plan/projection') {
      // Keyed on what was ASKED. Returning the stored plan for an unrecognised question is how
      // the page came to say "adding $50.00 a month would not move the date" — it was comparing
      // the plan against itself. It moves it two months. A mock that answers a question it was
      // not asked produces a screenshot that is a lie in the user guide, so an unknown amount is
      // a loud 501 instead.
      const strategy = url.searchParams.get('strategy');
      const extraAmount = url.searchParams.get('extraAmount');
      // Under a household's own order the real server projects THAT order, so the what-if is
      // keyed on it. Answering with the avalanche what-if put "debt-free February 2029 — 4 months
      // sooner" under a plan that is not avalanche.
      if (customOrder !== null && strategy === null && extraAmount !== null) {
        const own = generated(
          `GET /api/debt-plan/projection?extraAmount=${canonicalAmount(extraAmount)} CUSTOM ${customOrder}`,
        );
        return own === undefined
          ? json(
              route,
              501,
              {
                title: 'Not mocked',
                status: 501,
                detail: `No generated what-if at ${extraAmount} extra for the custom order ${customOrder}. Add it to DemoFixtureIT and regenerate.`,
              },
              'application/problem+json',
            )
          : json(route, 200, own);
      }
      if (extraAmount === '310.00' || extraAmount === '310.0000') {
        return json(route, 200, DEMO_DEBT_WHAT_IF_PLUS_FIFTY);
      }
      if (strategy === 'SNOWBALL') {
        return json(route, 200, DEMO_DEBT_WHAT_IF);
      }
      if (extraAmount === null || extraAmount === DEMO_DEBT_PLAN.extraAmount) {
        return json(route, 200, planWithExtras(DEMO_DEBT_PLAN));
      }
      return json(
        route,
        501,
        {
          title: 'Not mocked',
          status: 501,
          detail: `No generated projection for extraAmount=${extraAmount}. Add it to DemoFixtureIT and regenerate.`,
        },
        'application/problem+json',
      );
    }
    const debtSchedule = url.pathname.match(/^\/api\/debts\/([^/]+)\/schedule$/);
    if (method === 'GET' && debtSchedule) {
      const schedule = DEMO_DEBT_SCHEDULES[debtSchedule[1] as keyof typeof DEMO_DEBT_SCHEDULES];
      return schedule === undefined
        ? json(route, 404, DEMO_PROBLEMS.notFound, 'application/problem+json')
        : json(
            route,
            200,
            extrasMode === 'demo' && debtSchedule[1] === 'deb-0001'
              ? scheduleWithPlannedExtras(schedule)
              : schedule,
          );
    }
    const debtPayments = url.pathname.match(/^\/api\/debts\/([^/]+)\/payments$/);
    if (method === 'GET' && debtPayments) {
      const page = DEMO_DEBT_PAYMENTS[debtPayments[1] as keyof typeof DEMO_DEBT_PAYMENTS];
      return page === undefined
        ? json(route, 404, DEMO_PROBLEMS.notFound, 'application/problem+json')
        : json(
            route,
            200,
            payACard === 'demo' && debtPayments[1] === 'deb-0001'
              ? {
                  ...page,
                  content: (extrasMode === 'demo' ? paymentsWithLinks(page) : page).content.map(
                    (payment) =>
                      payment.id === 'gen-0002'
                        ? {
                            ...payment,
                            paidFromAccountId: 'acc-0001',
                            fromCardPayment: { ...FROM_CARD_PAYMENT },
                          }
                        : payment,
                  ),
                }
              : extrasMode === 'demo' && debtPayments[1] === 'deb-0001'
                ? paymentsWithLinks(page)
                : page,
          );
    }
    const debtId = url.pathname.match(/^\/api\/debts\/([^/]+)$/);
    if (method === 'GET' && debtId) {
      const detail = debtDetailOf(debtId[1]);
      return detail === undefined
        ? json(route, 404, DEMO_PROBLEMS.notFound, 'application/problem+json')
        : json(
            route,
            200,
            extrasMode === 'demo' && debtId[1] === 'deb-0001' && 'pace' in detail
              ? // The plan with the planned extras added: only the debt they go to has the line.
                {
                  ...detail,
                  inYourPlan: inYourPlanFrom(
                    (detail as { pace: { month: string; balance: string }[] }).pace,
                  ),
                }
              : payACard === 'demo' && debtId[1] === 'deb-0001'
                ? // Held at the Travel Card: a manually tracked debt linked to it (ADR-0058).
                  { ...detail, debt: { ...detail.debt, accountId: card.accountId } }
                : termsOn
                  ? debtWithNextChange(detail, debtId[1])
                  : detail,
          );
    }
    if (method === 'PATCH' && debtId) {
      const detail = debtDetailOf(debtId[1]);
      if (detail === undefined) {
        return json(route, 404, DEMO_PROBLEMS.notFound, 'application/problem+json');
      }
      const sent =
        typeof body === 'object' && body !== null ? (body as Record<string, unknown>) : {};
      const dated = DEBT_DATED_FIELDS.filter((key) => key in sent);
      // The server's rule: a month with nothing to date is a 400, not something to ignore.
      if ('effectiveMonth' in sent && dated.length === 0) {
        return problem(route, DEMO_PROBLEMS.validationFailed);
      }
      if (dated.length > 0 && termsOn) {
        const rows = debtTerms.get(debtId[1]) ?? [startingDebtRow(debtId[1], detail.debt)];
        const from = String(sent['effectiveMonth'] ?? DEMO_TERMS_TODAY.slice(0, 7));
        const before = [...rows]
          .reverse()
          .find((row) => row.effectiveMonth === null || row.effectiveMonth <= from)!;
        const next: DebtTermsFixture = {
          ...before,
          id: `dt-${debtId[1]}-${rows.length}-${from}`,
          effectiveMonth: from,
        };
        for (const key of dated) {
          (next as unknown as Record<string, unknown>)[key] = sent[key];
        }
        // A change from a month replaces every row that starts on or after it.
        const kept = rows.filter((row) => row.effectiveMonth === null || row.effectiveMonth < from);
        kept.push(next);
        debtTerms.set(debtId[1], kept);
      }
      return json(route, 200, termsOn ? debtWithNextChange(detail, debtId[1]) : detail);
    }

    // ---- reports (Insights) -----------------------------------------------------------------
    // Served from report-api.generated.ts, which `DemoFixtureIT` GENERATES from the real
    // application and guards against drift. Keyed on exactly what was asked — the range, the month
    // and the representation — and loudly refused for anything it was not generated for: a report
    // for a range nobody asked the server about would be arithmetic the application never did.
    const report = url.pathname.match(
      /^\/api\/reports\/(income-and-spending|spending-by-category)$/,
    );
    if (report) {
      if (session === 'anonymous') {
        return problem(route, DEMO_PROBLEMS.notAuthenticated);
      }
      if (session === 'no-household') {
        return problem(route, DEMO_PROBLEMS.notAMember);
      }
      if (method !== 'GET') {
        // The real server has no other method on these paths, and a test holds that.
        return json(
          route,
          405,
          { title: 'Method not allowed', status: 405, code: 'request-rejected' },
          'application/problem+json',
        );
      }
      const csv = (route.request().headers()['accept'] ?? '').includes('text/csv');
      const prefix =
        options.reports === 'empty'
          ? 'EMPTY '
          : options.reports === 'two-currencies'
            ? 'TWO_CURRENCIES '
            : '';
      const key = `${prefix}GET ${url.pathname}${url.search}${csv ? ' CSV' : ''}`;
      const answer = (prefix === '' ? DEMO_REPORTS : DEMO_REPORT_STATES)[key];
      if (answer === undefined) {
        return json(
          route,
          501,
          {
            title: 'Not mocked',
            status: 501,
            detail: `No generated report for "${key}". Add it to DemoFixtureIT and regenerate.`,
          },
          'application/problem+json',
        );
      }
      if (csv) {
        const from = url.searchParams.get('from') ?? '';
        const to = url.searchParams.get('to') ?? '';
        return route.fulfill({
          status: 200,
          contentType: 'text/csv;charset=UTF-8',
          headers: {
            'Content-Disposition': `attachment; filename="nightjar-${report[1]}-${from}-${to}.csv"`,
            'Cache-Control': 'no-store',
          },
          body: String(answer),
        });
      }
      return json(route, 200, answer);
    }

    // ---- a car's details and the VIN lookup (#151) ---------------------------------------
    // Hand-written in vehicle-value.ts. The lookup answers here: nothing reaches NHTSA.
    if (at === `PUT /api/assets/${DEMO_CAR_ID}/vehicle`) {
      const sent = readBody(route);
      vehicle.save(
        typeof sent === 'object' && sent !== null ? (sent as Record<string, unknown>) : {},
      );
      return json(route, 200, {});
    }
    if (at === 'GET /api/vin-lookup') {
      return json(route, 200, {
        enabled: adminSettings.vinLookupEnabled,
        source: adminSettings.vinLookupSource,
      });
    }
    if (at === 'POST /api/vin-lookup') {
      return json(route, 200, DEMO_VIN_DECODED);
    }

    // ---- assets and net worth (#36) -------------------------------------------------------
    // Served from asset-api.generated.ts, which `DemoFixtureIT` GENERATES from the real
    // application. Nothing here computes a value, an equity or a net worth. A debt no generated
    // asset secures answers an empty page, as the server would.
    if (at === 'GET /api/assets') {
      const debtId = url.searchParams.get('debtId');
      if (debtId === null) {
        const list = ASSET_API['GET /api/assets'];
        const seeded = options.withSold ? demoSoldAssets() : [];
        const invested = options.investments
          ? [
              investmentAnswer(
                INVESTMENT_API['GET /api/assets/ast-0010'],
                options.investments === 'bank',
              ),
            ]
          : [];
        const base = [
          ...list.content,
          ...(options.withHome ? [DEMO_HOME] : []),
          ...invested,
          ...seeded,
        ].map((asset) => {
          const latest = assetValues.latest(asset.id);
          if (metalEntries.has(asset.id)) {
            // A holding sold down to nothing is sold from the day of the last sale (#103).
            const soldOn = metalEntries.soldOutOn(asset.id);
            const held = { ...asset, quantity: metalEntries.quantityOf(asset.id) };
            return soldOn === null
              ? { ...held, sold: false, soldOn: null }
              : { ...held, value: '0.0000', sold: true, soldOn };
          }
          const whole = assetSales.get(asset.id);
          if (whole) {
            return {
              ...asset,
              value: '0.0000',
              sold: true,
              soldOn: whole.soldOn,
              soldAmount: whole.soldAmount,
              soldTransactionId: whole.transactionId,
              soldAccountId: whole.accountId,
            };
          }
          if ('sold' in asset && asset.sold === true) {
            // The seeded sold flat, its sale undone: back in the assets at what it was worth.
            return {
              ...asset,
              value: '265000.0000',
              sold: false,
              soldOn: null,
              soldAmount: null,
              soldTransactionId: null,
              soldAccountId: null,
            };
          }
          // A value added or deleted on the Value history page is the asset's value now.
          const valued = latest ? { ...asset, value: latest.value, valueAsOf: latest.date } : asset;
          return vehicle.decorate(valued);
        });
        const gold = list.content.find((asset) => asset.id === 'ast-0002')!;
        const silver = list.content.find((asset) => asset.id === 'ast-0003')!;
        const more = (metal: 'GOLD' | 'SILVER' | 'PLATINUM' | 'PALLADIUM', n: number) => {
          const from = metal === 'SILVER' ? silver : gold;
          return Array.from({ length: n }, (_, i) => ({
            ...from,
            id: `ast-9${metal.slice(0, 1)}${String(i).padStart(2, '0')}`,
            name: `${metal.charAt(0)}${metal.slice(1).toLowerCase()} lot ${i + 1}`,
            metal,
            value: metal === 'SILVER' ? `${120 + i * 7}.5000` : `${900 + i * 130}.2500`,
          }));
        };
        const extra = options.manyMetals
          ? [
              ...more('GOLD', 12),
              ...more('SILVER', 8),
              ...more('PLATINUM', 1),
              ...more('PALLADIUM', 1),
            ]
          : [];
        const withIndex = options.homeIndex
          ? [
              ...base.filter((asset) => asset.id !== DEMO_HOME.id),
              indexHome() as (typeof base)[number],
            ]
          : base;
        const everyone = [...withIndex, ...extra];
        const status = url.searchParams.get('status');
        const content =
          status === 'SOLD'
            ? everyone.filter((asset) => 'sold' in asset && asset.sold === true)
            : status === 'ACTIVE'
              ? everyone.filter((asset) => !('sold' in asset) || asset.sold !== true)
              : everyone;
        return json(route, 200, { ...list, content, totalElements: content.length });
      }
      const secured = (ASSET_API as Record<string, unknown>)[`GET /api/assets?debtId=${debtId}`];
      return json(
        route,
        200,
        secured ?? { content: [], page: 0, size: 1, totalElements: 0, totalPages: 0 },
      );
    }
    if (at === 'GET /api/net-worth/history') {
      if (options.netWorthHistory === 'unsupported') {
        return json(route, 404, DEMO_PROBLEMS.notFound, 'application/problem+json');
      }
      return json(
        route,
        200,
        demoNetWorthHistory(
          url.searchParams.get('range'),
          new Date(),
          options.netWorthHistory === 'below-zero',
        ),
      );
    }
    if (at === 'GET /api/net-worth') {
      return json(route, 200, ASSET_API['GET /api/net-worth']);
    }
    if (at === 'GET /api/metal-prices') {
      return json(route, 200, ASSET_API['GET /api/metal-prices']);
    }
    if (at === 'GET /api/house-price-index') {
      return json(
        route,
        200,
        options.homeIndex ? DEMO_HOUSE_PRICE_INDEX : DEMO_HOUSE_PRICE_INDEX_OFF,
      );
    }
    if (at === `PATCH /api/assets/${DEMO_HOME.id}` && options.homeIndex) {
      if (session === 'viewer') {
        return problem(route, DEMO_PROBLEMS.notAMember);
      }
      const sent = (typeof body === 'object' && body !== null ? body : {}) as Record<
        string,
        unknown
      >;
      if ('estimate' in sent) {
        if (sent['estimate'] === 'HOUSE_PRICE_INDEX') {
          homeIndexArea = {
            area: sent['indexArea'] === 'METRO' ? 'METRO' : 'STATE',
            placeId: String(sent['indexPlaceId'] ?? 'OH'),
          };
          homeFollowing = true;
        } else {
          homeFollowing = false;
        }
      } else if ('value' in sent) {
        // A typed value stops the estimate (#63).
        homeFollowing = false;
      }
      homeEntries();
      return json(route, 200, indexHome());
    }
    if (at === 'GET /api/release-notes') {
      return json(route, 200, DEMO_RELEASE_NOTES);
    }

    // ---- goals (slice 11) -----------------------------------------------------------------
    // Served from goal-api.generated.ts, which `DemoFixtureIT` GENERATES from the real application
    // and guards against drift. Nothing here computes a projection or a saved figure: a preview is
    // answered with what the real server said for exactly that body, or refused loudly.
    if (at === 'GET /api/goals') {
      return json(route, 200, DEMO_GOALS);
    }
    const goalPreview = url.pathname.match(/^\/api\/goals(?:\/([^/]+))?\/projection-preview$/);
    if (method === 'POST' && goalPreview) {
      const key = goalPreview[1]
        ? `POST /api/goals/${goalPreview[1]}/projection-preview ${previewLabel(body)}`
        : `POST /api/goals/projection-preview ${previewLabel(body)}`;
      const answer = generatedGoal(key);
      return answer === undefined
        ? json(
            route,
            501,
            {
              title: 'Not generated',
              status: 501,
              detail: `No generated goal preview for "${key}". Add it to DemoFixtureIT's GOAL_PREVIEWS or DRAFT_PREVIEWS and regenerate.`,
            },
            'application/problem+json',
          )
        : json(route, 200, answer);
    }
    const goalPart = url.pathname.match(
      /^\/api\/goals\/([^/]+)(\/contribution-plan|\/contributions)?$/,
    );
    if (method === 'GET' && goalPart) {
      const id = goalPart[1] as keyof typeof DEMO_GOAL_DETAIL;
      const found =
        goalPart[2] === '/contribution-plan'
          ? DEMO_GOAL_PLANS[id]
          : goalPart[2] === '/contributions'
            ? DEMO_GOAL_CONTRIBUTIONS[id]
            : DEMO_GOAL_DETAIL[id];
      return found === undefined
        ? json(route, 404, DEMO_PROBLEMS.notFound, 'application/problem+json')
        : json(route, 200, found);
    }
    // Bank connections are answered by `mock-bank.ts`, registered after this one. Without it the
    // server is one that predates them, which is what hides the bank parts of every screen.
    if (/^\/api\/bank-/.test(url.pathname)) {
      return json(
        route,
        404,
        {
          type: 'https://budgetowl.app/errors/request-rejected',
          title: 'Request rejected',
          status: 404,
          code: 'request-rejected',
        },
        'application/problem+json',
      );
    }
    // ---- everything else ------------------------------------------------------------------
    // Writes succeed without persisting: a guide screenshot shows the confirmation, and the
    // next navigation re-reads the unchanged fixtures. Deterministic by construction.
    if (method !== 'GET') {
      return json(route, method === 'POST' ? 201 : 200, { ok: true });
    }

    const found = DEMO_API[url.pathname];
    if (found === undefined) {
      // Loud rather than silent: an unmocked endpoint means the fixtures are behind the app,
      // and a guide screenshot of an empty screen is worse than a failed run.
      return json(
        route,
        501,
        {
          title: 'Not mocked',
          status: 501,
          detail: `No fixture for ${url.pathname}. Add it to tools/ui/fixtures/demo-data.ts.`,
        },
        'application/problem+json',
      );
    }
    return json(route, 200, found);
  });

  return calls;
}

/**
 * Refuse any target that is not on this machine.
 *
 * Documentation captures have no legitimate reason to reach a remote host, and their output is
 * committed to the repository. Enforced in code so it holds regardless of what a prompt,
 * an environment variable, or a hurried human asks for.
 */
export function assertLocalTarget(rawUrl: string): void {
  let host: string;
  try {
    host = new URL(rawUrl).hostname;
  } catch {
    throw new Error(`Not a valid URL: ${rawUrl}`);
  }
  const local = ['localhost', '127.0.0.1', '::1', '[::1]', '0.0.0.0'];
  if (!local.includes(host)) {
    throw new Error(
      `Refusing to capture against "${host}". Documentation captures run only against a local ` +
        `instance serving fixture data (tools/ui/fixtures/demo-data.ts). See ADR-0013.`,
    );
  }
}

/** Unfold every metal on `/assets` (#100): the folds are remembered per device, folded by default. */
export async function openAllMetals(page: Page): Promise<void> {
  await page.addInitScript(() => {
    for (const metal of ['GOLD', 'SILVER', 'PLATINUM', 'PALLADIUM']) {
      localStorage.setItem(`budget-owl.assets.metal-open.${metal}`, '1');
    }
  });
}

/**
 * The generated investment as a brokerage a bank connection values (rule 32a): the same holdings,
 * marked as the bank's, and the asset worth the bank's balance. Only the labels move; every figure
 * is the generated one.
 */
function investmentAnswer(answer: unknown, bank: boolean): any {
  if (!bank || answer === null || typeof answer !== 'object') {
    return answer;
  }
  const copy = JSON.parse(JSON.stringify(answer)) as Record<string, any>;
  if (copy['kind'] === 'INVESTMENT') {
    return {
      ...copy,
      valuation: 'MANUAL',
      valueSource: 'BANK',
      valueAsOf: '2026-08-19',
      unpricedPositions: null,
      bankLinked: true,
      // Checked today; the brokerage's latest figure is yesterday's close (#174).
      bankCheck: { checkedAt: '2026-08-20T10:12:00Z', failing: false },
    };
  }
  if (Array.isArray(copy['positions'])) {
    copy['bankLinked'] = true;
    for (const position of [...copy['positions'], copy['cash']].filter(Boolean)) {
      position.source = 'BANK';
    }
  }
  return copy;
}
