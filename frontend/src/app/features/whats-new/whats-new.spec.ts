import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { apiError, buttonNamed, settle } from '../../testing/helpers';
import { WhatsNewNoticeComponent } from './components/whats-new-notice.component';
import { Release, ReleaseNotesService } from './data/release-notes.service';
import { WhatsNewPage } from './pages/whats-new.page';

const RELEASES: Release[] = [
  {
    version: '0.5.1',
    date: '2026-11-30',
    whatsNew: ["What's new in each version <b>not bold</b>"],
    fixed: ['A repair'],
  },
  { version: '0.5.0', date: '2026-11-29', whatsNew: ['Debts have a type'], fixed: [] },
];

describe("What's new", () => {
  const notes = { list: vi.fn() };

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideRouter([]), { provide: ReleaseNotesService, useValue: notes }],
    });
  });

  afterEach(() => {
    localStorage.clear();
    vi.clearAllMocks();
  });

  async function render<T>(component: new () => T) {
    const fixture = TestBed.createComponent(component);
    await settle(fixture);
    return fixture;
  }

  it('lists each version with its date and bullets, as text', async () => {
    notes.list.mockReturnValue(of(RELEASES));

    const root = (await render(WhatsNewPage)).nativeElement as HTMLElement;

    expect(
      [...root.querySelectorAll('h2')].map((h) => h.textContent?.trim().split(/\s+/)[0]),
    ).toEqual(['0.5.1', '0.5.0']);
    expect(root.textContent).toContain('<b>not bold</b>');
    expect(root.querySelector('li b')).toBeNull();
    expect(root.textContent).toContain('A repair');
  });

  it('says so, with a retry, when the notes cannot be read', async () => {
    notes.list.mockReturnValue(throwError(() => apiError(500)));

    const root = (await render(WhatsNewPage)).nativeElement as HTMLElement;

    expect(buttonNamed(root, /try again/i)).toBeTruthy();
  });

  it('offers the newest version until this browser dismisses it', async () => {
    notes.list.mockReturnValue(of(RELEASES));
    const fixture = await render(WhatsNewNoticeComponent);
    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('Updated to 0.5.1');

    buttonNamed(root, /dismiss/i).click();
    await settle(fixture);

    expect(root.textContent).not.toContain('Updated to');
    expect(localStorage.getItem('budgetowl.whatsNewDismissed')).toBe('0.5.1');
    expect((await render(WhatsNewNoticeComponent)).nativeElement.textContent).not.toContain(
      'Updated to',
    );
  });

  it('shows again when a newer version arrives', async () => {
    localStorage.setItem('budgetowl.whatsNewDismissed', '0.5.0');
    notes.list.mockReturnValue(of(RELEASES));

    const root = (await render(WhatsNewNoticeComponent)).nativeElement as HTMLElement;

    expect(root.textContent).toContain('Updated to 0.5.1');
  });

  it('shows nothing when there are no notes or they cannot be read', async () => {
    notes.list.mockReturnValue(throwError(() => apiError(500)));

    const root = (await render(WhatsNewNoticeComponent)).nativeElement as HTMLElement;

    expect(root.textContent?.trim()).toBe('');
  });
});
