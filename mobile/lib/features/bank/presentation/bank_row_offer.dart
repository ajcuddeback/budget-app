import 'dart:async';

import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/bank/data/bank_repository.dart';
import 'package:budget_owl/features/bank/domain/bank.dart';
import 'package:budget_owl/shared/figures.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// How long typing rests before the bank's rows are asked for again.
const Duration bankRowSettles = Duration(milliseconds: 300);

/// **Use the bank's row** (rule 30): beside an action that records money, the synced rows that
/// could be it. Choosing one sends its token instead of recording a second transaction. Asked at
/// once when an account in the action is linked, and else whenever the household has a bank
/// connection: an account unlinked since still holds its rows.

/// One leg of the action, or null while the form cannot say it: an account, a typed amount above
/// zero, and which way it goes.
BankLeg? bankLeg(
  Account? account, {
  required bool out,
  required String amount,
  required CalendarDate date,
}) {
  final figure = amount.trim();
  if (account == null || !isTypedAmount(figure) || (signOf(figure) ?? 0) <= 0) return null;
  return BankLeg(
    accountId: account.id,
    accountName: account.name,
    linked: account.bank != null,
    amount: out ? '-$figure' : figure,
    date: date,
  );
}

/// The legs of one action, or none while any of them is incomplete.
List<BankLeg> bankLegs(List<BankLeg?> legs) {
  final complete = legs.nonNulls.toList();
  return complete.length == legs.length ? complete : const [];
}

/// Whether the household has a bank connection: null while that is still being read, false on a
/// server older than bank connections.
bool? hasBankConnection(Snapshot<List<BankConnection>> connections) {
  final data = connections.data;
  if (data != null) return data.isNotEmpty;
  return connections.loading ? null : false;
}

/// What one sheet knows about the bank's rows. The sheet calls [ask] with its legs as it builds;
/// [looking] is true from that moment until the answer, and the sheet holds Save for it, or a
/// quick tap would record a second copy of a row the bank already brought in.
///
/// No rows, an older server (`404`) or a failed request offer nothing: the action records as it
/// always has. Nothing here retries, and asking writes nothing.
final class BankRows extends ChangeNotifier {
  BankRows(this._fetch, this._connected);

  /// Redraws [redraw] when an answer arrives. Dispose it with the sheet, and call [ask] only
  /// from its `build`, which is where the connections are watched.
  factory BankRows.of(WidgetRef ref, VoidCallback redraw) {
    final writer = ref.read(bankWriterProvider);
    return BankRows(writer.candidates, () => hasBankConnection(ref.watch(bankConnectionsProvider)))
      ..addListener(redraw);
  }

  final Future<List<List<BankCandidate>>> Function(List<BankLeg>) _fetch;
  final bool? Function() _connected;

  List<BankLeg> _legs = const [];
  String _wanted = '';
  String _answered = '';
  int _ticket = 0;
  bool _asked = false;
  bool _disposed = false;
  Timer? _timer;
  List<List<BankCandidate>> _offers = const [];
  List<String> _picks = const [];

  bool get looking => _wanted != _answered;

  /// The chosen rows' tokens; empty records new rows.
  List<String> get tokens => looking ? const [] : [..._picks.where((t) => t.isNotEmpty)];

  List<BankLeg> get legs => _legs;

  /// The bank had a row for a leg and the person records a new one instead (rule 28a). Sent as
  /// `bankRowsDeclined`, only then, so "Same one?" is not asked about it.
  bool get declined {
    for (var i = 0; i < _legs.length; i++) {
      if (offered(i).isNotEmpty && picked(i).isEmpty) return true;
    }
    return false;
  }

  String picked(int leg) => leg < _picks.length ? _picks[leg] : '';

  /// The rows offered for one leg: a row chosen for another leg is not offered twice.
  List<BankCandidate> offered(int leg) {
    if (looking || leg >= _offers.length) return const [];
    final elsewhere = {
      for (var i = 0; i < _picks.length; i++)
        if (i != leg)
          for (final row in _offers[i])
            if (row.token == _picks[i]) row.transactionId,
    };
    return [..._offers[leg].where((row) => !elsewhere.contains(row.transactionId))];
  }

  void pick(int leg, String token) {
    if (leg >= _picks.length) return;
    _picks = [..._picks]..[leg] = token;
    notifyListeners();
  }

  /// Safe to call from `build`: it tells nobody anything until the answer is in. Offline there is
  /// nothing to ask (and nothing to save); it asks when the connection is back.
  void ask(List<BankLeg> action, {required bool online}) {
    // A linked account says there is something to ask. Otherwise the connections are read once,
    // without holding Save: until they say so, there is nothing to ask.
    final asking =
        online && action.isNotEmpty && (action.any((leg) => leg.linked) || (_connected() ?? false));
    final legs = asking ? action : const <BankLeg>[];
    final wanted = legs.map((l) => '${l.accountId}|${l.amount}|${l.date.iso}').join(';');
    if (wanted == _wanted) return;
    _wanted = wanted;
    _legs = legs;
    _offers = const [];
    _picks = const [];
    _timer?.cancel();
    final ticket = ++_ticket;
    if (legs.isEmpty) {
      _answered = wanted;
      return;
    }
    // The first answer is wanted at once: the sheet opens with its figures filled in.
    final wait = _asked ? bankRowSettles : Duration.zero;
    _asked = true;
    _timer = Timer(wait, () => unawaited(_load(legs, ticket, wanted)));
  }

  /// `bank-match-stale`: the rows changed, so they are asked for again.
  void again() {
    if (_legs.isEmpty) return;
    final ticket = ++_ticket;
    final legs = _legs;
    final wanted = _wanted;
    _answered = '';
    _picks = const [];
    _offers = const [];
    _timer?.cancel();
    _timer = Timer(Duration.zero, () => unawaited(_load(legs, ticket, wanted)));
  }

  Future<void> _load(List<BankLeg> legs, int ticket, String wanted) async {
    List<List<BankCandidate>> found;
    try {
      found = await _fetch(legs);
    } on Object {
      found = const [];
    }
    if (_disposed || ticket != _ticket) return;
    final used = <String>{};
    _offers = found.length == legs.length ? found : const [];
    // The closest row is preselected, one row to one leg.
    _picks = [
      for (final rows in _offers)
        switch (rows.where((r) => !used.contains(r.transactionId)).firstOrNull) {
          final BankCandidate row when used.add(row.transactionId) => row.token,
          _ => '',
        },
    ];
    _answered = wanted;
    notifyListeners();
  }

  @override
  void dispose() {
    _disposed = true;
    _timer?.cancel();
    super.dispose();
  }
}

/// The radio list, one group per leg that has rows. Draws nothing while there are none.
class BankRowPicker extends StatelessWidget {
  const BankRowPicker({required this.rows, this.enabled = true, super.key});

  final BankRows rows;
  final bool enabled;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final legs = rows.legs;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        for (var i = 0; i < legs.length; i++)
          if (rows.offered(i).isNotEmpty) ...[
            Card(
              margin: EdgeInsetsDirectional.zero,
              child: Padding(
                padding: const EdgeInsetsDirectional.all(SpaceTokens.s3),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Semantics(
                      header: true,
                      child: Text(
                        legs.length > 1
                            ? l.bank_row_headingFor(legs[i].accountName)
                            : l.bank_row_heading,
                        style: text.titleSmall,
                      ),
                    ),
                    RadioGroup<String>(
                      groupValue: rows.picked(i),
                      onChanged: (token) {
                        if (enabled && token != null) rows.pick(i, token);
                      },
                      child: Column(
                        children: [
                          for (final row in rows.offered(i))
                            RadioListTile<String>(
                              contentPadding: EdgeInsetsDirectional.zero,
                              value: row.token,
                              title: Sentence(
                                // The action already says which way the money goes.
                                l.bank_row_use(
                                  context.money(
                                    Money(row.amount.amount.abs(), row.amount.currency),
                                  ),
                                  context.date(row.date),
                                ),
                              ),
                              subtitle: switch (row.payeeName ?? row.note) {
                                // A payee from a bank file: its own text, its own direction.
                                final String who => Text(
                                  who,
                                  style: text.bodySmall?.copyWith(color: context.colors.muted),
                                ),
                                null => null,
                              },
                            ),
                          RadioListTile<String>(
                            contentPadding: EdgeInsetsDirectional.zero,
                            value: '',
                            title: Text(l.bank_row_recordNew),
                          ),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
            ),
            fieldGap,
          ],
      ],
    );
  }
}
