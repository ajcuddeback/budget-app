import 'dart:async';

import 'package:budget_owl/core/platform/shared_file.dart';
import 'package:budget_owl/core/routing/router.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// Pulls shares from the platform — at start-up and whenever a newer one arrives — holds the
/// latest in [sharedFileInboxProvider], and opens Import once it may be shown: **signed in, in a
/// household, and not behind a lock** ([canDeliverShare]). Until then the share waits, in memory,
/// and sign-out or a lock clears it. Nothing is imported: Import picks the share up preloaded,
/// and the person still chooses the account and confirms the preview (#119).
///
/// Watched once by the app's root widget.
final sharedFileRouteProvider = Provider<void>((ref) {
  final platform = ref.watch(sharedFilePlatformProvider);

  Future<void> pull() async {
    final arrival = await platform.take();
    if (arrival == null || !ref.mounted) return;
    ref.read(sharedFileInboxProvider.notifier).offer(arrival);
  }

  void deliver() {
    if (ref.read(sharedFileInboxProvider) == null) return;
    if (!canDeliverShare(ref.read(sessionProvider), locked: ref.read(appLockedProvider))) return;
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
