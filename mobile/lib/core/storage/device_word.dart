import 'dart:io';

import 'package:budget_owl/core/config/environment.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// A one-word setting kept on this phone: a file in Application Support, kept for the life of the
/// installation, gone with the app, never sent to the server and not wiped by a sign-out. For what
/// is not a secret (secure storage is for credentials, and is wiped) and is not worth an error: a
/// file that cannot be read is no setting, and one that cannot be written still holds for this run.
/// Not `SharedPreferences`, which the architecture guards keep out of the app (mobile-app.md).
final class DeviceWord {
  const DeviceWord(this.fileName);

  final String fileName;

  Future<File> _file(Ref ref) async =>
      File('${(await ref.read(supportDirectoryProvider.future)).path}/$fileName');

  /// The stored word, trimmed, or null when there is none or it cannot be read.
  Future<String?> read(Ref ref) async {
    try {
      final file = await _file(ref);
      if (!file.existsSync()) return null;
      return (await file.readAsString()).trim();
    } on Object {
      return null;
    }
  }

  /// Keeps [word]. A failure is ignored: the caller's state already holds it for this run.
  Future<void> write(Ref ref, String word) async {
    try {
      final file = await _file(ref);
      await file.create(recursive: true);
      await file.writeAsString(word, flush: true);
    } on Object {
      // Not worth an error; see the class comment.
    }
  }
}
