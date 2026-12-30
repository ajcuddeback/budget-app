import { Component, Type, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { AvatarComponent } from './avatar.component';
import { ChipComponent, ChipTone } from './chip.component';
import { HeroComponent } from './hero.component';
import { IconComponent } from './icon.component';
import { ICONS } from './icons.generated';
import { JarComponent, jarLevel } from './jar.component';
import { MascotNoteComponent } from './mascot-note.component';

function render<T>(type: Type<T>, inputs: Record<string, unknown>) {
  TestBed.resetTestingModule();
  const fixture: ComponentFixture<T> = TestBed.createComponent(type);
  for (const [name, value] of Object.entries(inputs)) {
    fixture.componentRef.setInput(name, value);
  }
  fixture.detectChanges();
  return { fixture, root: fixture.nativeElement as HTMLElement };
}

describe('IconComponent', () => {
  it('draws the design file as SVG elements, hidden from assistive technology', () => {
    const { root } = render(IconComponent, { name: 'cart' });
    const svg = root.querySelector('svg')!;

    expect(root.getAttribute('aria-hidden')).toBe('true');
    expect(svg.getAttribute('viewBox')).toBe('0 0 24 24');
    expect(svg.getAttribute('stroke')).toBe('currentColor');
    expect(svg.getAttribute('focusable')).toBe('false');
    expect([...svg.children].map((shape) => shape.tagName)).toEqual(['path', 'circle', 'circle']);
    expect(svg.querySelector('path')!.getAttribute('d')).toBe(ICONS.cart.shapes[0].attrs['d']);
    expect(svg.querySelector('path')!.namespaceURI).toBe('http://www.w3.org/2000/svg');
  });

  it("paints the mascot's roles as styles, so each theme's colour reaches it", () => {
    const { root } = render(IconComponent, { name: 'mascot-calm' });
    const body = root.querySelector<SVGElement>('svg > path[d^="M24 46"]')!;

    expect(body.style.getPropertyValue('fill')).toMatch(/^var\(--brand\b/);
    expect(body.hasAttribute('fill')).toBe(false);
  });

  it('redraws when the name changes, without keeping the old shapes', () => {
    const { fixture, root } = render(IconComponent, { name: 'cart' });
    fixture.componentRef.setInput('name', 'x');
    fixture.detectChanges();

    expect(root.querySelector('svg')!.children).toHaveLength(ICONS.x.shapes.length);
  });

  it('carries every icon the category table and the components name', () => {
    for (const name of ['cart', 'fork', 'bus', 'fuel', 'car', 'bolt', 'house', 'phone', 'shield']) {
      expect(ICONS).toHaveProperty(name);
    }
    for (const name of ['wallet', 'chart', 'card', 'piggy', 'bank', 'repeat', 'link', 'pencil']) {
      expect(ICONS).toHaveProperty(name);
    }
  });
});

describe('AvatarComponent', () => {
  const ground = (root: HTMLElement) => root.style.getPropertyValue('--avatar-bg');

  it("shows the name's initials on the name's pair", () => {
    const { root } = render(AvatarComponent, { name: 'Greenfield Market' });

    expect(root.textContent!.trim()).toBe('GM');
    expect(ground(root)).toBe('var(--mono-6-bg)');
    expect(root.style.getPropertyValue('--avatar-ink')).toBe('var(--mono-6-ink)');
    expect(root.getAttribute('aria-hidden')).toBe('true');
  });

  it("shows the category's icon on the category's pair", () => {
    const { root } = render(AvatarComponent, { name: 'Greenfield Market', category: 'Groceries' });

    expect(root.querySelector('app-icon.mark')).not.toBeNull();
    expect(root.textContent!.trim()).toBe('');
    expect(ground(root)).toBe('var(--mono-1-bg)');
  });

  it("falls back to the parent's icon, then to initials", () => {
    const { fixture, root } = render(AvatarComponent, {
      name: 'Lantern Cafe',
      category: 'Lunches',
      parentCategory: 'Eating Out',
    });
    expect(ground(root)).toBe('var(--mono-2-bg)');

    fixture.componentRef.setInput('parentCategory', 'Adhoc');
    fixture.detectChanges();
    expect(root.textContent!.trim()).toBe('LC');
    expect(ground(root)).toBe('var(--mono-8-bg)');
  });

  it('draws a fixed icon on the plain ground', () => {
    const { root } = render(AvatarComponent, { name: 'Moved', icon: 'repeat', category: 'Rent' });

    expect(ground(root)).toBe('var(--surface-sunk)');
    expect(root.style.getPropertyValue('--avatar-ink')).toBe('var(--ink-2)');
  });

  it('badges a bank row with a link and a hand-typed row with a pencil, and none by default', () => {
    const none = render(AvatarComponent, { name: 'A' }).root;
    expect(none.querySelector('.badge')).toBeNull();

    const bank = render(AvatarComponent, { name: 'A', source: 'bank' }).root;
    expect(bank.querySelector('.badge-bank')).not.toBeNull();

    const hand = render(AvatarComponent, { name: 'A', source: 'hand' }).root;
    expect(hand.querySelector('.badge')).not.toBeNull();
    expect(hand.querySelector('.badge-bank')).toBeNull();
  });

  it.each(['sm', 'md', 'lg'])('takes the %s size', (size) => {
    const { root } = render(AvatarComponent, { name: 'A', size });
    expect(root.dataset['size']).toBe(size);
  });
});

@Component({
  imports: [ChipComponent],
  template: `<app-chip [tone]="tone()" [icon]="icon()">Over by $11.20</app-chip>`,
})
class ChipHost {
  readonly tone = signal<ChipTone>('negative');
  readonly icon = signal<'repeat' | null>(null);
}

describe('ChipComponent', () => {
  it.each([
    ['positive', 'check'],
    ['negative', 'alert'],
    ['warning', 'clock'],
    ['info', 'info'],
    ['bank', 'link'],
    ['by-hand', 'pencil'],
    ['accent', 'sparkle'],
  ] as const)('a %s chip says it in words and with the %s icon', (tone, icon) => {
    TestBed.resetTestingModule();
    const fixture = TestBed.createComponent(ChipHost);
    fixture.componentInstance.tone.set(tone);
    fixture.detectChanges();
    const chip = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('app-chip')!;
    const drawn = fixture.debugElement.query((d) => d.componentInstance instanceof IconComponent);

    expect(chip.textContent!.trim()).toBe('Over by $11.20');
    expect(chip.dataset['tone']).toBe(tone);
    expect((drawn.componentInstance as IconComponent).name()).toBe(icon);
  });

  it('a brand chip has no icon; another icon replaces the tone’s', () => {
    TestBed.resetTestingModule();
    const fixture = TestBed.createComponent(ChipHost);
    fixture.componentInstance.tone.set('brand');
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('app-icon')).toBeNull();

    fixture.componentInstance.icon.set('repeat');
    fixture.detectChanges();
    const drawn = fixture.debugElement.query((d) => d.componentInstance instanceof IconComponent);
    expect((drawn.componentInstance as IconComponent).name()).toBe('repeat');
  });
});

describe('jarLevel', () => {
  it.each([
    ['400.0000', '400.0000', 'full', 1],
    ['500.0000', '400.0000', 'full', 1],
    ['116.70', '400.00', 'part', 0.29175],
    ['80.00', '400.00', 'part', 0.2],
    ['79.99', '400.00', 'low', 0.199975],
    ['0.0000', '400.0000', 'empty', 0],
    ['-11.20', '30.00', 'over', 0],
    ['0.0000', '0.0000', 'unset', 0],
    ['12.00', '0', 'unset', 0],
  ])('%s left of %s is %s at %d', (remaining, amount, state, fill) => {
    expect(jarLevel(remaining, amount)).toEqual({ state, fill });
  });
});

describe('JarComponent', () => {
  it('fills to what is left and hides itself from assistive technology', () => {
    const { root } = render(JarComponent, { remaining: '116.70', amount: '400.00' });

    expect(root.getAttribute('aria-hidden')).toBe('true');
    expect(root.dataset['state']).toBe('part');
    expect(root.style.getPropertyValue('--jar-level')).toBe('0.29175');
    expect(root.querySelector('.liquid')).not.toBeNull();
  });

  it('over the plan: no liquid, the alert icon', () => {
    const { root } = render(JarComponent, { remaining: '-11.20', amount: '30.00' });

    expect(root.dataset['state']).toBe('over');
    expect(root.querySelector('.liquid')).toBeNull();
    expect(root.querySelector('app-icon')).not.toBeNull();
  });

  it('spent, or with no amount: an empty glass', () => {
    for (const [remaining, amount, state] of [
      ['0.0000', '30.00', 'empty'],
      ['0.0000', '0.0000', 'unset'],
    ]) {
      const { root } = render(JarComponent, { remaining, amount });
      expect(root.dataset['state']).toBe(state);
      expect(root.querySelector('.liquid, app-icon')).toBeNull();
    }
  });

  it('keeps its liquid element on a refresh, so the rise is not played again', () => {
    const { fixture, root } = render(JarComponent, { remaining: '100.00', amount: '400.00' });
    const liquid = root.querySelector('.liquid');
    fixture.componentRef.setInput('remaining', '50.00');
    fixture.detectChanges();

    expect(root.querySelector('.liquid')).toBe(liquid);
    expect(root.style.getPropertyValue('--jar-level')).toBe('0.125');
  });

  it.each(['sm', 'lg'])('takes the %s size', (size) => {
    const { root } = render(JarComponent, { remaining: '1', amount: '2', size });
    expect(root.dataset['size']).toBe(size);
  });
});

@Component({
  imports: [MascotNoteComponent],
  template: `
    <app-mascot-note title="Eating Out went $11.20 over." [text]="text()" mood="wink" tone="brand">
      @if (withButtons()) {
        <button type="button">Raise to $41.20</button>
        <button type="button">Leave it</button>
      }
    </app-mascot-note>
  `,
})
class MascotNoteHost {
  readonly text = signal<string | null>('Raising the plan moves no money.');
  readonly withButtons = signal(true);
}

describe('MascotNoteComponent', () => {
  function host() {
    TestBed.resetTestingModule();
    const fixture = TestBed.createComponent(MascotNoteHost);
    fixture.detectChanges();
    return fixture;
  }

  it('shows the mascot, the title, the line and the buttons it is given', () => {
    const fixture = host();
    const note = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
      'app-mascot-note',
    )!;
    const mascot = fixture.debugElement.query((d) => d.componentInstance instanceof IconComponent);

    expect((mascot.componentInstance as IconComponent).name()).toBe('mascot-wink');
    expect(note.querySelector('.title')!.textContent).toBe('Eating Out went $11.20 over.');
    expect(note.querySelector('.text')!.textContent).toBe('Raising the plan moves no money.');
    expect([...note.querySelectorAll('button')].map((b) => b.textContent)).toEqual([
      'Raise to $41.20',
      'Leave it',
    ]);
    expect(note.dataset['tone']).toBe('brand');
  });

  it('leaves out the line and the buttons when there are none', () => {
    const fixture = host();
    fixture.componentInstance.text.set(null);
    fixture.componentInstance.withButtons.set(false);
    fixture.detectChanges();
    const note = (fixture.nativeElement as HTMLElement).querySelector('app-mascot-note')!;

    expect(note.querySelector('.text')).toBeNull();
    expect(note.querySelector('button')).toBeNull();
  });
});

@Component({
  imports: [HeroComponent],
  template: `<app-hero [mascot]="mascot()"><h1>You're covered for August.</h1></app-hero>`,
})
class HeroHost {
  readonly mascot = signal<'calm' | 'happy' | null>('calm');
}

describe('HeroComponent', () => {
  it('holds the page’s own heading, with the mascot beside it', () => {
    TestBed.resetTestingModule();
    const fixture = TestBed.createComponent(HeroHost);
    fixture.detectChanges();
    const hero = (fixture.nativeElement as HTMLElement).querySelector('app-hero')!;

    expect(hero.querySelector('h1')!.textContent).toBe("You're covered for August.");
    const mascot = fixture.debugElement.query((d) => d.componentInstance instanceof IconComponent);
    expect((mascot.componentInstance as IconComponent).name()).toBe('mascot-calm');
    expect(mascot.nativeElement.getAttribute('aria-hidden')).toBe('true');

    fixture.componentInstance.mascot.set(null);
    fixture.detectChanges();
    expect(hero.querySelector('app-icon')).toBeNull();
  });
});
