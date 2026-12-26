import 'dart:async';

import 'package:budget_owl/core/platform/shared_file.dart';
import 'package:budget_owl/core/routing/router.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// Pulls shares from the platform — at start-up and whenever a newer one arrives — holds the
/// latest in [sharedFileInboxProvider], and opens Import once it may be shown: **signed in, in a
/// household, and not behind a lock** ([canOpenFromOutside]). Until then the share waits, in memory,
/// and sign-out or a lock clears it. Nothing is imported: Import picks the share up preloaded,
/// and the person still chooses the account and confirms the preview (#119).
///
/// Watched once by the app's root widget.
final sharedFileRouteProvider = Provider<void>((ref) {
  final platform = ref.watch(sharedFilePlatformProvider);

  // Pulls overlap (a share arrives while an earlier read is slow). The newest share that has
  // arrived wins: a slower, older answer is dropped, never allowed to overwrite it.
  var started = 0;
  var applied = 0;

  /// The signed-in session a pull began under, or null if none was.
  int? epochOf(SessionState session) => session is SessionSignedIn ? session.epoch : null;

  Future<void> pull() async {
    final sequence = ++started;
    final epoch = epochOf(ref.read(sessionProvider));
    final arrival = await platform.take();
    if (arrival == null || !ref.mounted) return;
    if (sequence < applied) return;
    // A pull that began inside a signed-in session does not outlive it: the sign-out (or a
    // different sign-in) happened while the file was being read, so it is not this session's.
    if (epoch != null && epochOf(ref.read(sessionProvider)) != epoch) return;
    applied = sequence;
    ref.read(sharedFileInboxProvider.notifier).offer(arrival);
  }

  void deliver() {
    if (ref.read(sharedFileInboxProvider) == null) return;
    if (!canOpenFromOutside(ref.read(sessionProvider), locked: ref.read(appLockedProvider))) return;
    ref.read(routerProvider).go(Routes.importStatement);
  }

  platform.listen(() => unawaited(pull()));
  ref
    ..onDispose(platform.stopListening)
    ..listen(sharedFileInboxProvider, (_, _) => deliver())
    ..listen(sessionProvider, (_, _) => deliver())
    ..listen(appLockedProvider, (_, _) => deliver());
  unawaited(pull());
});
