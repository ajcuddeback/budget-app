import { Audience, placeOf, tabAt, tabsFor } from './places';

describe('places', () => {
  it.each([
    ['/home', 'home'],
    ['/transactions?search=Lantern', 'transactions'],
    ['/import', 'transactions'],
    ['/budget', 'budget'],
    ['/envelopes?period=2026-08', 'budget'],
    ['/bills', 'budget'],
    ['/insights', 'budget'],
    ['/accounts/cards/c1', 'accounts'],
    ['/assets', 'accounts'],
    ['/net-worth', 'accounts'],
    ['/goals/g1', 'plans'],
    ['/debt-plan/d1', 'plans'],
    ['/planner', 'plans'],
    ['/check-in', 'checkIn'],
    ['/needs-you', 'needsYou'],
    ['/bank-connections/questions', 'needsYou'],
    ['/bank-connections', 'settings'],
    ['/bank-connections/b1/accounts', 'settings'],
    ['/preferences#notifications', 'settings'],
    ['/devices', 'settings'],
    ['/categories', 'settings'],
    ['/rules', 'rules'],
    ['/admin/health', 'settings'],
    ['/login', null],
    ['/setup', null],
  ])('%s belongs to %s', (url, place) => {
    expect(placeOf(url)).toBe(place);
  });

  it('offers Banks and Admin only to those they are for', () => {
    const labels = (offered: Audience[]) =>
      tabsFor('settings', new Set(offered)).map((tab) => tab.label);

    expect(labels([])).toEqual(['tab.preferences', 'tab.household']);
    expect(labels(['banks'])).toEqual(['tab.preferences', 'tab.household', 'tab.banks']);
    expect(labels(['banks', 'admin'])).toEqual([
      'tab.preferences',
      'tab.household',
      'tab.banks',
      'tab.admin',
    ]);
  });

  it('finds the tab a page is, and none for a page beneath one', () => {
    const tabs = tabsFor('plans', new Set());

    expect(tabAt('/debt-plan?tab=terms', tabs)?.label).toBe('tab.debtPlan');
    expect(tabAt('/debt-plan/d1', tabs)).toBeNull();
  });

  it('keeps What if… a tab with a scenario open, since its list stays beside it', () => {
    const tabs = tabsFor('plans', new Set());

    expect(tabAt('/planner/scn-1', tabs)?.label).toBe('tab.planner');
    expect(tabAt('/plannerx', tabs)).toBeNull();
  });
});
