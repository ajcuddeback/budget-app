import { Injectable, computed, effect, signal } from '@angular/core';

export type ThemeMode = 'light' | 'dark';

/** What the person chose: a fixed look, or whatever the device is set to. */
export type ThemeChoice = ThemeMode | 'system';

const STORAGE_KEY = 'budget-owl.theme';
const DARK_QUERY = '(prefers-color-scheme: dark)';

/**
 * Dark mode is a requirement, not a later pass (non-negotiable #10).
 *
 * Three states: light, dark, or match the device (the default). A fixed choice is stamped on the
 * root element as `data-theme`, which the token sheet keys off; matching the device removes it, and
 * the sheet's `prefers-color-scheme` block takes over.
 *
 * The choice is stored per browser. It is a display choice and never leaves the instance.
 */
@Injectable({ providedIn: 'root' })
export class ThemeService {
  readonly choice = signal<ThemeChoice>(this.storedChoice());

  private readonly deviceDark = signal(this.mediaQuery()?.matches ?? false);

  /** The look actually on screen. */
  readonly mode = computed<ThemeMode>(() => {
    const choice = this.choice();
    if (choice !== 'system') {
      return choice;
    }
    return this.deviceDark() ? 'dark' : 'light';
  });

  constructor() {
    this.mediaQuery()?.addEventListener('change', (event) => this.deviceDark.set(event.matches));
    effect(() => {
      const choice = this.choice();
      const root = document.documentElement;
      if (choice === 'system') {
        root.removeAttribute('data-theme');
      } else {
        root.setAttribute('data-theme', choice);
      }
      // A private window or blocked site data makes this throw. A theme preference is not worth
      // breaking the page over.
      try {
        if (choice === 'system') {
          localStorage.removeItem(STORAGE_KEY);
        } else {
          localStorage.setItem(STORAGE_KEY, choice);
        }
      } catch {
        // Ignored on purpose.
      }
    });
  }

  toggle(): void {
    this.choice.set(this.mode() === 'dark' ? 'light' : 'dark');
  }

  private storedChoice(): ThemeChoice {
    try {
      const stored = localStorage.getItem(STORAGE_KEY);
      if (stored === 'light' || stored === 'dark') {
        return stored;
      }
    } catch {
      // Fall through to the device's setting.
    }
    return 'system';
  }

  private mediaQuery(): MediaQueryList | undefined {
    return globalThis.matchMedia?.(DARK_QUERY);
  }
}
