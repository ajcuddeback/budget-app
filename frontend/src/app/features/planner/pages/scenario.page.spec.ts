import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import {
  ActivatedRoute,
  ParamMap,
  Router,
  convertToParamMap,
  provideRouter,
} from '@angular/router';
import { BehaviorSubject, Observable, Subject, of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { HouseholdRole } from '../../../core/auth.models';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import { currentPeriod, shiftPeriod } from '../../../core/period';
import { change, comparison, run, scenario } from '../../../testing/planner';
import {
  OWNER,
  OWNER_MEMBERSHIP,
  FakeAuth,
  apiError,
  buttonNamed,
  fakeAuth,
  settle,
  type,
} from '../../../testing/helpers';
import { Comparison, ComparisonLine, RealItem } from '../data/planner.models';
import { PlannerService } from '../data/planner.service';
import { HouseholdService } from '../../household/data/household.service';
import { PlannerListStore } from '../data/planner-list.store';
import { RealItemsService } from '../data/real-items.service';
import { ScenarioPage } from './scenario.page';

const RENT: RealItem = {
  name: 'Rent',
  amount: '1450.0000',
  schedule: { kind: 'MONTHLY', dayOfMonth: 1, month: null, dayOfWeek: null, anchorDate: null },
  startDate: null,
  version: 7,
};

describe('ScenarioPage', () => {
  let auth: FakeAuth;
  const service = {
    get: vi.fn(),
    comparison: vi.fn(),
    run: vi.fn(),
    rename: vi.fn(),
    addChange: vi.fn(),
    replaceChange: vi.fn(),
    removeChange: vi.fn(),
    apply: vi.fn(),
    list: vi.fn(),
    create: vi.fn(),
    remove: vi.fn(),
  };
  const real = { read: vi.fn() };

  async function render(
    options: { role?: HouseholdRole; compared?: Comparison; ids?: Observable<ParamMap> } = {},
  ): Promise<ComponentFixture<ScenarioPage>> {
    auth = fakeAuth({
      ...OWNER,
      household: { ...OWNER_MEMBERSHIP, role: options.role ?? 'OWNER' },
    });
    for (const fn of [...Object.values(service), real.read]) fn.mockReset();
    service.get.mockReturnValue(of(scenario()));
    service.comparison.mockReturnValue(of(options.compared ?? comparison()));
    service.run.mockReturnValue(of(run()));
    real.read.mockReturnValue(of(RENT));
    service.list.mockReturnValue(
      of({ content: [scenario()], page: 0, size: 50, totalElements: 1, totalPages: 1 }),
    );
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: auth },
        { provide: PlannerService, useValue: service },
        { provide: RealItemsService, useValue: real },
        { provide: HouseholdService, useValue: { members: () => of([]) } },
        PlannerListStore,
        {
          provide: ActivatedRoute,
          useValue: { paramMap: options.ids ?? of(convertToParamMap({ id: 's1' })) },
        },
      ],
    });
    await TestBed.inject(I18nService).use('en-US');
    const fixture = TestBed.createComponent(ScenarioPage);
    await settle(fixture);
    return fixture;
  }

  const root = (fixture: ComponentFixture<ScenarioPage>): HTMLElement => fixture.nativeElement;
  const text = (fixture: ComponentFixture<ScenarioPage>): string =>
    (root(fixture).textContent ?? '').replace(/\s+/g, ' ');

  it('opens on next month and asks for exactly that month', async () => {
    await render();

    expect(service.comparison).toHaveBeenCalledWith('s1', shiftPeriod(currentPeriod(), 1));
  });

  it('shows real, scenario and the difference in words, with the marker on the line', async () => {
    const fixture = await render();

    const figures = text(fixture);
    expect(figures).toContain('$1,150.00');
    expect(figures).toContain('$1,100.00');
    // The difference is the server's, said with a sign and words: never colour alone.
    expect(figures).toContain('-$50.00 less left');
    expect(figures).toContain('+$50.00 more');
    expect(root(fixture).querySelector('app-chip')?.textContent).toContain('Changed');
  });

  it('calls a line whose change needs a look by the Changes list word, not Changed (#91)', async () => {
    const fixture = await render({
      compared: comparison({
        changes: [change({ status: 'TARGET_CHANGED' })],
        bills: [
          {
            id: 'b1',
            name: 'Rent',
            real: '1450.0000',
            scenario: '1500.0000',
            mark: 'EDITED',
            needsLook: true,
          },
        ],
        debtPlanExtra: { real: '0.0000', scenario: '50.0000', mark: 'EDITED', needsLook: false },
      }),
    });

    const tags = Array.from(root(fixture).querySelectorAll('app-chip')).map((t) =>
      t.textContent?.trim(),
    );
    // Rent's line and its change say the same word; the change also keeps its kind, Changed, and
    // the debt plan's line, which applies, is Changed.
    expect(tags.filter((tag) => tag === 'Needs a look')).toHaveLength(2);
    expect(tags.filter((tag) => tag === 'Changed')).toHaveLength(2);
  });

  it('keeps a line its own word from a server that does not say needsLook', async () => {
    const fixture = await render({
      compared: comparison({ changes: [change({ status: 'TARGET_CHANGED' })] }),
    });

    const tags = Array.from(root(fixture).querySelectorAll('app-comparison-lines app-chip')).map(
      (t) => t.textContent?.trim(),
    );
    expect(tags).toContain('Changed');
    expect(tags).not.toContain('Needs a look');
  });

  it('says the paid-off note as one line', async () => {
    const fixture = await render({
      compared: comparison({ note: { code: 'paid-off-debts-left-out', message: 'x' } }),
    });

    expect(text(fixture)).toContain(
      'A debt your plan pays off before this month is left out, with its bill.',
    );
  });

  it('reads the next 12 months once on arrival and shows them', async () => {
    const fixture = await render();

    expect(service.run).toHaveBeenCalledTimes(1);
    expect(service.run).toHaveBeenCalledWith('s1');
    expect(text(fixture)).toContain('Next 12 months');
    expect(root(fixture).querySelectorAll('app-comparison-run tbody tr')).toHaveLength(12);
  });

  it('re-reads the 12 months after a change but not when only the month changes', async () => {
    const fixture = await render();
    service.removeChange.mockReturnValue(of(undefined));

    await fixture.componentInstance['pickMonth']({
      target: { value: shiftPeriod(currentPeriod(), 2) },
    } as unknown as Event);
    await settle(fixture);
    expect(service.run).toHaveBeenCalledTimes(1);

    await fixture.componentInstance['undo'](change());
    await settle(fixture);
    expect(service.run).toHaveBeenCalledTimes(2);
  });

  it('writes both halves of a one-tap removal to the scenario it started on (#186)', async () => {
    const ids = new BehaviorSubject(convertToParamMap({ id: 's1' }));
    const fixture = await render({ ids });
    const removed = new Subject<void>();
    service.removeChange.mockReturnValue(removed);
    service.addChange.mockReturnValue(of(change()));

    const removing = fixture.componentInstance['remove'](
      'BILL',
      { id: 'b1', name: 'Rent' } as ComparisonLine,
      change(),
    );
    // Another scenario opens between the two writes.
    ids.next(convertToParamMap({ id: 's2' }));
    removed.next();
    removed.complete();
    await removing;

    expect(service.removeChange).toHaveBeenCalledWith('s1', expect.anything());
    expect(service.addChange).toHaveBeenCalledWith(
      's1',
      expect.objectContaining({ kind: 'REMOVE' }),
    );
  });

  it('keeps the last 12 months and offers a retry when a re-read fails', async () => {
    const fixture = await render();
    service.run.mockReturnValue(throwError(() => apiError(429, 'rate-limited')));

    await fixture.componentInstance['refreshRun']();
    await settle(fixture);

    const section = root(fixture).querySelector('[aria-labelledby="run-heading"]')!;
    expect(section.querySelector('[role="alert"]')?.textContent).toContain('Too many');
    expect(section.querySelectorAll('tbody tr')).toHaveLength(12);
    service.run.mockReturnValue(of(run()));
    buttonNamed(section as HTMLElement, 'Try again')!.click();
    await settle(fixture);
    expect(section.querySelector('[role="alert"]')).toBeNull();
  });

  it('gives a viewer the figures and the changes and no control that writes', async () => {
    const fixture = await render({ role: 'VIEWER' });

    expect(text(fixture)).toContain('Rent');
    expect(text(fixture)).toContain('You can look, not change.');
    const buttons = Array.from(root(fixture).querySelectorAll('button')).map((b) => b.textContent);
    expect(buttons.join(' ')).not.toMatch(/Add|Edit|Remove|Undo|Apply|Rename|Duplicate|Delete/);
  });

  it('keeps the last figures and says when to try again on a 429', async () => {
    const fixture = await render();
    const limited = apiError(429, 'rate-limited');
    service.comparison.mockReturnValue(throwError(() => limited));

    await fixture.componentInstance['pickMonth']({
      target: { value: shiftPeriod(currentPeriod(), 2) },
    } as unknown as Event);
    await settle(fixture);

    expect(root(fixture).querySelector('[role="alert"]')?.textContent).toContain('Too many');
    expect(text(fixture)).toContain('$1,100.00');
    expect(buttonNamed(root(fixture), 'Try again')).toBeTruthy();
  });

  it('sends a bill edit with only the amount that differs, as a string, from a date', async () => {
    const fixture = await render({ compared: comparison({ changes: [] }) });
    service.addChange.mockReturnValue(of(change()));

    root(fixture).querySelector<HTMLButtonElement>('button[aria-label="Edit Rent"]')!.click();
    await settle(fixture);
    type(root(fixture), '#chg-amount', '1500');
    root(fixture).querySelector<HTMLButtonElement>('dialog button[type="submit"]')!.click();
    await settle(fixture);

    expect(service.addChange).toHaveBeenCalledWith('s1', {
      kind: 'EDIT',
      targetType: 'BILL',
      targetId: 'b1',
      // From the date asked, today unless changed: the real bill's rule (#85).
      payload: {
        expectedAmount: '1500',
        effectiveFrom: expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/),
      },
    });
  });

  describe('removing a bill that pays a debt (#135)', () => {
    const debt = { debtId: 'd1', debtName: 'Car loan' };
    const removal = change({
      kind: 'REMOVE',
      targetName: 'Car payment',
      targetId: 'b2',
      payload: {},
      debtRemoved: debt,
    });
    const compared = (): Comparison =>
      comparison({
        bills: [
          {
            id: 'b2',
            name: 'Car payment',
            real: '342.0000',
            scenario: null,
            mark: 'REMOVED',
            debtRemoved: debt,
          },
          { id: 'b3', name: 'Phone', real: '30.0000', scenario: '30.0000', mark: null },
        ],
        changes: [removal],
      });

    it('says on the removed line that its debt goes too, and only there', async () => {
      const fixture = await render({ compared: compared() });

      const rows = Array.from(root(fixture).querySelectorAll('li.line'));
      const car = rows.find((row) => row.textContent?.includes('Car payment'))!;
      const phone = rows.find((row) => row.textContent?.includes('Phone'))!;
      expect(car.textContent).toContain("Its debt's minimum goes too, in this scenario only.");
      expect(phone.textContent).not.toContain('minimum goes too');
    });

    it('warns in the apply confirmation that the real budget keeps counting the minimum', async () => {
      const fixture = await render({ compared: compared() });
      service.get.mockReturnValue(of(scenario({ changes: [removal] })));

      buttonNamed(root(fixture), 'Apply to my budget').click();
      await settle(fixture);

      const dialog = root(fixture).querySelector('dialog')!;
      expect(dialog.textContent).toContain(
        "Your real budget still counts Car loan's minimum. Pay it off or archive it there.",
      );
    });

    it('shows no such warning for an ordinary change', async () => {
      const fixture = await render();

      buttonNamed(root(fixture), 'Apply to my budget').click();
      await settle(fixture);

      expect(root(fixture).querySelector('dialog')!.textContent).not.toContain('minimum');
    });
  });

  describe('a goal change (#136)', () => {
    const NEXT = shiftPeriod(currentPeriod(), 1);
    const LATER = shiftPeriod(currentPeriod(), 3);
    const JAPAN: RealItem = {
      name: 'Japan',
      amount: '110.0000',
      schedule: null,
      startDate: null,
      version: 4,
      period: NEXT,
    };
    const raise = change({
      id: 'g1',
      targetType: 'GOAL',
      targetId: 'goal1',
      targetName: 'Japan',
      payload: { fromPeriod: NEXT, monthlyAmount: '200.0000' },
    });
    const pause = change({
      id: 'g2',
      targetType: 'GOAL',
      targetId: 'goal1',
      targetName: 'Japan',
      payload: { fromPeriod: LATER, monthlyAmount: '0' },
    });
    const compared = (changed: ReturnType<typeof change>, pausedFrom: string | null = null) =>
      comparison({
        goals: [
          {
            id: 'goal1',
            name: 'Japan',
            real: '110.0000',
            scenario: pausedFrom ? '0.0000' : '200.0000',
            mark: 'EDITED',
            pausedFrom,
          },
          { id: 'goal2', name: 'Roof', real: '75.0000', scenario: '75.0000', mark: null },
        ],
        changes: [changed],
      });

    it('lists every goal with its real and scenario amount, and marks only the changed one', async () => {
      const fixture = await render({ compared: compared(raise) });

      const rows = Array.from(
        root(fixture).querySelectorAll('section[aria-label="Goals"] li.line'),
      );
      expect(rows).toHaveLength(2);
      const [japan, roof] = rows.map((row) => (row.textContent ?? '').replace(/\s+/g, ' '));
      expect(japan).toContain('Japan');
      expect(japan).toContain('Changed');
      expect(japan).toContain('$110.00');
      expect(japan).toContain('$200.00');
      expect(roof).toContain('Roof');
      expect(roof).not.toContain('Changed');
      // A plan figure that moves no money says so.
      expect(text(fixture)).toContain('A plan only. No money moves into or out of a goal.');
    });

    it('says a paused goal is paused from that month', async () => {
      const fixture = await render({ compared: compared(pause, LATER) });

      expect(text(fixture)).toContain('Paused from');
      expect(text(fixture)).toContain('Nothing set aside from');
    });

    it('says when a change starts later than the month shown', async () => {
      const fixture = await render({ compared: compared(pause) });
      expect(text(fixture)).toContain('Pauses from');
      expect(text(fixture)).not.toContain('Paused from');

      const lift = change({
        id: 'g3',
        targetType: 'GOAL',
        targetId: 'goal1',
        targetName: 'Japan',
        payload: { fromPeriod: LATER, monthlyAmount: '200.0000' },
      });
      const later = await render({ compared: compared(lift) });
      expect(text(later)).toContain('Changes to $200.00 from');
      // A change that starts in the month shown needs no hint.
      const now = await render({ compared: compared(raise) });
      expect(text(now)).not.toContain('Changes to');
      expect(text(now)).not.toContain('Pauses from');
    });

    it('offers no remove for a goal, and no add', async () => {
      const fixture = await render({ compared: compared(raise) });

      const goals = root(fixture).querySelector('section[aria-label="Goals"]')!;
      expect(goals.querySelector('[aria-label="Remove Japan from this scenario"]')).toBeNull();
      expect(goals.textContent).not.toContain('Add');
    });

    it('sends the month and the amount as strings, and zero to pause', async () => {
      const fixture = await render({ compared: compared(raise) });
      real.read.mockReturnValue(of(JAPAN));
      service.addChange.mockReturnValue(of(raise));
      service.replaceChange.mockReturnValue(of(raise));

      root(fixture)
        .querySelector<HTMLButtonElement>(
          'section[aria-label="Goals"] button[aria-label="Edit Roof"]',
        )!
        .click();
      await settle(fixture);
      type(root(fixture), '#chg-amount', '0');
      root(fixture).querySelector<HTMLButtonElement>('dialog button[type="submit"]')!.click();
      await settle(fixture);

      expect(service.addChange).toHaveBeenCalledWith('s1', {
        kind: 'EDIT',
        targetType: 'GOAL',
        targetId: 'goal2',
        payload: { fromPeriod: NEXT, monthlyAmount: '0' },
      });
      // The real plan is read for the month the change starts from.
      expect(real.read).toHaveBeenCalledWith('GOAL', 'goal2', NEXT);
    });

    it('says in the confirmation what the goal becomes, and sends the goal version', async () => {
      const fixture = await render({ compared: compared(raise) });
      real.read.mockReturnValue(of(JAPAN));
      service.apply.mockReturnValue(of({}));

      buttonNamed(root(fixture), 'Apply to my budget').click();
      await settle(fixture);

      const dialog = root(fixture).querySelector('dialog')!;
      expect(dialog.textContent).toContain("Change Japan's monthly amount from");
      expect(dialog.textContent).toContain('$110.00');
      expect(dialog.textContent).toContain('$200.00');
      expect(real.read).toHaveBeenCalledWith('GOAL', 'goal1', NEXT);

      buttonNamed(dialog, 'Apply').click();
      await settle(fixture);

      expect(service.apply).toHaveBeenCalledWith('s1', 'g1', {
        targetVersion: 4,
        today: expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/),
      });
      expect(text(fixture)).toContain('Applied. Japan is now $200.00 a month from');
    });

    it('words a pause in the confirmation and in the result', async () => {
      const fixture = await render({ compared: compared(pause, LATER) });
      real.read.mockReturnValue(of(JAPAN));
      service.apply.mockReturnValue(of({}));

      buttonNamed(root(fixture), 'Apply to my budget').click();
      await settle(fixture);

      const dialog = root(fixture).querySelector('dialog')!;
      expect(dialog.textContent).toContain('Pause Japan from');
      buttonNamed(dialog, 'Apply').click();
      await settle(fixture);
      expect(text(fixture)).toContain('Applied. Japan is paused from');
    });

    it('shows the past-month refusal in the confirmation and keeps the change', async () => {
      const fixture = await render({ compared: compared(raise) });
      real.read.mockReturnValue(of(JAPAN));
      service.apply.mockReturnValue(throwError(() => apiError(422, 'goal-plan-period-past')));

      buttonNamed(root(fixture), 'Apply to my budget').click();
      await settle(fixture);
      buttonNamed(root(fixture).querySelector('dialog')!, 'Apply').click();
      await settle(fixture);

      // A refusal of the real write is said in the dialog, which stays open and can be tried
      // again once the change is fixed: it is not "gone".
      const dialog = root(fixture).querySelector('dialog')!;
      expect(dialog.textContent).not.toContain('This is gone from your real budget.');
      expect(dialog.querySelector('[role="alert"]')).not.toBeNull();
      expect(buttonNamed(dialog, 'Apply').disabled).toBe(false);
      expect(service.apply).toHaveBeenCalledTimes(1);
    });
  });

  it('asks before applying, shows real to new, and sends the real version', async () => {
    const fixture = await render();
    service.apply.mockReturnValue(of({}));

    buttonNamed(root(fixture), 'Apply to my budget').click();
    await settle(fixture);

    const dialog = root(fixture).querySelector('dialog')!;
    expect(dialog.textContent).toContain('Change Rent in your real budget.');
    expect(dialog.textContent).toContain('$1,450.00');
    expect(dialog.textContent).toContain('$1,500.00');
    expect(service.apply).not.toHaveBeenCalled();

    buttonNamed(dialog, 'Apply').click();
    await settle(fixture);

    expect(service.apply).toHaveBeenCalledWith('s1', 'c1', {
      targetVersion: 7,
      today: expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/),
    });
    expect(text(fixture)).toContain('Applied. Rent is now $1,500.00 in your budget.');
  });

  it('re-reads the real item on a stale version and asks again, writing nothing more', async () => {
    const fixture = await render();
    service.apply.mockReturnValue(throwError(() => apiError(409, 'stale-version')));

    buttonNamed(root(fixture), 'Apply to my budget').click();
    await settle(fixture);
    real.read.mockReturnValue(of({ ...RENT, amount: '1475.0000', version: 8 }));
    buttonNamed(root(fixture).querySelector('dialog')!, 'Apply').click();
    await settle(fixture);

    const dialog = root(fixture).querySelector('dialog')!;
    expect(dialog.textContent).toContain('Your real budget changed. Check the new values.');
    expect(dialog.textContent).toContain('$1,475.00');
    expect(service.apply).toHaveBeenCalledTimes(1);
  });

  it('says a gone target is gone and does not offer to apply again', async () => {
    const fixture = await render();
    service.apply.mockReturnValue(
      throwError(() => apiError(422, 'scenario-change-not-applicable')),
    );

    buttonNamed(root(fixture), 'Apply to my budget').click();
    await settle(fixture);
    buttonNamed(root(fixture).querySelector('dialog')!, 'Apply').click();
    await settle(fixture);

    const dialog = root(fixture).querySelector('dialog')!;
    expect(dialog.textContent).toContain('This is gone from your real budget.');
    expect(buttonNamed(dialog, 'Apply').disabled).toBe(true);
  });

  it('undoes a change from the list', async () => {
    const fixture = await render();
    service.removeChange.mockReturnValue(of(undefined));

    root(fixture)
      .querySelector<HTMLButtonElement>('button[aria-label="Undo change to Rent"]')!
      .click();
    await settle(fixture);

    expect(service.removeChange).toHaveBeenCalledWith('s1', 'c1');
  });

  it('shows the difference the server sent, never one it worked out', async () => {
    const fixture = await render({
      compared: comparison({
        real: { ...comparison().real, left: '25.9000' },
        scenario: { ...comparison().scenario, left: '225.9000' },
        // Deliberately not scenario minus real: the page must show this figure as given.
        difference: { ...comparison().difference, left: '999.0000' },
      }),
    });

    const sides = root(fixture)
      .querySelector('app-side-by-side')!
      .textContent!.replace(/\s+/g, ' ');
    expect(sides).toContain('Real budget$25.90still free');
    expect(sides).toContain('This scenario$225.90still free');
    expect(sides).toContain('+$999.00');
    expect(sides).toContain('more still free');
    expect(sides).not.toContain('$200.00');
  });

  it('says a lower scenario with a minus sign and words', async () => {
    const fixture = await render();

    expect(root(fixture).querySelector('app-side-by-side')!.textContent).toContain('−$50.00');
    expect(root(fixture).querySelector('app-side-by-side')!.textContent).toContain(
      'less still free',
    );
  });

  it('says each change in one line: its name, its kind, and real to scenario', async () => {
    const fixture = await render();

    const row = root(fixture).querySelector('app-change-list li')!.textContent!;
    expect(row).toContain('Rent');
    expect(row).toContain('Changed');
    expect(row).toContain('$1,450.00 → $1,500.00');
  });

  it('opens every figure of the month on Add a change', async () => {
    const fixture = await render();
    const all = root(fixture).querySelector<HTMLDetailsElement>('details.all')!;
    expect(all.open).toBe(false);

    buttonNamed(root(fixture), 'Add a change').click();
    await settle(fixture);

    expect(all.open).toBe(true);
    expect(buttonNamed(all, 'Add a bill')).toBeTruthy();
  });

  it('duplicates through copyOf and opens the copy', async () => {
    const fixture = await render();
    service.create.mockReturnValue(of(scenario({ id: 's9' })));
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    root(fixture)
      .querySelector<HTMLButtonElement>('button[aria-label="Duplicate Pay the car off early"]')!
      .click();
    await settle(fixture);
    root(fixture).querySelector<HTMLButtonElement>('dialog button[type="submit"]')!.click();
    await settle(fixture);

    expect(service.create).toHaveBeenCalledWith({
      name: 'Pay the car off early copy',
      copyOf: 's1',
    });
    expect(navigate).toHaveBeenCalledWith(['/planner', 's9']);
  });

  it('asks before deleting, says the real budget is not affected, then goes back', async () => {
    const fixture = await render();
    service.remove.mockReturnValue(of(undefined));
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    root(fixture)
      .querySelector<HTMLButtonElement>('button[aria-label="Delete Pay the car off early"]')!
      .click();
    await settle(fixture);
    expect(root(fixture).querySelector('dialog')?.textContent).toContain(
      "Your real budget isn't affected.",
    );
    expect(service.remove).not.toHaveBeenCalled();

    buttonNamed(root(fixture).querySelector('dialog')!, 'Delete').click();
    await settle(fixture);

    expect(service.remove).toHaveBeenCalledWith('s1');
    expect(navigate).toHaveBeenCalledWith(['/planner']);
  });
  it('acts on the scenario on screen when an earlier one answers late', async () => {
    const ids = new BehaviorSubject(convertToParamMap({ id: 's0' }));
    const slow = new Subject<ReturnType<typeof scenario>>();
    const fixture = await render({ ids });
    service.get.mockImplementation((id: string) =>
      id === 's1' ? slow : of(scenario({ id: 's2', name: 'Cheaper flat' })),
    );
    service.remove.mockReturnValue(of(undefined));
    vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    ids.next(convertToParamMap({ id: 's1' }));
    await settle(fixture);
    expect(service.get).toHaveBeenCalledWith('s1');
    ids.next(convertToParamMap({ id: 's2' }));
    await settle(fixture);
    slow.next(scenario());
    slow.complete();
    await settle(fixture);

    expect(service.get).toHaveBeenCalledWith('s1');

    expect(text(fixture)).toContain('Cheaper flat');
    expect(text(fixture)).not.toContain('Pay the car off early');
    root(fixture)
      .querySelector<HTMLButtonElement>('button[aria-label="Delete Cheaper flat"]')!
      .click();
    await settle(fixture);
    buttonNamed(root(fixture).querySelector('dialog')!, 'Delete').click();
    await settle(fixture);
    expect(service.remove).toHaveBeenCalledWith('s2');
  });
});
