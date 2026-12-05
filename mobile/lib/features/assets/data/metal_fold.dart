import 'dart:async';
import 'dart:io';

import 'package:budget_owl/core/config/environment.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// Which metals' holdings are open on the Assets screen, kept **on this phone** and nowhere else
/// (assets.md, #100). Folded is the default, so the set holds only the metals the person opened.
///
/// It lives in a one-line file in Application Support, beside the theme choice: not in secure
/// storage (it is not a credential) and not in `SharedPreferences`, which the architecture guards
/// keep out of the app. Reading or writing it can fail, and then the metal simply opens folded or
/// forgets on the next launch; the screen never shows an error for it.
final class MetalFoldNotifier extends Notifier<Set<String>> {
  static const String fileName = 'budget_owl.metals_open';

  var _touched = false;

  @override
  Set<String> build() {
    unawaited(_load());
    return const {};
  }

  Future<File> get _file async =>
      File('${(await ref.read(supportDirectoryProvider.future)).path}/$fileName');

  Future<void> _load() async {
    try {
      final file = await _file;
      if (!file.existsSync()) return;
      final stored = parse(await file.readAsString());
      // A tap made before the read finished is newer than the file.
      if (ref.mounted && !_touched) state = stored;
    } on Object {
      // An unreadable file is no preference: every metal stays folded.
    }
  }

  /// The stored metals, read leniently: anything that is not a plain upper-case word is dropped.
  static Set<String> parse(String? stored) => {
    for (final word in (stored ?? '').split(','))
      if (RegExp(r'^[A-Z_]{1,32}$').hasMatch(word.trim())) word.trim(),
  };

  /// Opens or folds [metal] at once, then keeps it. A fold is not worth an error if the write fails.
  Future<void> toggle(String metal) async {
    _touched = true;
    final next = {...state};
    if (!next.remove(metal)) next.add(metal);
    state = next;
    try {
      final file = await _file;
      await file.create(recursive: true);
      await file.writeAsString((next.toList()..sort()).join(','), flush: true);
    } on Object {
      // The choice still holds for this run.
    }
  }
}

final metalFoldProvider = NotifierProvider<MetalFoldNotifier, Set<String>>(MetalFoldNotifier.new);
