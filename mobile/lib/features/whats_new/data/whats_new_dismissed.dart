import 'dart:async';
import 'dart:io';

import 'package:budget_owl/core/config/app_version.dart';
import 'package:budget_owl/core/config/environment.dart';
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

  Future<File> get _file async =>
      File('${(await ref.read(supportDirectoryProvider.future)).path}/$fileName');

  Future<void> _load() async {
    String? stored;
    try {
      final file = await _file;
      if (file.existsSync()) stored = (await file.readAsString()).trim();
    } on Object {
      // An unreadable file is nothing dismissed: the notice shows once more.
    }
    if (ref.mounted) state = (loaded: true, version: stored);
  }

  /// Hides the notice for this release, then keeps that. The notice is not worth an error.
  Future<void> dismiss() async {
    state = (loaded: true, version: appVersion);
    try {
      final file = await _file;
      await file.create(recursive: true);
      await file.writeAsString(appVersion, flush: true);
    } on Object {
      // It stays hidden for this run.
    }
  }
}

final whatsNewDismissedProvider =
    NotifierProvider<WhatsNewDismissedNotifier, ({bool loaded, String? version})>(
      WhatsNewDismissedNotifier.new,
    );
