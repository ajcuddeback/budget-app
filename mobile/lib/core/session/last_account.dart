import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/http/api_client.dart' show debugLogFailure;
import 'package:budget_owl/core/session/session.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// The kinds of action that each remember their own account (money-flow.md), named as the web's
/// `LastAccountService` names them.
enum AccountAction {
  envelopeEntry('envelope-entry'),
  billPayment('bill-payment'),
  transaction('transaction'),
  goalContribution('goal-contribution'),
  cardPayment('card-payment');

  AccountAction(this.wire);

  final String wire;
}

/// The account each person used last for each kind of action, so the common case stays one tap.
///
/// **Per person, on this phone**, as the web keeps it in one browser: a small file in Application
/// Support holding, under the signed-in user's id, an account id per action (`''` for "not from an
/// account") and nothing else. It is never sent to the server — one member's habit is not
/// another member's default, and a preference is not household state. Every wipe deletes it with
/// the rest of the session (`LocalState.wipe`), so it lasts as long as the sign-in does.
///
/// A remembered account is only a suggestion: [pick] offers it only while it is still one of the
/// choices, and the server checks whatever is sent.
final class LastAccountNotifier extends Notifier<Map<String, String>> {
  static const String fileName = 'budget_owl.last_account';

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

  Future<Map<String, Map<String, String>>> _readAll() async {
    final file = await _file;
    if (!file.existsSync()) return {};
    final decoded = jsonDecode(await file.readAsString());
    if (decoded is! Map<String, Object?>) return {};
    return {
      for (final person in decoded.entries)
        if (person.value case final Map<String, Object?> actions)
          person.key: {
            for (final action in actions.entries)
              if (action.value case final String account) action.key: account,
          },
    };
  }

  Future<void> _load(String user) async {
    try {
      final mine = (await _readAll())[user] ?? const {};
      if (ref.mounted && _user == user) state = Map.unmodifiable(mine);
    } on Object catch (error) {
      // An unreadable file is no preference: every choice opens on "not from an account".
      debugLogFailure('reading the last account used', error);
    }
  }

  /// What [action] opens on: the remembered account while it is still among [choices], else
  /// `''`. An account since archived, deleted or in another currency falls back quietly rather
  /// than pre-selecting something the person cannot use.
  String pick(AccountAction action, Iterable<String> choices) {
    final remembered = state[action.wire];
    return remembered != null && choices.contains(remembered) ? remembered : '';
  }

  /// Remembers [accountId] (`''` for "not from an account") for [action], for this person.
  Future<void> remember(AccountAction action, String accountId) async {
    final user = _user;
    if (user == null) return;
    state = Map.unmodifiable({...state, action.wire: accountId});
    try {
      final all = await _readAll().catchError((_) => <String, Map<String, String>>{});
      all[user] = {...?all[user], action.wire: accountId};
      final file = await _file;
      await file.create(recursive: true);
      await file.writeAsString(jsonEncode(all), flush: true);
    } on Object catch (error) {
      // The choice still holds for this run.
      debugLogFailure('keeping the last account used', error);
    }
  }
}

final lastAccountProvider = NotifierProvider<LastAccountNotifier, Map<String, String>>(
  LastAccountNotifier.new,
);

/// Deletes what [LastAccountNotifier] kept, for a wipe. Missing is already deleted.
Future<void> forgetLastAccounts(Directory support) async {
  final file = File('${support.path}/${LastAccountNotifier.fileName}');
  if (file.existsSync()) await file.delete();
}
