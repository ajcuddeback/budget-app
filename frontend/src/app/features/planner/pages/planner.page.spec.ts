import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { HouseholdRole } from '../../../core/auth.models';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import { scenario } from '../../../testing/planner';
import {
  OWNER,
  OWNER_MEMBERSHIP,
  buttonNamed,
  fakeAuth,
  settle,
  type,
} from '../../../testing/helpers';
import { Scenario } from '../data/planner.models';
import { PlannerService } from '../data/planner.service';
import { PlannerPage } from './planner.page';

describe('PlannerPage', () => {
  const service = { list: vi.fn(), create: vi.fn(), rename: vi.fn(), remove: vi.fn() };

  async function render(
    options: { role?: HouseholdRole; scenarios?: Scenario[] } = {},
  ): Promise<ComponentFixture<PlannerPage>> {
    for (const fn of Object.values(service)) fn.mockReset();
    const rows = options.scenarios ?? [
      scenario(),
      scenario({ id: 's2', name: 'New job', changeCount: 3, needsLookCount: 1 }),
    ];
    service.list.mockReturnValue(
      of({ content: rows, page: 0, size: 50, totalElements: rows.length, totalPages: 1 }),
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

  it('lists each scenario with how many changes need a look', async () => {
    const fixture = await render();

    expect(text(fixture)).toContain('Pay Tesla off early');
    expect(text(fixture)).toContain('Changes: 3 · Needs a look: 1');
  });

  it('says what an empty planner is', async () => {
    const fixture = await render({ scenarios: [] });

    expect(text(fixture)).toContain('No scenarios yet. A new one starts as your real plan.');
  });

  it('gives a viewer the list and no control that writes', async () => {
    const fixture = await render({ role: 'VIEWER' });

    expect(text(fixture)).toContain('New job');
    const names = Array.from(root(fixture).querySelectorAll('button')).map((b) => b.textContent);
    expect(names.join(' ')).not.toMatch(/New scenario|Duplicate|Rename|Delete/);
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

  it('duplicates through copyOf', async () => {
    const fixture = await render();
    service.create.mockReturnValue(of(scenario({ id: 's9' })));

    root(fixture)
      .querySelector<HTMLButtonElement>('button[aria-label="Duplicate Pay Tesla off early"]')!
      .click();
    await settle(fixture);
    root(fixture).querySelector<HTMLButtonElement>('dialog button[type="submit"]')!.click();
    await settle(fixture);

    expect(service.create).toHaveBeenCalledWith({
      name: 'Pay Tesla off early copy',
      copyOf: 's1',
    });
  });

  it('stops offering new ones at ten, and says why', async () => {
    const ten = Array.from({ length: 10 }, (_, index) =>
      scenario({ id: `s${index}`, name: `Plan ${index}` }),
    );
    const fixture = await render({ scenarios: ten });

    expect(buttonNamed(root(fixture), 'New scenario').disabled).toBe(true);
    expect(text(fixture)).toContain('You have 10 scenarios. Delete one to add more.');
  });

  it('asks before deleting, and says the real budget is not affected', async () => {
    const fixture = await render();
    service.remove.mockReturnValue(of(undefined));

    root(fixture).querySelector<HTMLButtonElement>('button[aria-label="Delete New job"]')!.click();
    await settle(fixture);
    expect(root(fixture).querySelector('dialog')?.textContent).toContain(
      "Your real budget isn't affected.",
    );
    expect(service.remove).not.toHaveBeenCalled();

    buttonNamed(root(fixture).querySelector('dialog')!, 'Delete').click();
    await settle(fixture);

    expect(service.remove).toHaveBeenCalledWith('s2');
  });
});
