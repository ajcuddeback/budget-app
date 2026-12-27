import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { I18nService } from '../../core/i18n/i18n.service';
import { settle } from '../../testing/helpers';
import { InboxAction, InboxItemComponent } from './inbox-item.component';
import { MonthSwitcherComponent } from './month-switcher.component';
import { PlaceTabsComponent } from './place-tabs.component';
import { SHEET_PANEL_QUERY, SheetComponent } from './sheet.component';

describe('MonthSwitcherComponent', () => {
  async function render(period: string) {
    TestBed.resetTestingModule();
    await TestBed.inject(I18nService).use('en-US');
    const fixture = TestBed.createComponent(MonthSwitcherComponent);
    fixture.componentRef.setInput('period', period);
    const changes: string[] = [];
    fixture.componentInstance.periodChange.subscribe((p) => changes.push(p));
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const button = (name: string) =>
      root.querySelector<HTMLButtonElement>(`[aria-label="${name}"]`)!;
    return { fixture, root, changes, button };
  }

  it('names the month as a polite live label between two named buttons', async () => {
    const { root, button } = await render('2026-08');
    const month = root.querySelector('[aria-live]')!;

    expect(month.textContent).toBe('August 2026');
    expect(month.getAttribute('aria-live')).toBe('polite');
    expect(button('Previous month').type).toBe('button');
    expect(button('Next month').type).toBe('button');
    expect(root.querySelectorAll('button')).toHaveLength(2);
  });

  it('asks for the month before and after, across the year end', async () => {
    const { button, changes } = await render('2026-12');
    button('Next month').click();
    button('Previous month').click();

    expect(changes).toEqual(['2027-01', '2026-11']);
  });

  it('shows the month it is given, not one it moved to itself', async () => {
    const { fixture, root, button } = await render('2026-01');
    button('Previous month').click();
    fixture.detectChanges();
    expect(root.querySelector('[aria-live]')!.textContent).toBe('January 2026');

    fixture.componentRef.setInput('period', '2025-12');
    fixture.detectChanges();
    expect(root.querySelector('[aria-live]')!.textContent).toBe('December 2025');
  });
});

@Component({ template: '' })
class Blank {}

describe('PlaceTabsComponent', () => {
  async function render(url: string) {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'budget', component: Blank },
          { path: 'bills', component: Blank },
          { path: 'bills/history', component: Blank },
          { path: 'insights', component: Blank },
        ]),
      ],
    });
    await TestBed.inject(Router).navigateByUrl(url);
    const fixture = TestBed.createComponent(PlaceTabsComponent);
    fixture.componentRef.setInput('label', 'Budget');
    fixture.componentRef.setInput('tabs', [
      { label: 'This month', link: '/budget' },
      { label: 'Bills & income', link: '/bills' },
      { label: 'Insights', link: '/insights' },
    ]);
    await settle(fixture);
    return { fixture, root: fixture.nativeElement as HTMLElement };
  }

  it('is a named navigation list of links, the current one marked as the page', async () => {
    const { root } = await render('/bills');
    const nav = root.querySelector('nav')!;
    const links = [...root.querySelectorAll('a')];

    expect(nav.getAttribute('aria-label')).toBe('Budget');
    expect(root.querySelectorAll('ul > li > a')).toHaveLength(3);
    expect(links.map((a) => a.getAttribute('href'))).toEqual(['/budget', '/bills', '/insights']);
    expect(links.map((a) => a.getAttribute('aria-current'))).toEqual([null, 'page', null]);
    expect(root.querySelector('[role=tab], [role=tablist]')).toBeNull();
  });

  it('moves the mark when the route changes', async () => {
    const { fixture, root } = await render('/budget');
    await TestBed.inject(Router).navigateByUrl('/insights');
    await settle(fixture);
    const current = root.querySelector('[aria-current=page]')!;

    expect(current.textContent!.trim()).toBe('Insights');
    expect(current.classList).toContain('current');
  });

  it('keeps a tab current on a page beneath it', async () => {
    const { root } = await render('/bills/history');
    expect(root.querySelector('[aria-current=page]')!.textContent!.trim()).toBe('Bills & income');
  });
});

@Component({
  imports: [SheetComponent],
  template: `
    <button type="button" id="opener" (click)="open.set(true)">Open</button>
    @if (open()) {
      <app-sheet label="Greenfield Market" (closed)="closes.update((n) => n + 1); open.set(false)">
        <button type="button" id="inside">Edit</button>
      </app-sheet>
    }
  `,
})
class SheetHost {
  readonly open = signal(false);
  readonly closes = signal(0);
}

interface FakeQuery {
  matches: boolean;
  listeners: ((event: { matches: boolean }) => void)[];
}

describe('SheetComponent', () => {
  let query: FakeQuery;

  function fakeWidth(wide: boolean) {
    query = { matches: wide, listeners: [] };
    vi.stubGlobal('matchMedia', (media: string) => {
      expect(media).toBe(SHEET_PANEL_QUERY);
      return {
        matches: query.matches,
        addEventListener: (_: string, listener: FakeQuery['listeners'][number]) =>
          query.listeners.push(listener),
        removeEventListener: (_: string, listener: FakeQuery['listeners'][number]) =>
          (query.listeners = query.listeners.filter((l) => l !== listener)),
      } as unknown as MediaQueryList;
    });
  }

  // The test DOM has no dialog methods: these keep only the `open` state they would set.
  function stubDialog() {
    function open(this: HTMLDialogElement) {
      this.setAttribute('open', '');
    }
    const dialog = {
      show: vi.fn(open),
      showModal: vi.fn(open),
      close: vi.fn(function (this: HTMLDialogElement) {
        this.removeAttribute('open');
      }),
    };
    Object.assign(HTMLDialogElement.prototype, dialog);
    return dialog;
  }

  async function opened(wide: boolean) {
    TestBed.resetTestingModule();
    await TestBed.inject(I18nService).use('en-US');
    fakeWidth(wide);
    const dialog = stubDialog();
    const fixture = TestBed.createComponent(SheetHost);
    await settle(fixture);
    const root = fixture.nativeElement as HTMLElement;
    const opener = root.querySelector<HTMLButtonElement>('#opener')!;
    opener.focus();
    opener.click();
    await settle(fixture);
    return { fixture, root, opener, dialog };
  }

  const native = Object.getOwnPropertyDescriptors(HTMLDialogElement.prototype);
  afterEach(() => {
    TestBed.resetTestingModule();
    vi.unstubAllGlobals();
    for (const name of ['show', 'showModal', 'close'] as const) {
      if (native[name]) {
        Object.defineProperty(HTMLDialogElement.prototype, name, native[name]);
      } else {
        delete (HTMLDialogElement.prototype as Partial<HTMLDialogElement>)[name];
      }
    }
  });

  it('below 64 rem: a modal sheet named by its label, with a named close button', async () => {
    const { root, dialog } = await opened(false);
    const element = root.querySelector('dialog')!;

    expect(dialog.showModal).toHaveBeenCalledOnce();
    expect(dialog.show).not.toHaveBeenCalled();
    expect(element.getAttribute('aria-label')).toBe('Greenfield Market');
    expect(root.querySelector('app-sheet')!.getAttribute('data-mode')).toBe('sheet');
    expect(root.querySelector('[aria-label="Close"]')).not.toBeNull();
    expect(root.querySelector('dialog #inside')).not.toBeNull();
  });

  it('from 64 rem: a panel beside the page, not modal', async () => {
    const { root, dialog } = await opened(true);

    expect(dialog.show).toHaveBeenCalledOnce();
    expect(dialog.showModal).not.toHaveBeenCalled();
    expect(root.querySelector('app-sheet')!.getAttribute('data-mode')).toBe('panel');
  });

  it('closes on its button and gives focus back to the opener', async () => {
    const { fixture, root, opener } = await opened(false);
    root.querySelector<HTMLButtonElement>('[aria-label="Close"]')!.click();
    await settle(fixture);

    expect(fixture.componentInstance.closes()).toBe(1);
    expect(root.querySelector('dialog')).toBeNull();
    expect(document.activeElement).toBe(opener);
  });

  it('closes when the sheet is dismissed with Escape, once', async () => {
    const { fixture, root } = await opened(false);
    const element = root.querySelector('dialog')!;
    element.removeAttribute('open');
    element.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    element.dispatchEvent(new Event('close'));
    await settle(fixture);

    expect(fixture.componentInstance.closes()).toBe(1);
  });

  it('closes the panel on Escape, which a non-modal dialog does not do itself', async () => {
    const { fixture, root } = await opened(true);
    root
      .querySelector('#inside')!
      .dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    await settle(fixture);

    expect(fixture.componentInstance.closes()).toBe(1);
  });

  it('closes on a tap on the scrim, never on a tap inside', async () => {
    const { fixture, root } = await opened(false);
    root.querySelector<HTMLButtonElement>('#inside')!.click();
    await settle(fixture);
    expect(fixture.componentInstance.closes()).toBe(0);

    root.querySelector('dialog')!.click();
    await settle(fixture);
    expect(fixture.componentInstance.closes()).toBe(1);
  });

  it('a tap beside the panel is the page’s, not a close', async () => {
    const { fixture, root } = await opened(true);
    root.querySelector('dialog')!.click();
    await settle(fixture);

    expect(fixture.componentInstance.closes()).toBe(0);
  });

  it('turns into the other form when the width crosses 64 rem, without closing', async () => {
    const { fixture, root, dialog } = await opened(false);
    query.listeners.forEach((listener) => listener({ matches: true }));
    root.querySelector('dialog')!.dispatchEvent(new Event('close'));
    await settle(fixture);

    expect(dialog.close).toHaveBeenCalledOnce();
    expect(dialog.show).toHaveBeenCalledOnce();
    expect(fixture.componentInstance.closes()).toBe(0);
    expect(root.querySelector('app-sheet')!.getAttribute('data-mode')).toBe('panel');
  });

  it('stops listening to the width once it is gone', async () => {
    const { fixture } = await opened(false);
    fixture.componentInstance.open.set(false);
    await settle(fixture);

    expect(query.listeners).toHaveLength(0);
  });
});

@Component({
  imports: [InboxItemComponent],
  template: `
    <ul>
      <li
        app-inbox-item
        title="Is this your Phone bill?"
        detail="$184.60 on Aug 19"
        amount="$184.60"
        [actions]="actions"
        [note]="note()"
        [canAnswer]="canAnswer()"
        (acted)="acted.set($event)"
      >
        <span inboxLead id="lead">avatar</span>
        <p id="more">choices</p>
      </li>
    </ul>
  `,
})
class InboxHost {
  readonly actions: InboxAction[] = [
    { id: 'yes', label: 'Yes, mark it paid', primary: true },
    { id: 'no', label: 'Not this bill' },
    { id: 'skip', label: 'A third' },
  ];
  readonly note = signal<string | null>('Marks Phone paid with this charge.');
  readonly canAnswer = signal(true);
  readonly acted = signal<string | null>(null);
}

describe('InboxItemComponent', () => {
  async function render() {
    TestBed.resetTestingModule();
    const fixture = TestBed.createComponent(InboxHost);
    await settle(fixture);
    return { fixture, root: fixture.nativeElement as HTMLElement };
  }

  it('is a list item named by its question, with the detail, amount and lead', async () => {
    const { root } = await render();
    const item = root.querySelector('ul > li')!;
    const title = root.querySelector('.inbox-title')!;

    expect(item.getAttribute('aria-labelledby')).toBe(title.id);
    expect(title.textContent).toBe('Is this your Phone bill?');
    expect(root.querySelector('.inbox-detail')!.textContent).toBe('$184.60 on Aug 19');
    expect(root.querySelector('.inbox-amount')!.textContent).toBe('$184.60');
    expect(root.querySelector('.inbox-head > #lead')).not.toBeNull();
    expect(root.querySelector('li > #more')).not.toBeNull();
  });

  it('offers at most two answers, primary first, and says which was taken', async () => {
    const { fixture, root } = await render();
    const buttons = [...root.querySelectorAll('button')];

    expect(buttons.map((b) => b.textContent!.trim())).toEqual([
      'Yes, mark it paid',
      'Not this bill',
    ]);
    expect(buttons[0].classList).toContain('btn-primary');
    expect(buttons[1].classList).toContain('btn-secondary');
    buttons[1].click();
    expect(fixture.componentInstance.acted()).toBe('no');
  });

  it('ties the note to the primary answer, and the question to both', async () => {
    const { root } = await render();
    const [primary, secondary] = [...root.querySelectorAll('button')];
    const title = root.querySelector('.inbox-title')!.id;
    const note = root.querySelector('.inbox-note')!;

    expect(note.textContent).toBe('Marks Phone paid with this charge.');
    expect(primary.getAttribute('aria-describedby')).toBe(`${title} ${note.id}`);
    expect(secondary.getAttribute('aria-describedby')).toBe(title);
  });

  it('without a note, the primary answer is described by the question alone', async () => {
    const { fixture, root } = await render();
    fixture.componentInstance.note.set(null);
    await settle(fixture);

    expect(root.querySelector('.inbox-note')).toBeNull();
    expect(root.querySelector('button')!.getAttribute('aria-describedby')).toBe(
      root.querySelector('.inbox-title')!.id,
    );
  });

  it('a reader who may not answer sees no buttons and no note', async () => {
    const { fixture, root } = await render();
    fixture.componentInstance.canAnswer.set(false);
    await settle(fixture);

    expect(root.querySelector('button')).toBeNull();
    expect(root.querySelector('.inbox-note')).toBeNull();
    expect(root.querySelector('.inbox-title')!.textContent).toBe('Is this your Phone bill?');
  });

  it('gives each item its own ids', async () => {
    const first = (await render()).root.querySelector('.inbox-note')!.id;
    const second = (await render()).root.querySelector('.inbox-note')!.id;
    expect(first).not.toBe(second);
  });
});
