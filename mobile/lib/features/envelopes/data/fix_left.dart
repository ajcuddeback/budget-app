import 'dart:async';
import 'dart:io';

import 'package:budget_owl/core/config/environment.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// The envelopes whose owl note somebody answered with **Leave it**, kept **on this phone** and
/// nowhere else: the web keeps the same list in its browser (`budget-owl.budget.fix-left`).
///
/// A one-line file in Application Support beside the theme choice and the open metals: not secure
/// storage (it is not a credential) and not `SharedPreferences`, which the architecture guards keep
/// out of the app. Only the last [kept] ids are remembered. A file that cannot be read or written
/// is no preference: the note simply shows again, and the screen never shows an error for it.
final class FixLeftNotifier extends Notifier<List<String>> {
  static const String fileName = 'budget_owl.budget_fix_left';

  /// As many as the web keeps.
  static const int kept = 50;

  var _touched = false;

  @override
  List<String> build() {
    unawaited(_load());
    return const [];
  }

  Future<File> get _file async =>
      File('${(await ref.read(supportDirectoryProvider.future)).path}/$fileName');

  Future<void> _load() async {
    try {
      final file = await _file;
      if (!file.existsSync()) return;
      final stored = parse(await file.readAsString());
      // A Leave it tapped before the read finished is newer than the file.
      if (ref.mounted && !_touched) state = stored;
    } on Object {
      // Unreadable: every note shows.
    }
  }

  /// The stored ids, read leniently: anything that does not look like an id is dropped.
  static List<String> parse(String? stored) => [
    for (final word in (stored ?? '').split(','))
      if (RegExp(r'^[A-Za-z0-9_-]{1,64}$').hasMatch(word.trim())) word.trim(),
  ];

  /// Hides the note for [envelopeId] at once, then keeps it.
  Future<void> leave(String envelopeId) async {
    _touched = true;
    final next = [...state.where((id) => id != envelopeId), envelopeId];
    state = next.length > kept ? next.sublist(next.length - kept) : next;
    try {
      final file = await _file;
      await file.create(recursive: true);
      await file.writeAsString(state.join(','), flush: true);
    } on Object {
      // The choice still holds for this run.
    }
  }
}

final fixLeftProvider = NotifierProvider<FixLeftNotifier, List<String>>(FixLeftNotifier.new);
