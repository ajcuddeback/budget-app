import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// The server's code for a current password that did not match (`ErrorCode.java`).
const String currentPasswordIncorrect = 'current-password-incorrect';

/// Changes the member's own password: `POST /api/auth/password` with `{currentPassword,
/// newPassword}`, sent only when the last request reached the server and **never queued**.
///
/// **On success the server revokes every session and token of this user, this phone's included**
/// (`PasswordController`). So the phone then signs out through the session's own sign-out, the
/// same path as **Sign out** — the token out of secure storage first, then the wipe — and the
/// sign-in screen says why ([SignInNotice.passwordChanged]).
///
/// The two passwords exist only in the body of this one request: not cached (`ApiClient.write`
/// caches nothing), not logged (its debug line is a method, a path and a status), and not kept
/// here or by the caller beyond the text fields, which are cleared whatever happens. Not retried:
/// the route is deliberately not retry-safe (ADR-0063), and after a success a repeat would be a
/// `401` anyway.
final class PasswordChanger {
  PasswordChanger(this._ref);

  final Ref _ref;

  Future<void> change({required String current, required String next}) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    await api.write(
      'POST',
      '/api/auth/password',
      body: {'currentPassword': current, 'newPassword': next},
    );
  }

  /// After a success: this phone's token is already dead on the server. Sign out exactly as
  /// **Sign out** does, then say on the sign-in screen that the password changed.
  Future<void> signOutAfterChange() async {
    final session = _ref.read(sessionProvider.notifier);
    final email = _ref.read(signedInProvider)?.user.email;
    await session.signOut();
    session.signedOutWith(SignInNotice.passwordChanged, email: email);
  }
}

final passwordChangerProvider = Provider<PasswordChanger>(PasswordChanger.new);
