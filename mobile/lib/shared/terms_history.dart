import 'package:budget_owl/features/debt/domain/plan_view.dart' show Formats;
import 'package:budget_owl/shared/said.dart';
import 'package:meta/meta.dart';

/// One row of a bill's amount history or a debt's terms history, already in words (ADR-0056) — the
/// web's `TermsHistoryRow`.
///
/// [from] is *"From Jan 1, 2027"* or *"From the start"*; [changes] are only the fields that moved
/// against the row before it, *"$45.00 → $48.00"*. The feature that owns the rows words them,
/// because wording needs the reader's locale and the row's currency.
@immutable
final class TermsHistoryRow {
  const TermsHistoryRow({
    required this.id,
    required this.from,
    required this.changes,
    required this.removable,
  });

  final String id;
  final String from;
  final List<String> changes;

  /// The first row has always applied and is never removable.
  final bool removable;

  @override
  bool operator ==(Object other) =>
      other is TermsHistoryRow &&
      other.id == id &&
      other.from == from &&
      other.removable == removable &&
      other.changes.length == changes.length &&
      Iterable<int>.generate(changes.length).every((i) => changes[i] == other.changes[i]);

  @override
  int get hashCode => Object.hash(id, from, removable, Object.hashAll(changes));

  @override
  String toString() => 'TermsHistoryRow($id, $from, $changes, removable: $removable)';
}

/// *"old → new"*, the one shape every changed figure is told in.
String termsArrow(Formats f, String from, String to) =>
    f.message(Said('terms.change', {'from': from, 'to': to}));

/// *"From the start"* / *"From {date}"* for a row whose own date or month is already worded.
String termsFrom(Formats f, {String? worded}) => worded == null
    ? f.message(const Said('terms.fromStart'))
    : f.message(Said('terms.fromDate', {'date': worded}));
