import 'dart:async';

import 'package:budget_owl/core/config/app_version.dart';
import 'package:budget_owl/core/storage/device_word.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// The version of this app whose "Updated to …" notice was last dismissed on this phone, or `null`
/// until it is known (or when none has been).
///
/// It lives in a one-line file in Application Support beside the theme choice: not a secret, kept
/// for the life of the installation and not wiped by a sign-out, never sent to the server.
final class WhatsNewDismissedNotifier extends Notifier<({bool loaded, String? version})> {
  static const String fileName = 'budget_owl.whats_new';

  @override
  ({bool loaded, String? version}) build() {
    unawaited(_load());
    return (loaded: false, version: null);
  }

  static const DeviceWord _word = DeviceWord(fileName);

  Future<void> _load() async {
    // An unreadable file is nothing dismissed: the notice shows once more.
    final stored = await _word.read(ref);
    if (ref.mounted) state = (loaded: true, version: stored);
  }

  /// Hides the notice for this release, then keeps that.
  Future<void> dismiss() async {
    final version = ref.read(appVersionProvider);
    state = (loaded: true, version: version);
    await _word.write(ref, version);
  }
}

final whatsNewDismissedProvider =
    NotifierProvider<WhatsNewDismissedNotifier, ({bool loaded, String? version})>(
      WhatsNewDismissedNotifier.new,
    );
