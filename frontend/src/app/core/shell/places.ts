import { MessageKey } from '../i18n/messages';

/**
 * The shell's model (mobile-app.md, "Redesign (A)"): five places in the sidebar and the bottom
 * bar, two weekly ones, and Settings. A place with tabs opens on its first; each tab is its own
 * route, so a link or a bookmark to any of them keeps working.
 */
export type PlaceId =
  | 'home'
  | 'transactions'
  | 'budget'
  | 'accounts'
  | 'plans'
  | 'checkIn'
  | 'needsYou'
  | 'rules'
  | 'settings';

/** Who else sees a tab: a household using bank connections, or the instance administrator. */
export type Audience = 'banks' | 'admin';

export interface PlaceTab {
  readonly path: string;
  readonly label: MessageKey;
  readonly audience?: Audience;
  /**
   * Its pages beneath are still this tab's page: What if… keeps its scenario list beside the open
   * scenario (`/planner/:id`), so the strip stays. A goal or a debt is a page of its own.
   */
  readonly holdsChildren?: true;
}

export interface Place {
  readonly id: PlaceId;
  readonly label: MessageKey;
  readonly path: string;
  readonly tabs: readonly PlaceTab[];
}

export const PLACES: Readonly<Record<PlaceId, Place>> = {
  home: { id: 'home', label: 'place.home', path: '/home', tabs: [] },
  transactions: {
    id: 'transactions',
    label: 'place.transactions',
    path: '/transactions',
    tabs: [],
  },
  budget: {
    id: 'budget',
    label: 'place.budget',
    path: '/budget',
    tabs: [
      { path: '/budget', label: 'tab.thisMonth' },
      { path: '/bills', label: 'tab.bills' },
      { path: '/insights', label: 'tab.insights' },
    ],
  },
  accounts: {
    id: 'accounts',
    label: 'place.accounts',
    path: '/accounts',
    tabs: [
      { path: '/accounts', label: 'tab.accounts' },
      { path: '/assets', label: 'tab.assets' },
      { path: '/net-worth', label: 'tab.netWorth' },
    ],
  },
  plans: {
    id: 'plans',
    label: 'place.plans',
    path: '/goals',
    tabs: [
      { path: '/goals', label: 'tab.goals' },
      { path: '/debt-plan', label: 'tab.debtPlan' },
      { path: '/planner', label: 'tab.planner', holdsChildren: true },
    ],
  },
  checkIn: { id: 'checkIn', label: 'place.checkIn', path: '/check-in', tabs: [] },
  needsYou: { id: 'needsYou', label: 'place.needsYou', path: '/needs-you', tabs: [] },
  // #196: every kind of automatic rule, listed where a bank is linked or a rule exists.
  rules: { id: 'rules', label: 'place.rules', path: '/rules', tabs: [] },
  settings: {
    id: 'settings',
    label: 'place.settings',
    path: '/preferences',
    tabs: [
      { path: '/preferences', label: 'tab.preferences' },
      { path: '/household', label: 'tab.household' },
      { path: '/bank-connections', label: 'tab.banks', audience: 'banks' },
      { path: '/admin', label: 'tab.admin', audience: 'admin' },
    ],
  },
};

/** The sidebar's main list; the bottom bar shows the first four, then More. */
export const MAIN_PLACES: readonly PlaceId[] = [
  'home',
  'transactions',
  'budget',
  'accounts',
  'plans',
];
export const BAR_PLACES: readonly PlaceId[] = MAIN_PLACES.slice(0, 4);
export const WEEKLY_PLACES: readonly PlaceId[] = ['checkIn', 'needsYou', 'rules'];

/** Where the + button is drawn. */
export const ADD_PLACES: ReadonlySet<PlaceId> = new Set<PlaceId>([
  'home',
  'transactions',
  'budget',
]);

/**
 * The first path segment each place answers for. A page reached from inside a place (Import from
 * Transactions, Devices from Preferences, Categories from Household) counts as that place, and so
 * do the old routes kept as redirects.
 */
const SEGMENTS: Readonly<Record<string, PlaceId>> = {
  home: 'home',
  transactions: 'transactions',
  import: 'transactions',
  budget: 'budget',
  envelopes: 'budget',
  bills: 'budget',
  insights: 'budget',
  accounts: 'accounts',
  assets: 'accounts',
  'net-worth': 'accounts',
  goals: 'plans',
  'debt-plan': 'plans',
  planner: 'plans',
  plans: 'plans',
  'check-in': 'checkIn',
  'needs-you': 'needsYou',
  settings: 'settings',
  preferences: 'settings',
  household: 'settings',
  'bank-connections': 'settings',
  admin: 'settings',
  devices: 'settings',
  categories: 'settings',
  rules: 'rules',
  'whats-new': 'settings',
};

/** The place a URL belongs to, or null for one outside the shell. */
export function placeOf(url: string): PlaceId | null {
  const path = url.split(/[?#]/)[0];
  if (path === '/bank-connections/questions') {
    return 'needsYou';
  }
  return SEGMENTS[path.split('/')[1] ?? ''] ?? null;
}

/** The tabs of [place] this member is offered. */
export function tabsFor(place: PlaceId, offered: ReadonlySet<Audience>): readonly PlaceTab[] {
  return PLACES[place].tabs.filter((tab) => !tab.audience || offered.has(tab.audience));
}

/**
 * The tab a page is. The strip is shown on a tab's own page, not on a page beneath it (a goal, a
 * debt), unless the tab holds its children (What if…'s open scenario).
 */
export function tabAt(url: string, tabs: readonly PlaceTab[]): PlaceTab | null {
  const path = url.split(/[?#]/)[0];
  return (
    tabs.find(
      (tab) => tab.path === path || (tab.holdsChildren && path.startsWith(`${tab.path}/`)),
    ) ?? null
  );
}
