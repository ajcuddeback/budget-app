/**
 * The Planner's mock API (#54, ADR-0061), kept per page so a change, an undo or an apply shows when
 * the screen reads it back.
 *
 * **A shape fixture, not the application's arithmetic.** It works out each month's figures with
 * simple minor-unit sums so a spec can see a marker, a difference and a real column that moves after
 * an apply. Nothing here pins what the server computes: `ScenarioDifferenceIT` and
 * `ScenarioIdentityIT` do that. The response shapes follow `PlannerResponses` and
 * `mobile/test/fixtures/planner.generated.json`.
 */

/**
 * `debt-bill` is `empty` plus one scenario that removes the Car payment, a bill that pays the Car
 * loan (#135), so a spec can see the removed line say its debt's minimum goes too.
 */
export type PlannerMode = 'demo' | 'empty' | 'debt-bill' | 'unsupported';

type Json = Record<string, unknown>;

interface MockChange {
  id: string;
  seq: number;
  kind: 'ADD' | 'EDIT' | 'REMOVE';
  targetType: 'BILL' | 'INCOME' | 'ENVELOPE' | 'DEBT_PLAN';
  targetId: string | null;
  targetName: string | null;
  /** Fixed at creation for the demo's stale ones; otherwise worked out when read. */
  forcedStatus: 'TARGET_CHANGED' | 'TARGET_GONE' | null;
  targetVersion: number | null;
  payload: Json;
  createdAt: string;
}

interface MockScenario {
  id: string;
  name: string;
  createdBy: string;
  version: number;
  changes: MockChange[];
}

interface RealItem {
  id: string;
  name: string;
  amount: string;
  version: number;
  schedule: Json;
}

export interface PlannerAnswer {
  status: number;
  body?: unknown;
}

const NOW = '2026-08-20T12:00:00Z';
const MONTHLY = (day: number): Json => ({
  kind: 'MONTHLY',
  dayOfMonth: day,
  month: null,
  dayOfWeek: null,
  anchorDate: null,
});

const problem = (status: number, code: string, params: Json = {}): PlannerAnswer => ({
  status,
  body: { type: `https://budgetowl.app/errors/${code}`, title: code, status, code, params },
});

/** `'1450.0000'` → `14500000n`. The fixture's amounts are all plain decimals. */
function cents(amount: string): bigint {
  const negative = amount.startsWith('-');
  const [whole, fraction = ''] = (negative ? amount.slice(1) : amount).split('.');
  const scaled = BigInt(whole + fraction.padEnd(4, '0').slice(0, 4));
  return negative ? -scaled : scaled;
}

function text(value: bigint): string {
  const negative = value < 0n;
  const digits = (negative ? -value : value).toString().padStart(5, '0');
  return `${negative ? '-' : ''}${digits.slice(0, -4)}.${digits.slice(-4)}`;
}

function amountOf(payload: Json): string | null {
  for (const key of ['expectedAmount', 'amount', 'extraAmount']) {
    if (typeof payload[key] === 'string') {
      return payload[key] as string;
    }
  }
  return null;
}

function monthIndex(period: string): number {
  const [year, month] = period.split('-').map(Number);
  return year * 12 + month - 1;
}

function shiftMonth(period: string, step: number): string {
  const total = monthIndex(period) + step;
  const year = Math.floor(total / 12);
  return `${year}-${String(total - year * 12 + 1).padStart(2, '0')}`;
}

export interface PlannerMock {
  /** `null` when the request is not the planner's. */
  handle(method: string, path: string, search: URLSearchParams, body: unknown): PlannerAnswer | null;
}

export function createPlannerMock(
  mode: PlannerMode,
  today: string,
  role: () => 'OWNER' | 'MEMBER' | 'VIEWER',
  debtExtra: string,
): PlannerMock {
  const thisMonth = today.slice(0, 7);
  // One counter per kind of id, so the first scenario is `scn-0001` whatever else was made first.
  const counters = new Map<string, number>();
  const next = (prefix: string): string => {
    const n = (counters.get(prefix) ?? 0) + 1;
    counters.set(prefix, n);
    return `${prefix}-${String(n).padStart(4, '0')}`;
  };

  // The real plan, mutable so an apply moves the real column to meet the scenario's.
  const bills = new Map<string, RealItem>([
    ['bil-0001', { id: 'bil-0001', name: 'Rent', amount: '1450.0000', version: 3, schedule: MONTHLY(1) }],
    ['bil-0003', { id: 'bil-0003', name: 'Phone', amount: '120.0000', version: 0, schedule: MONTHLY(14) }],
    ['bil-0004', { id: 'bil-0004', name: 'Gym', amount: '35.0000', version: 1, schedule: MONTHLY(5) }],
  ]);
  const income = new Map<string, RealItem>([
    ['inc-0001', { id: 'inc-0001', name: 'Salary', amount: '3200.0000', version: 2, schedule: MONTHLY(28) }],
  ]);
  const envelopes = new Map<string, RealItem>([
    ['env-groceries', { id: 'env-groceries', name: 'Groceries', amount: '600.0000', version: 0, schedule: {} }],
    ['env-eating-out', { id: 'env-eating-out', name: 'Eating out', amount: '150.0000', version: 0, schedule: {} }],
  ]);
  /** Bills that pay a debt, by bill id (#135): removing one in a scenario drops that debt's minimum. */
  const debtOfBill = new Map<string, { debtId: string; debtName: string }>();
  if (mode === 'debt-bill') {
    bills.set('bil-0005', {
      id: 'bil-0005',
      name: 'Car payment',
      amount: '342.0000',
      version: 0,
      schedule: MONTHLY(15),
    });
    debtOfBill.set('bil-0005', { debtId: 'debt-0001', debtName: 'Car loan' });
  }
  let plan = { extraAmount: debtExtra, version: 4 };
  /** Debts are paid by the plan: minimums plus its extra, a fixed shape here. */
  const MINIMUMS = '300.0000';

  const scenarios: MockScenario[] = [];
  const change = (
    kind: MockChange['kind'],
    targetType: MockChange['targetType'],
    targetId: string | null,
    targetName: string | null,
    payload: Json,
    forcedStatus: MockChange['forcedStatus'] = null,
    version = 0,
  ): MockChange => ({
    id: next('chg'),
    seq: 0,
    kind,
    targetType,
    targetId,
    targetName,
    forcedStatus,
    targetVersion: kind === 'ADD' ? null : version,
    payload,
    createdAt: NOW,
  });
  const seed = (name: string, changes: MockChange[]): void => {
    scenarios.push({
      id: next('scn'),
      name,
      createdBy: 'user-ada',
      version: 0,
      changes: changes.map((one, index) => ({ ...one, seq: index + 1 })),
    });
  };

  if (mode === 'demo') {
    seed('Pay Tesla off early', [change('EDIT', 'DEBT_PLAN', null, null, { extraAmount: '400.0000' })]);
    seed('New job in March', [
      change('ADD', 'INCOME', 'inc-new-1', 'Consulting', {
        name: 'Consulting',
        amount: '900.0000',
        schedule: { kind: 'MONTHLY', dayOfMonth: 15 },
      }),
      change('ADD', 'BILL', 'bil-new-1', 'Car loan', {
        name: 'Car loan',
        expectedAmount: '310.0000',
        schedule: { kind: 'MONTHLY', dayOfMonth: 10 },
      }),
      change('EDIT', 'BILL', 'bil-0001', 'Rent', { expectedAmount: '1500.0000' }, 'TARGET_CHANGED'),
      change('REMOVE', 'BILL', 'bil-0004', 'Gym', {}, null, 1),
      change('EDIT', 'ENVELOPE', 'env-groceries', 'Groceries', { amount: '650.0000' }),
      change('REMOVE', 'BILL', 'bil-gone', 'Old streaming', {}, 'TARGET_GONE'),
    ]);
  }

  if (mode === 'debt-bill') {
    seed('Without the car loan', [change('REMOVE', 'BILL', 'bil-0005', 'Car payment', {})]);
  }

  /** The debt a removed bill pays, said on its change and on its line. Null for any other change. */
  const debtRemovedBy = (one: MockChange): { debtId: string; debtName: string } | null =>
    one.kind === 'REMOVE' && one.targetType === 'BILL'
      ? (debtOfBill.get(one.targetId ?? '') ?? null)
      : null;

  const itemOf = (type: MockChange['targetType'], id: string | null): RealItem | null =>
    type === 'BILL'
      ? (bills.get(id ?? '') ?? null)
      : type === 'INCOME'
        ? (income.get(id ?? '') ?? null)
        : type === 'ENVELOPE'
          ? (envelopes.get(id ?? '') ?? null)
          : null;

  const statusOf = (one: MockChange, all: MockScenario): string => {
    if (one.forcedStatus) {
      return one.forcedStatus;
    }
    if (one.kind === 'ADD' || one.targetType === 'DEBT_PLAN') {
      return 'APPLIES';
    }
    const target = itemOf(one.targetType, one.targetId);
    void all;
    if (!target) {
      return 'TARGET_GONE';
    }
    return target.version === one.targetVersion ? 'APPLIES' : 'TARGET_CHANGED';
  };

  const changeView = (one: MockChange, all: MockScenario): Json => ({
    id: one.id,
    seq: one.seq,
    kind: one.kind,
    targetType: one.targetType,
    targetId: one.targetId,
    targetName: one.targetName,
    status: statusOf(one, all),
    payload: one.payload,
    createdAt: one.createdAt,
    debtRemoved: debtRemovedBy(one),
  });

  const scenarioView = (one: MockScenario, withChanges: boolean): Json => ({
    id: one.id,
    name: one.name,
    createdBy: one.createdBy,
    changeCount: one.changes.length,
    needsLookCount: one.changes.filter((c) => statusOf(c, one) !== 'APPLIES').length,
    createdAt: NOW,
    updatedAt: NOW,
    version: one.version,
    changes: withChanges ? one.changes.map((c) => changeView(c, one)) : [],
  });

  /** One month, real beside scenario: lines first, then the figures from the lines. */
  function compare(one: MockScenario, month: string): Json {
    type Line = {
      id: string;
      name: string;
      real: string | null;
      scenario: string | null;
      mark: string | null;
      debtRemoved: { debtId: string; debtName: string } | null;
    };
    const live = (map: Map<string, RealItem>): Line[] =>
      [...map.values()].map((item) => ({
        id: item.id,
        name: item.name,
        real: item.amount,
        scenario: item.amount,
        mark: null,
        debtRemoved: null,
      }));
    const lists: Record<string, Line[]> = {
      BILL: live(bills),
      INCOME: live(income),
      ENVELOPE: live(envelopes),
    };
    let extraScenario = plan.extraAmount;
    let extraMark: string | null = null;

    for (const one_ of one.changes) {
      const status = statusOf(one_, one);
      if (one_.targetType === 'DEBT_PLAN') {
        extraScenario = String(one_.payload['extraAmount']);
        extraMark = 'EDITED';
        continue;
      }
      const list = lists[one_.targetType];
      if (status === 'TARGET_GONE') {
        list.push({ id: one_.targetId ?? '', name: one_.targetName ?? '', real: null, scenario: null, mark: 'STALE', debtRemoved: null });
        continue;
      }
      if (one_.kind === 'ADD') {
        const starts = typeof one_.payload['startDate'] === 'string' ? (one_.payload['startDate'] as string) : null;
        const forMonth = typeof one_.payload['month'] === 'string' ? (one_.payload['month'] as string) : null;
        if ((starts && starts.slice(0, 7) > month) || (forMonth && forMonth !== month)) {
          continue;
        }
        list.push({
          id: one_.targetId ?? '',
          name: String(one_.payload['name']),
          real: null,
          scenario: amountOf(one_.payload),
          mark: 'ADDED',
          debtRemoved: null,
        });
        continue;
      }
      const line = list.find((entry) => entry.id === one_.targetId);
      if (!line) {
        continue;
      }
      if (one_.kind === 'REMOVE') {
        line.scenario = null;
        line.mark = 'REMOVED';
        // The debt's minimum goes with the bill in the scenario only. This shape fixture keeps the
        // bill's amount under Bills, so the removal moves What's left by exactly that amount.
        line.debtRemoved = debtRemovedBy(one_);
      } else {
        line.scenario = amountOf(one_.payload) ?? line.scenario;
        line.name = typeof one_.payload['name'] === 'string' ? (one_.payload['name'] as string) : line.name;
        line.mark = 'EDITED';
      }
    }

    const sum = (list: Line[], side: 'real' | 'scenario'): bigint =>
      list.reduce((total, line) => total + (line[side] ? cents(line[side] as string) : 0n), 0n);
    const figures = (side: 'real' | 'scenario'): Record<string, bigint> => {
      const extra = cents(side === 'real' ? plan.extraAmount : extraScenario);
      const bill = sum(lists['BILL'], side);
      const envelope = sum(lists['ENVELOPE'], side);
      const debt = cents(MINIMUMS) + extra;
      const committed = bill + envelope + debt;
      const earned = sum(lists['INCOME'], side);
      return {
        income: earned,
        billsExcludingDebts: bill,
        envelopesAllocated: envelope,
        debtPayments: debt,
        goalsSetAside: 0n,
        committed,
        left: earned - committed,
      };
    };
    const real = figures('real');
    const scenario = figures('scenario');
    const asText = (values: Record<string, bigint>): Json =>
      Object.fromEntries(Object.entries(values).map(([key, value]) => [key, text(value)]));
    const difference = Object.fromEntries(
      Object.keys(real).map((key) => [key, scenario[key] - real[key]]),
    );
    return {
      month,
      currency: 'USD',
      real: asText(real),
      scenario: asText(scenario),
      difference: asText(difference),
      bills: lists['BILL'],
      income: lists['INCOME'],
      envelopes: lists['ENVELOPE'],
      debtPlanExtra: { real: plan.extraAmount, scenario: extraScenario, mark: extraMark },
      changes: one.changes.map((c) => changeView(c, one)),
      note:
        month > thisMonth
          ? { code: 'future-month-counts-todays-debts', message: 'A future month counts the debts unpaid today.' }
          : null,
    };
  }

  const readOnly = (): PlannerAnswer | null =>
    role() === 'VIEWER' ? problem(403, 'read-only-role') : null;
  const field = (body: unknown, name: string): unknown =>
    typeof body === 'object' && body !== null ? (body as Json)[name] : undefined;

  return {
    handle(method, path, search, body) {
      if (mode === 'unsupported') {
        return null;
      }

      // ---- the real items a form starts from and an apply confirms ------------------------
      const real = /^\/api\/(bills|income|envelopes)\/([^/]+)$/.exec(path);
      if (real && method === 'GET') {
        const map = real[1] === 'bills' ? bills : real[1] === 'income' ? income : envelopes;
        const item = map.get(real[2]);
        if (!item) {
          return real[2].startsWith('bil-') || real[2].startsWith('inc-') || real[2].startsWith('env-')
            ? problem(404, 'not-found')
            : null;
        }
        return {
          status: 200,
          body: {
            id: item.id,
            name: item.name,
            expectedAmount: item.amount,
            amount: item.amount,
            schedule: item.schedule,
            startDate: null,
            version: item.version,
          },
        };
      }
      if (method === 'GET' && path === '/api/debt-plan') {
        return { status: 200, body: { extraAmount: plan.extraAmount, version: plan.version } };
      }

      if (path !== '/api/scenarios' && !path.startsWith('/api/scenarios/')) {
        return null;
      }
      const parts = path.split('/').slice(3);
      const one = scenarios.find((s) => s.id === parts[0]);

      if (parts.length === 0) {
        if (method === 'GET') {
          return {
            status: 200,
            body: {
              content: scenarios.map((s) => scenarioView(s, false)),
              page: 0,
              size: 50,
              totalElements: scenarios.length,
              totalPages: 1,
            },
          };
        }
        const refused = readOnly();
        if (refused) {
          return refused;
        }
        if (scenarios.length >= 10) {
          return problem(409, 'scenario-limit-reached');
        }
        const name = String(field(body, 'name') ?? '').trim();
        if (scenarios.some((s) => s.name.toLowerCase() === name.toLowerCase())) {
          return problem(409, 'scenario-name-taken');
        }
        const source = scenarios.find((s) => s.id === field(body, 'copyOf'));
        const made: MockScenario = {
          id: next('scn'),
          name,
          createdBy: 'user-ada',
          version: 0,
          changes: (source?.changes ?? []).map((c) => ({ ...c, id: next('chg') })),
        };
        scenarios.push(made);
        return { status: 201, body: scenarioView(made, true) };
      }

      if (!one) {
        return problem(404, 'not-found');
      }
      if (parts.length === 1) {
        if (method === 'GET') {
          return { status: 200, body: scenarioView(one, true) };
        }
        const refused = readOnly();
        if (refused) {
          return refused;
        }
        if (method === 'DELETE') {
          scenarios.splice(scenarios.indexOf(one), 1);
          return { status: 204 };
        }
        if (field(body, 'version') !== one.version) {
          return problem(409, 'stale-version');
        }
        one.name = String(field(body, 'name'));
        one.version += 1;
        return { status: 200, body: scenarioView(one, true) };
      }

      if (parts[1] === 'comparison') {
        const month = search.get('month') ?? shiftMonth(thisMonth, 1);
        if (!/^\d{4}-\d{2}$/.test(month) || month < thisMonth || month > shiftMonth(thisMonth, 24)) {
          return problem(400, 'validation-failed', { field: 'month' });
        }
        return { status: 200, body: compare(one, month) };
      }

      if (parts[1] === 'changes') {
        const refused = method === 'GET' ? null : readOnly();
        if (refused) {
          return refused;
        }
        const target = one.changes.find((c) => c.id === parts[2]);
        if (parts.length === 2 && method === 'POST') {
          if (one.changes.length >= 100) {
            return problem(409, 'scenario-change-limit-reached');
          }
          const kind = field(body, 'kind') as MockChange['kind'];
          const type = field(body, 'targetType') as MockChange['targetType'];
          const targetId = (field(body, 'targetId') as string | undefined) ?? null;
          const payload = (field(body, 'payload') as Json | undefined) ?? {};
          if (amountOf(payload) === null && kind !== 'REMOVE') {
            return problem(400, 'validation-failed', { field: 'payload' });
          }
          const clash = one.changes.find(
            (c) => c.targetType === type && (type === 'DEBT_PLAN' || c.targetId === targetId),
          );
          if (clash && kind !== 'ADD') {
            return problem(409, 'scenario-change-exists', { changeId: clash.id });
          }
          const item = kind === 'ADD' ? null : itemOf(type, targetId);
          if (kind !== 'ADD' && type !== 'DEBT_PLAN' && !item) {
            return problem(404, 'not-found');
          }
          const made: MockChange = {
            id: next('chg'),
            seq: one.changes.length + 1,
            kind,
            targetType: type,
            targetId:
              kind === 'ADD' ? next(type === 'BILL' ? 'bil-new' : type === 'INCOME' ? 'inc-new' : 'env-new') : targetId,
            targetName: kind === 'ADD' ? String(payload['name'] ?? '') : (item?.name ?? null),
            forcedStatus: null,
            targetVersion: kind === 'ADD' ? null : type === 'DEBT_PLAN' ? plan.version : (item?.version ?? 0),
            payload,
            createdAt: NOW,
          };
          one.changes.push(made);
          return { status: 201, body: changeView(made, one) };
        }
        if (!target) {
          return problem(404, 'not-found');
        }
        if (parts.length === 3 && method === 'PATCH') {
          target.payload = (field(body, 'payload') as Json | undefined) ?? {};
          target.forcedStatus = null;
          if (target.kind !== 'ADD' && target.targetType !== 'DEBT_PLAN') {
            target.targetVersion = itemOf(target.targetType, target.targetId)?.version ?? target.targetVersion;
          }
          return { status: 200, body: changeView(target, one) };
        }
        if (parts.length === 3 && method === 'DELETE') {
          one.changes.splice(one.changes.indexOf(target), 1);
          one.changes.forEach((c, index) => (c.seq = index + 1));
          return { status: 204 };
        }
        if (parts.length === 4 && parts[3] === 'apply' && method === 'POST') {
          const status = statusOf(target, one);
          if (status === 'TARGET_GONE' || status === 'UNREADABLE') {
            return problem(422, 'scenario-change-not-applicable');
          }
          const version = field(body, 'targetVersion');
          const live =
            target.targetType === 'DEBT_PLAN' ? plan.version : (itemOf(target.targetType, target.targetId)?.version ?? 0);
          if (target.kind !== 'ADD') {
            if (typeof version !== 'number') {
              return problem(400, 'validation-failed', { field: 'targetVersion' });
            }
            if (version !== live) {
              return problem(409, 'stale-version');
            }
          }
          applyToReal(target);
          one.changes.splice(one.changes.indexOf(target), 1);
          one.changes.forEach((c, index) => (c.seq = index + 1));
          return {
            status: 200,
            body: {
              kind: target.kind,
              targetType: target.targetType,
              targetId: target.targetId,
              scenario: scenarioView(one, true),
            },
          };
        }
      }
      return problem(404, 'not-found');
    },
  };

  /** The real plan after one change is applied: the real column moves to meet the scenario's. */
  function applyToReal(one: MockChange): void {
    const amount = amountOf(one.payload);
    if (one.targetType === 'DEBT_PLAN') {
      plan = { extraAmount: amount ?? plan.extraAmount, version: plan.version + 1 };
      return;
    }
    const map = one.targetType === 'BILL' ? bills : one.targetType === 'INCOME' ? income : envelopes;
    if (one.kind === 'ADD') {
      const id = one.targetId ?? next('item');
      map.set(id, {
        id,
        name: String(one.payload['name']),
        amount: amount ?? '0.0000',
        version: 0,
        schedule: (one.payload['schedule'] as Json | undefined) ?? {},
      });
    } else if (one.kind === 'REMOVE') {
      map.delete(one.targetId ?? '');
    } else {
      const item = map.get(one.targetId ?? '');
      if (item) {
        item.amount = amount ?? item.amount;
        item.name = typeof one.payload['name'] === 'string' ? (one.payload['name'] as string) : item.name;
        item.version += 1;
      }
    }
  }
}
