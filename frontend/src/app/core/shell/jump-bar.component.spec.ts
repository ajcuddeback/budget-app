import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { AuthService } from '../auth.service';
import { CurrentUser, HouseholdRole } from '../auth.models';
import { JumpBarComponent } from './jump-bar.component';

function signIn(role: HouseholdRole, instanceAdmin = false): void {
  const user: CurrentUser = {
    id: 'u1',
    email: 'alex@example.test',
    displayName: 'Alex Rivera',
    instanceAdmin,
    household: {
      householdId: 'h1',
      name: 'Rivera Household',
      baseCurrency: 'USD',
      role,
      membershipId: 'm1',
      displayCurrency: null,
      locale: null,
    },
  };
  const auth = TestBed.inject(AuthService);
  (auth as unknown as { current: { set(user: CurrentUser): void } }).current.set(user);
}

describe('JumpBarComponent', () => {
  let fixture: ComponentFixture<JumpBarComponent>;
  let navigate: ReturnType<typeof vi.spyOn>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [JumpBarComponent],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    // The test DOM has no media queries; the jump bar is a desktop one.
    vi.stubGlobal('matchMedia', (query: string) => ({ matches: true, media: query }));
    // Nor scrolling: the arrows keep the active row in view, which jsdom cannot do.
    Element.prototype.scrollIntoView = vi.fn();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    delete (Element.prototype as Partial<Element>).scrollIntoView;
  });

  async function open(role: HouseholdRole = 'OWNER', admin = false) {
    signIn(role, admin);
    fixture = TestBed.createComponent(JumpBarComponent);
    await fixture.whenStable();
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'k', ctrlKey: true }));
    await fixture.whenStable();
    return fixture.nativeElement.querySelector('input[role="combobox"]') as HTMLInputElement;
  }

  const groups = () =>
    Array.from<HTMLElement>(fixture.nativeElement.querySelectorAll('[role="group"]')).map((group) =>
      group.getAttribute('aria-label'),
    );
  const options = () =>
    Array.from<HTMLElement>(fixture.nativeElement.querySelectorAll('[role="option"]')).map(
      (option) =>
        Array.from(option.querySelectorAll('span'))
          .map((span) => span.textContent?.trim())
          .join(' '),
    );

  async function type(input: HTMLInputElement, words: string) {
    input.value = words;
    input.dispatchEvent(new Event('input'));
    await fixture.whenStable();
  }

  async function press(input: HTMLInputElement, key: string) {
    input.dispatchEvent(new KeyboardEvent('keydown', { key }));
    await fixture.whenStable();
  }

  it('opens on Ctrl K, as a combobox over every place and action', async () => {
    const input = await open();

    expect(input).not.toBeNull();
    expect(input.getAttribute('aria-controls')).toBe('jump-list');
    expect(groups()).toEqual(['Jump to', 'Do']);
    expect(options()).toContain('Bills & income Budget');
    expect(options()).toContain('Household Settings');
    expect(options()).not.toContain('Banks Settings');
    expect(options()).toContain('Add spending');
    expect(options()).not.toContain('Admin Settings');
    expect(options()).not.toContain('Logs Settings');
  });

  it('opens on / outside a text field, and not while typing in one', async () => {
    signIn('OWNER');
    fixture = TestBed.createComponent(JumpBarComponent);
    await fixture.whenStable();
    const field = document.createElement('input');
    document.body.append(field);

    field.dispatchEvent(new KeyboardEvent('keydown', { key: '/', bubbles: true }));
    await fixture.whenStable();
    expect(fixture.nativeElement.querySelector('dialog')).toBeNull();

    document.body.dispatchEvent(new KeyboardEvent('keydown', { key: '/', bubbles: true }));
    await fixture.whenStable();
    expect(fixture.nativeElement.querySelector('dialog')).not.toBeNull();
    field.remove();
  });

  it('filters as you type, moves with the arrows and opens with Enter', async () => {
    const input = await open();

    await type(input, 'bill');
    expect(options()).toEqual(['Bills & income Budget', 'Add a bill']);
    expect(input.getAttribute('aria-activedescendant')).toBe('jump-tab-bills');

    await press(input, 'ArrowDown');
    expect(input.getAttribute('aria-activedescendant')).toBe('jump-do-bill');
    await press(input, 'ArrowDown');
    expect(input.getAttribute('aria-activedescendant')).toBe('jump-tab-bills');
    await press(input, 'ArrowUp');
    await press(input, 'Enter');

    expect(navigate).toHaveBeenCalledWith(['/bills'], { queryParams: { do: 'bill' } });
    expect(fixture.nativeElement.querySelector('dialog')).toBeNull();
  });

  it('closes on Escape without going anywhere', async () => {
    await open();
    const dialog = fixture.nativeElement.querySelector('dialog') as HTMLDialogElement;

    dialog.dispatchEvent(new Event('close'));
    await fixture.whenStable();

    expect(fixture.nativeElement.querySelector('dialog')).toBeNull();
    expect(navigate).not.toHaveBeenCalled();
  });

  it('offers a viewer places only, and the administrator Admin', async () => {
    await open('VIEWER', true);

    expect(groups()).toEqual(['Jump to']);
    expect(options()).toContain('Admin Settings');
    expect(options()).toContain('Logs Settings');
  });

  it('finds payees by name and opens Transactions on one by id, never by name', async () => {
    const input = await open();
    const http = TestBed.inject(HttpTestingController);

    await type(input, 'Lante');
    await new Promise((resolve) => setTimeout(resolve, 250));
    http
      .expectOne((request) => request.url === '/api/transactions/payee-choices')
      .flush([
        { id: 'p1', name: 'Lantern Cafe' },
        { id: 'p2', name: 'Lantern Books' },
      ]);
    await fixture.whenStable();

    expect(groups()).toEqual(['Payees']);
    expect(options()).toEqual([
      'Lantern Cafe Transactions from Lantern Cafe',
      'Lantern Books Transactions from Lantern Books',
    ]);
    await press(input, 'Enter');
    expect(navigate).toHaveBeenCalledWith(['/transactions'], {
      queryParams: { payeeId: 'p1' },
    });
  });
});
