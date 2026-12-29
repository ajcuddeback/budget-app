import 'dart:async';
import 'dart:io';

import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// The envelopes whose mascot note somebody answered with **Leave it**, kept **on this phone** and
/// nowhere else: the web keeps the same list in its browser (`budget-owl.budget.fix-left`). One
/// person's answer, so a wipe deletes the file ([forgetFixLeft]) and a new session reads it afresh.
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
  String? _user;

  @override
  List<String> build() {
    // A session's own: nothing is read while nobody is signed in, and a new session reads afresh.
    _user = ref.watch(signedInProvider.select((session) => session?.user.id));
    _touched = false;
    final user = _user;
    if (user != null) unawaited(_load(user));
    return const [];
  }

  Future<File> get _file async =>
      File('${(await ref.read(supportDirectoryProvider.future)).path}/$fileName');

  Future<void> _load(String user) async {
    try {
      final file = await _file;
      if (!file.existsSync()) return;
      final stored = parse(await file.readAsString());
      // A Leave it tapped before the read finished is newer than the file; a session that ended
      // while it was read is not to be given it back.
      if (ref.mounted && !_touched && _user == user) state = stored;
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

/// Deletes the file: a step of every wipe (`LocalState`), as the web forgets it on sign-out.
Future<void> forgetFixLeft(Directory support) async {
  final file = File('${support.path}/${FixLeftNotifier.fileName}');
  if (file.existsSync()) await file.delete();
}
