import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/http/api_client.dart' show debugLogFailure;
import 'package:budget_owl/core/session/session.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// The bills *Not yet* hid on this phone: `{billId}:{dueDate}` → the day it was said, hidden that
/// day only. Per person, in a small file in Application Support as `LastAccountNotifier` keeps
/// its choices; never sent to the server, and deleted with the rest of the session on a wipe.
final class KeptLaterNotifier extends Notifier<Map<String, String>> {
  static const String fileName = 'budget_owl.kept_later';

  String? _user;

  @override
  Map<String, String> build() {
    _user = ref.watch(signedInProvider.select((session) => session?.user.id));
    final user = _user;
    if (user != null) unawaited(_load(user));
    return const {};
  }

  Future<File> get _file async =>
      File('${(await ref.read(supportDirectoryProvider.future)).path}/$fileName');

  String get _today => CalendarDate.of(ref.read(clockProvider)()).iso;

  Future<Map<String, Object?>> _readAll() async {
    final file = await _file;
    if (!file.existsSync()) return {};
    final decoded = jsonDecode(await file.readAsString());
    return decoded is Map<String, Object?> ? decoded : {};
  }

  /// Only today's: tomorrow each is asked again.
  Map<String, String> _todays(Object? said) => {
    if (said case final Map<String, Object?> map)
      for (final entry in map.entries)
        if (entry.value == _today) entry.key: _today,
  };

  Future<void> _load(String user) async {
    try {
      final mine = _todays((await _readAll())[user]);
      if (ref.mounted && _user == user) state = Map.unmodifiable({...mine, ...state});
    } on Object catch (error) {
      debugLogFailure('reading the bills put off', error);
    }
  }

  /// *Not yet* on the bill due under [key]: hidden on this phone until tomorrow. Nothing is
  /// written to the server.
  Future<void> putOff(String key) async {
    final user = _user;
    if (user == null) return;
    final mine = Map<String, String>.unmodifiable({..._todays(state), key: _today});
    state = mine;
    try {
      final all = await _readAll().catchError((_) => <String, Object?>{});
      // Signed out, or someone else signed in, while the file was read: theirs is not to be
      // written, and a wipe may already have deleted it.
      if (!ref.mounted || _user != user) return;
      all[user] = mine;
      final file = await _file;
      await file.create(recursive: true);
      await file.writeAsString(jsonEncode(all), flush: true);
    } on Object catch (error) {
      // It stays hidden for this run.
      debugLogFailure('keeping the bills put off', error);
    }
  }
}

final keptLaterProvider = NotifierProvider<KeptLaterNotifier, Map<String, String>>(
  KeptLaterNotifier.new,
);

/// Deletes what [KeptLaterNotifier] kept, for a wipe. Missing is already deleted.
Future<void> forgetKeptLater(Directory support) async {
  final file = File('${support.path}/${KeptLaterNotifier.fileName}');
  if (file.existsSync()) await file.delete();
}
