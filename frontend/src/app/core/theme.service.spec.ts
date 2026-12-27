import { TestBed } from '@angular/core/testing';
import { ThemeService } from './theme.service';

describe('ThemeService', () => {
  beforeEach(() => {
    localStorage.clear();
    TestBed.resetTestingModule();
  });

  it('persists the chosen mode', () => {
    const service = TestBed.inject(ThemeService);

    service.choice.set('dark');
    TestBed.tick();

    expect(localStorage.getItem('budget-owl.theme')).toBe('dark');
    expect(document.documentElement.getAttribute('data-theme')).toBe('dark');
  });

  it('matches the device by default, storing nothing and leaving the sheet to follow it', () => {
    const service = TestBed.inject(ThemeService);
    TestBed.tick();

    expect(service.choice()).toBe('system');
    expect(document.documentElement.hasAttribute('data-theme')).toBe(false);
    expect(localStorage.getItem('budget-owl.theme')).toBeNull();
  });

  it('goes back to matching the device after a fixed choice', () => {
    localStorage.setItem('budget-owl.theme', 'light');
    const service = TestBed.inject(ThemeService);

    service.choice.set('system');
    TestBed.tick();

    expect(localStorage.getItem('budget-owl.theme')).toBeNull();
    expect(document.documentElement.hasAttribute('data-theme')).toBe(false);
  });

  it('restores a stored preference over the system one', () => {
    localStorage.setItem('budget-owl.theme', 'dark');

    expect(TestBed.inject(ThemeService).mode()).toBe('dark');
  });

  it('ignores a stored value that is not a mode', () => {
    localStorage.setItem('budget-owl.theme', 'chartreuse');

    expect(['light', 'dark']).toContain(TestBed.inject(ThemeService).mode());
  });

  it('survives storage being unavailable', () => {
    const getItem = Storage.prototype.getItem;
    Storage.prototype.getItem = () => {
      throw new Error('site data blocked');
    };

    try {
      expect(['light', 'dark']).toContain(TestBed.inject(ThemeService).mode());
    } finally {
      Storage.prototype.getItem = getItem;
    }
  });

  it('toggles', () => {
    const service = TestBed.inject(ThemeService);
    const before = service.mode();

    service.toggle();

    expect(service.mode()).not.toBe(before);
    expect(service.choice()).toBe(service.mode());
  });
});
