import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { HouseholdRole } from '../../../core/auth.models';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import { scenario } from '../../../testing/planner';
import { HouseholdService } from '../../household/data/household.service';
import { PlannerListStore } from '../data/planner-list.store';
import {
  OWNER,
  OWNER_MEMBERSHIP,
  apiError,
  buttonNamed,
  fakeAuth,
  settle,
  type,
} from '../../../testing/helpers';
import { Scenario } from '../data/planner.models';
import { PlannerService } from '../data/planner.service';
import { PlannerPage } from './planner.page';

describe('PlannerPage', () => {
  const service = { list: vi.fn(), create: vi.fn() };
  const household = { members: vi.fn() };

  async function render(
    options: {
      role?: HouseholdRole;
      scenarios?: Scenario[];
      membersFail?: boolean;
      listFail?: boolean;
    } = {},
  ): Promise<ComponentFixture<PlannerPage>> {
    for (const fn of [...Object.values(service), household.members]) fn.mockReset();
    household.members.mockReturnValue(
      options.membersFail
        ? throwError(() => new Error('offline'))
        : of([{ userId: 'u1', displayName: 'Alex' }]),
    );
    const rows = options.scenarios ?? [
      scenario(),
      scenario({ id: 's2', name: 'New job', changeCount: 3, needsLookCount: 1 }),
    ];
    service.list.mockReturnValue(
      options.listFail
        ? throwError(() => apiError(500))
        : of({ content: rows, page: 0, size: 50, totalElements: rows.length, totalPages: 1 }),
    );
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
            household: { ...OWNER_MEMBERSHIP, role: options.role ?? 'OWNER' },
          }),
        },
        { provide: PlannerService, useValue: service },
        { provide: HouseholdService, useValue: household },
        PlannerListStore,
      ],
    });
    await TestBed.inject(I18nService).use('en-US');
    const fixture = TestBed.createComponent(PlannerPage);
    await settle(fixture);
    return fixture;
  }

  const root = (fixture: ComponentFixture<PlannerPage>): HTMLElement => fixture.nativeElement;
  const text = (fixture: ComponentFixture<PlannerPage>): string =>
    (root(fixture).textContent ?? '').replace(/\s+/g, ' ');

  it('names who made each scenario, how many changes it has, and which need a look', async () => {
    const fixture = await render();

    expect(text(fixture)).toContain('Pay the car off early Alex · 1 change');
    expect(text(fixture)).toContain('New job Alex · 3 changes 1 needs a look');
  });

  it('gives the count alone when the maker cannot be named', async () => {
    const fixture = await render({
      scenarios: [scenario({ createdBy: null, changeCount: 2 }), scenario({ id: 's2' })],
      membersFail: true,
    });

    expect(text(fixture)).toContain('Pay the car off early 2 changes');
    expect(text(fixture)).not.toContain('Alex');
  });

  it('shows no chip when nothing needs a look', async () => {
    const fixture = await render({ scenarios: [scenario()] });

    expect(root(fixture).querySelector('app-chip')).toBeNull();
  });

  it('says scenarios never change the real budget', async () => {
    const fixture = await render();

    expect(text(fixture)).toContain('Scenarios never change your real budget.');
  });

  it('says what an empty planner is, and offers a new scenario', async () => {
    const fixture = await render({ scenarios: [] });

    expect(text(fixture)).toContain('Nothing to compare yet');
    expect(text(fixture)).toContain('Try a cheaper flat, a new job or an extra debt payment.');
    expect(root(fixture).querySelectorAll('button')).toHaveLength(2);
  });

  it('offers a viewer nothing new on an empty planner', async () => {
    const fixture = await render({ role: 'VIEWER', scenarios: [] });

    expect(text(fixture)).toContain('Nothing to compare yet');
    expect(root(fixture).querySelector('button')).toBeNull();
  });

  it('gives a viewer the list and no control that writes', async () => {
    const fixture = await render({ role: 'VIEWER' });

    expect(text(fixture)).toContain('New job');
    expect(root(fixture).querySelector('button')).toBeNull();
  });

  it('says the list could not be read and offers a retry', async () => {
    const fixture = await render({ listFail: true });

    expect(text(fixture)).not.toContain('New job');
    expect(buttonNamed(root(fixture), 'Try again')).toBeTruthy();
  });

  it('makes a scenario and opens it', async () => {
    const fixture = await render();
    service.create.mockReturnValue(of(scenario({ id: 's9', name: 'Raise' })));
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    buttonNamed(root(fixture), 'New scenario').click();
    await settle(fixture);
    type(root(fixture), '#scenario-name', 'Raise');
    root(fixture).querySelector<HTMLButtonElement>('dialog button[type="submit"]')!.click();
    await settle(fixture);

    expect(service.create).toHaveBeenCalledWith({ name: 'Raise' });
    expect(navigate).toHaveBeenCalledWith(['/planner', 's9']);
  });

  it('stops offering new ones at ten, and says why', async () => {
    const ten = Array.from({ length: 10 }, (_, index) =>
      scenario({ id: `s${index}`, name: `Plan ${index}` }),
    );
    const fixture = await render({ scenarios: ten });

    expect(buttonNamed(root(fixture), 'New scenario').disabled).toBe(true);
    expect(text(fixture)).toContain('You have 10 scenarios. Delete one to add more.');
  });
});
