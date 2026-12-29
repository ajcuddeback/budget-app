import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NgTemplateOutlet } from '@angular/common';
import { NavigationEnd, Router, RouterLink, RouterOutlet } from '@angular/router';
import { filter, map } from 'rxjs';
import { AuthService } from './core/auth.service';
import { I18nService } from './core/i18n/i18n.service';
import { TranslatePipe } from './core/i18n/t.pipe';
import { JumpBarComponent } from './core/shell/jump-bar.component';
import { IconComponent } from './shared/components/icon.component';
import { ModalDirective } from './shared/components/modal.directive';
import {
  ADD_PLACES,
  BAR_PLACES,
  MAIN_PLACES,
  PLACES,
  WEEKLY_PLACES,
  placeOf,
  tabAt,
  tabsFor,
} from './core/shell/places';
import { ShellState } from './core/shell/shell-state.service';
import { ThemeService } from './core/theme.service';

/**
 * The shell (mobile-app.md, "Redesign (A)"). From 64 rem a sidebar holds every place; below it an
 * app bar and a bottom bar of Home, Transactions, Budget, Accounts and More, where More opens the
 * same list as a drawer. Signed out, only the name and the look switch are shown.
 */
@Component({
  imports: [
    RouterOutlet,
    RouterLink,
    NgTemplateOutlet,
    TranslatePipe,
    JumpBarComponent,
    IconComponent,
    ModalDirective,
  ],
  selector: 'app-root',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './app.css',
  templateUrl: './app.html',
  host: {
    '(document:click)': 'closeMemberOutside($event)',
    '(document:keydown.escape)': 'closeMember(true)',
  },
})
export class App {
  private readonly theme = inject(ThemeService);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);
  private readonly router = inject(Router);
  protected readonly shell = inject(ShellState);

  protected readonly signedIn = this.auth.isAuthenticated;
  protected readonly places = PLACES;
  protected readonly mainPlaces = MAIN_PLACES;
  protected readonly barPlaces = BAR_PLACES;
  protected readonly weeklyPlaces = WEEKLY_PLACES;

  private readonly url = toSignal(
    this.router.events.pipe(
      filter((event) => event instanceof NavigationEnd),
      map((event) => event.urlAfterRedirects),
    ),
    { initialValue: this.router.url },
  );
  protected readonly place = computed(() => placeOf(this.url()));
  /** A place the bottom bar has no item for: More stands for it. */
  protected readonly inMore = computed(() => {
    const place = this.place();
    return place !== null && !BAR_PLACES.includes(place);
  });
  protected readonly placeLabel = computed(() => {
    const place = this.place();
    return place === null ? 'app.name' : PLACES[place].label;
  });
  /** The jump bar's key, as this keyboard labels it. */
  protected readonly shortcut = /Mac|iPhone|iPad/.test(navigator.userAgent) ? '⌘K' : 'Ctrl K';

  /** The current place's tabs, on a tab's own page only. */
  protected readonly tabs = computed(() => {
    const place = this.place();
    if (place === null) {
      return [];
    }
    const tabs = tabsFor(place, this.shell.audiences(this.auth.isInstanceAdmin()));
    return tabAt(this.url(), tabs) ? tabs : [];
  });
  /** The tab this page is, for `aria-current`. */
  protected readonly currentTab = computed(() => tabAt(this.url(), this.tabs())?.path ?? null);

  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });
  protected readonly showAdd = computed(() => {
    const place = this.place();
    return this.canWrite() && place !== null && ADD_PLACES.has(place);
  });

  protected readonly needsYouLabel = computed(() => {
    const count = this.shell.needsYou();
    return count > 0
      ? this.i18n.t('shell.needsYouCount', { count })
      : this.i18n.t('place.needsYou');
  });
  /** The check-in's due weekday, short (`Sun`), in the member's language. */
  protected readonly checkInDay = computed(() => {
    const due = this.shell.checkInDue();
    return due === null ? null : this.i18n.formatWeekdayShort(due);
  });

  protected readonly memberName = computed(() => this.auth.user()?.displayName ?? '');
  protected readonly householdName = computed(() => this.auth.membership()?.name ?? '');
  // The member's own mark: initials on a circle, never `app-avatar`, which reads a name as a payee
  // and would draw a fuel pump for a member called Gas.
  protected readonly initials = computed(() =>
    this.memberName()
      .split(/[^\p{L}\p{N}]+/u)
      .filter((word) => word !== '')
      .slice(0, 2)
      .map((word) => String.fromCodePoint(word.codePointAt(0) ?? 63).toLocaleUpperCase())
      .join(''),
  );
  protected readonly lookLabel = computed(() =>
    this.theme.mode() === 'dark' ? 'shell.lookLight' : 'shell.lookDark',
  );
  protected readonly themeLabel = computed(() =>
    this.theme.mode() === 'dark' ? 'theme.toLight' : 'theme.toDark',
  );

  protected readonly memberOpen = signal(false);
  protected readonly drawerOpen = signal(false);
  protected readonly jump = viewChild(JumpBarComponent);

  constructor() {
    effect(() => {
      if (this.signedIn()) {
        void this.shell.refresh();
      } else {
        this.shell.clear();
      }
    });
    // A single-page app never reloads, so after each navigation focus moves to the new page's
    // content — otherwise a keyboard or screen-reader user is left on the link they just used.
    // Moving to another place reads the count and Banks' listing again, so an answer given or the
    // bank switch flipped shows on the next look.
    let last = this.place();
    this.router.events.pipe(filter((event) => event instanceof NavigationEnd)).subscribe(() => {
      this.memberOpen.set(false);
      this.closeDrawer();
      if (last !== null && this.place() !== last && this.signedIn()) {
        void this.shell.refreshCount();
      }
      last = this.place();
      document.getElementById('main')?.focus({ preventScroll: true });
    });
  }

  protected openDrawer(): void {
    void this.shell.refreshCount();
    this.drawerOpen.set(true);
  }

  protected closeDrawer(): void {
    this.drawerOpen.set(false);
  }

  /** Shuts the member menu; from the keyboard, focus goes back to the button that opened it. */
  protected closeMember(refocus: boolean): void {
    if (!this.memberOpen()) {
      return;
    }
    this.memberOpen.set(false);
    if (refocus) {
      document.getElementById('member-button')?.focus();
    }
  }

  protected closeMemberOutside(event: Event): void {
    if (!(event.target instanceof Element && event.target.closest('.member'))) {
      this.closeMember(false);
    }
  }

  protected skipToMain(): void {
    document.getElementById('main')?.focus();
  }

  protected toggleTheme(): void {
    this.theme.toggle();
  }

  protected signOut(): void {
    void this.auth.logout();
  }
}
