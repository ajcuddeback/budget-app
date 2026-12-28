import { HttpClient } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { isApiError } from './api-error';
import { CurrentUser, LoginRequest } from './auth.models';
import { I18nService } from './i18n/i18n.service';
import { FIX_LEFT_KEY } from '../features/envelopes/data/budget';
import { NOT_YET_KEY } from '../features/needs-you/data/kept-by-hand';

/**
 * Who is signed in, as far as this browser knows.
 *
 * **This service holds no credential.** The web transport is an `HttpOnly` session cookie that
 * script cannot read (ADR-0004, ADR-0018); all the client ever has is the *profile* of whoever the
 * server says is signed in. Nothing here — and nothing anywhere in this app — writes a token, a
 * password or a session id to `localStorage`, `sessionStorage` or the console.
 *
 * The server is the only authority. The role held here decides what the UI offers, never what is
 * allowed: every write is checked again server-side.
 */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nService);

  private readonly current = signal<CurrentUser | null>(null);
  private readonly loadedState = signal(false);
  private pending: Promise<void> | null = null;

  readonly user = this.current.asReadonly();
  readonly loaded = this.loadedState.asReadonly();
  readonly isAuthenticated = computed(() => this.current() !== null);
  readonly membership = computed(() => this.current()?.household ?? null);
  readonly isOwner = computed(() => this.membership()?.role === 'OWNER');
  /**
   * The one instance administrator (ADR-0029). A different axis from the household roles above:
   * `OWNER` governs the money, this governs the server's login configuration, and neither implies
   * the other. It decides whether the operator's screen is *offered* — never whether it is allowed.
   */
  readonly isInstanceAdmin = computed(() => this.current()?.instanceAdmin === true);

  /** Asks the server who we are, once. Later callers share the answer. */
  ensureLoaded(): Promise<void> {
    if (this.loadedState()) {
      return Promise.resolve();
    }
    this.pending ??= this.refresh();
    return this.pending;
  }

  /** Re-reads the profile — after a preference change, or after leaving the household. */
  async refresh(): Promise<void> {
    try {
      const user = await firstValueFrom(this.http.get<CurrentUser>('/api/auth/me'));
      await this.adopt(user);
    } catch (thrown) {
      // 401 is the ordinary "nobody is signed in". Before the first answer, any other failure
      // (server down) also leaves us signed out: a guard must decide, and "assume signed in" is
      // the unsafe default. After it, a transient failure must not sign a user out of the UI.
      const gone = isApiError(thrown) && thrown.status === 401;
      if (gone || !this.loadedState()) {
        this.current.set(null);
      }
      // A session found dead on reload ended without sessionEnded() or logout() running here, so
      // what its person said on this browser is forgotten now.
      if (gone) {
        forgetDeviceAnswers();
      }
    } finally {
      this.loadedState.set(true);
      this.pending = null;
    }
  }

  async login(credentials: LoginRequest): Promise<CurrentUser> {
    const user = await firstValueFrom(this.http.post<CurrentUser>('/api/auth/login', credentials));
    // A new sign-in starts with nothing put off: the last person's "Not yet" was theirs.
    forgetDeviceAnswers();
    await this.adopt(user);
    this.loadedState.set(true);
    return user;
  }

  /**
   * Ends the session on the server, then here. Succeeds from the user's point of view whatever
   * the server answers: a `401` means the session was already gone, and a network failure must
   * not leave someone staring at a household they asked to leave.
   */
  async logout(options: { redirect: boolean } = { redirect: true }): Promise<void> {
    try {
      await firstValueFrom(this.http.post<void>('/api/auth/logout', null));
    } catch {
      // The server's answer changes nothing the user can act on.
    }
    this.current.set(null);
    forgetDeviceAnswers();
    await this.i18n.use(null);
    if (options.redirect) {
      await this.router.navigate(['/login']);
    }
  }

  /**
   * The server stopped honouring the session — idle timeout, absolute timeout, revoked from
   * another device, or removed from the household. Route to sign-in with a reason, not a crash.
   */
  async sessionEnded(): Promise<void> {
    if (this.current() === null) {
      return;
    }
    this.current.set(null);
    forgetDeviceAnswers();
    await this.router.navigate(['/login'], { queryParams: { reason: 'expired' } });
  }

  /**
   * After a password change the server revokes every session and token of the person, this one
   * included, so there is nothing to sign out of: forget the profile and ask for the new password.
   */
  async passwordChanged(): Promise<void> {
    this.current.set(null);
    forgetDeviceAnswers();
    await this.i18n.use(null);
    await this.router.navigate(['/login'], { queryParams: { reason: 'password-changed' } });
  }

  private async adopt(user: CurrentUser): Promise<void> {
    this.current.set({ ...user, household: user.household ?? null });
    // Language follows the member's own preference, and the platform's when they have none.
    await this.i18n.use(user.household?.locale);
  }
}

/** Where `LastAccountService` keeps each person's last account, under their user id. */
export const LAST_ACCOUNT_PREFIX = 'budget-owl.last-account';

/**
 * What one person said on this browser that no server holds: *Needs you*'s "Not yet" (bill ids
 * and due dates, no amounts), Budget's "Leave it" (envelope ids) and the account they paid with
 * last for each kind of action (account ids). Forgotten when a session ends or another begins, as
 * the phone's wipe does, so the next person on a shared computer is asked afresh and offered none
 * of it.
 */
function forgetDeviceAnswers(): void {
  try {
    localStorage.removeItem(NOT_YET_KEY);
    localStorage.removeItem(FIX_LEFT_KEY);
    const lastAccounts: string[] = [];
    for (let index = 0; index < localStorage.length; index++) {
      const key = localStorage.key(index);
      if (key?.startsWith(`${LAST_ACCOUNT_PREFIX}.`)) {
        lastAccounts.push(key);
      }
    }
    lastAccounts.forEach((key) => localStorage.removeItem(key));
  } catch {
    // Storage that cannot be reached holds nothing to forget.
  }
}
