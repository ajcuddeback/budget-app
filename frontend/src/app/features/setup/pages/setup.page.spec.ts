import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { AuthService } from '../../../core/auth.service';
import { SetupService } from '../../../core/setup.service';
import {
  PASSPHRASE,
  apiError,
  buttonNamed,
  fakeAuth,
  FakeAuth,
  settle,
  type as typeInto,
} from '../../../testing/helpers';
import { SetupPage } from './setup.page';

describe('SetupPage', () => {
  let auth: FakeAuth;
  let router: Router;
  const createFirstUser = vi.fn();

  async function render() {
    auth = fakeAuth(null);
    createFirstUser.mockReset();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: auth },
        { provide: SetupService, useValue: { createFirstUser } },
      ],
    });
    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);
    const fixture = TestBed.createComponent(SetupPage);
    await settle(fixture);
    return fixture;
  }

  /** Walks the three steps to the summary, filling each one. */
  async function fill(fixture: Awaited<ReturnType<typeof render>>): Promise<void> {
    const root: HTMLElement = fixture.nativeElement;
    typeInto(root, '#setup-name', ' Alex Rivera ');
    typeInto(root, '#setup-email', ' alex@example.test ');
    typeInto(root, '#setup-password', 'a long fixture passphrase');
    buttonNamed(root, 'Continue').click();
    await settle(fixture);
    typeInto(root, '#setup-household', 'Rivera Household');
    buttonNamed(root, 'Continue').click();
    await settle(fixture);
  }

  function heading(root: HTMLElement): string {
    return root.querySelector('h1')?.textContent?.trim() ?? '';
  }

  it('walks three steps and sends nothing until the last one', async () => {
    const fixture = await render();
    const root: HTMLElement = fixture.nativeElement;

    expect(root.textContent).toContain('Step 1 of 3');
    expect(heading(root)).toBe("Let's get you set up");

    await fill(fixture);

    expect(root.textContent).toContain('Step 3 of 3');
    expect(heading(root)).toBe('Ready when you are');
    expect(root.textContent).toContain('Rivera Household');
    expect(root.textContent).toContain('US Dollar');
    expect(root.textContent).toContain("You'll be its owner and this server's admin.");
    expect(createFirstUser).not.toHaveBeenCalled();
  });

  it('tells the operator what the operator can see, before anything is created', async () => {
    const fixture = await render();

    await fill(fixture);

    expect(fixture.nativeElement.textContent).toContain(
      'you can see everything your household records',
    );
  });

  it('does not move on from an incomplete step, and says what is missing', async () => {
    const fixture = await render();
    const root: HTMLElement = fixture.nativeElement;

    buttonNamed(root, 'Continue').click();
    await settle(fixture);

    expect(heading(root)).toBe("Let's get you set up");
    expect(root.querySelectorAll('.field-error').length).toBe(3);

    typeInto(root, '#setup-name', 'Alex');
    typeInto(root, '#setup-email', 'alex@example.test');
    typeInto(root, '#setup-password', 'short');
    buttonNamed(root, 'Continue').click();
    await settle(fixture);
    expect(heading(root)).toBe("Let's get you set up");

    typeInto(root, '#setup-password', 'a long fixture passphrase');
    buttonNamed(root, 'Continue').click();
    await settle(fixture);
    buttonNamed(root, 'Continue').click();
    await settle(fixture);

    expect(heading(root)).toBe('Name your household');
    expect(root.querySelector('#setup-household-error')?.textContent).toContain('required');
    expect(createFirstUser).not.toHaveBeenCalled();
  });

  it('goes back without losing what was typed', async () => {
    const fixture = await render();
    const root: HTMLElement = fixture.nativeElement;
    await fill(fixture);

    buttonNamed(root, 'Back').click();
    await settle(fixture);
    expect((root.querySelector('#setup-household') as HTMLInputElement).value).toBe(
      'Rivera Household',
    );
    buttonNamed(root, 'Back').click();
    await settle(fixture);

    expect((root.querySelector('#setup-name') as HTMLInputElement).value).toBe(' Alex Rivera ');
    expect(root.querySelector('button[type=button]')).toBeNull();
  });

  it('moves focus to each new step', async () => {
    const fixture = await render();
    document.body.appendChild(fixture.nativeElement);

    await fill(fixture);

    expect(document.activeElement?.textContent?.trim()).toBe('Ready when you are');
    fixture.nativeElement.remove();
  });

  it('creates the account with trimmed values, signs in with the same credentials, and goes home', async () => {
    const fixture = await render();
    createFirstUser.mockReturnValue(of({}));
    await fill(fixture);

    buttonNamed(fixture.nativeElement, 'Create my household').click();
    await settle(fixture);

    expect(createFirstUser).toHaveBeenCalledTimes(1);
    expect(createFirstUser).toHaveBeenCalledWith({
      email: 'alex@example.test',
      displayName: 'Alex Rivera',
      password: PASSPHRASE,
      householdName: 'Rivera Household',
      baseCurrency: 'USD',
    });
    expect(auth.login).toHaveBeenCalledWith({ email: 'alex@example.test', password: PASSPHRASE });
    expect(router.navigate).toHaveBeenCalledWith(['/']);
  });

  it('falls back to sign-in, with a note, if the automatic sign-in fails', async () => {
    const fixture = await render();
    createFirstUser.mockReturnValue(of({}));
    auth.login.mockRejectedValue(apiError(429, 'rate-limited'));
    await fill(fixture);

    buttonNamed(fixture.nativeElement, 'Create my household').click();
    await settle(fixture);

    expect(router.navigate).toHaveBeenCalledWith(['/login'], {
      queryParams: { reason: 'created' },
    });
  });

  it('explains a refusal and lets them try again', async () => {
    const fixture = await render();
    createFirstUser.mockReturnValue(
      throwError(() => apiError(400, 'password-unacceptable', { reason: 'breached' })),
    );
    await fill(fixture);

    buttonNamed(fixture.nativeElement, 'Create my household').click();
    await settle(fixture);

    expect(fixture.nativeElement.querySelector('[role=alert]').textContent).toContain(
      'commonly used passwords',
    );
    expect(buttonNamed(fixture.nativeElement, 'Continue').disabled).toBe(false);
    expect(auth.login).not.toHaveBeenCalled();
  });

  it('clears the password and goes back to step 1 after a refusal, keeping the rest', async () => {
    const fixture = await render();
    const root: HTMLElement = fixture.nativeElement;
    createFirstUser.mockReturnValue(
      throwError(() => apiError(400, 'password-unacceptable', { reason: 'breached' })),
    );
    await fill(fixture);

    buttonNamed(root, 'Create my household').click();
    await settle(fixture);

    expect(heading(root)).toBe("Let's get you set up");
    expect((root.querySelector('#setup-password') as HTMLInputElement).value).toBe('');
    expect((root.querySelector('#setup-name') as HTMLInputElement).value).toBe(' Alex Rivera ');
    expect(root.querySelector('[role=alert]')).not.toBeNull();
  });

  it('sends the new password, not the refused one, on the next attempt', async () => {
    const fixture = await render();
    const root: HTMLElement = fixture.nativeElement;
    createFirstUser.mockReturnValueOnce(
      throwError(() => apiError(400, 'password-unacceptable', { reason: 'breached' })),
    );
    await fill(fixture);
    buttonNamed(root, 'Create my household').click();
    await settle(fixture);
    createFirstUser.mockReturnValue(of({}));
    const another = `${PASSPHRASE}, again`;

    typeInto(root, '#setup-password', another);
    buttonNamed(root, 'Continue').click();
    await settle(fixture);
    buttonNamed(root, 'Continue').click();
    await settle(fixture);
    buttonNamed(root, 'Create my household').click();
    await settle(fixture);

    expect(createFirstUser).toHaveBeenLastCalledWith(
      expect.objectContaining({ password: another }),
    );
  });

  it('says so when setup has already been done', async () => {
    const fixture = await render();
    createFirstUser.mockReturnValue(throwError(() => apiError(409, 'setup-already-complete')));
    await fill(fixture);

    buttonNamed(fixture.nativeElement, 'Create my household').click();
    await settle(fixture);

    expect(fixture.nativeElement.querySelector('[role=alert]').textContent).toContain(
      'already been set up',
    );
  });

  it('cannot be submitted twice while the first request is in flight', async () => {
    const fixture = await render();
    createFirstUser.mockReturnValue(new (await import('rxjs')).Subject());
    await fill(fixture);

    buttonNamed(fixture.nativeElement, 'Create my household').click();
    await settle(fixture);
    const busy = buttonNamed(fixture.nativeElement, 'Creating your household');
    busy.click();
    fixture.nativeElement.querySelector('form').dispatchEvent(new Event('submit'));

    expect(busy.disabled).toBe(true);
    expect(createFirstUser).toHaveBeenCalledTimes(1);
  });
});
