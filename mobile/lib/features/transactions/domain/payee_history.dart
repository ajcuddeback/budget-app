import 'package:budget_owl/features/transactions/domain/transaction.dart';

/// The most category chips *What was it?* offers before **Other…** (transactions.md, Redesign (A)).
const int maxPayeeCategories = 2;

/// How many of the payee's rows the detail sheet reads to find them.
const int payeeHistorySize = 20;

/// The categories [row]'s payee was filed under before, newest first, at most
/// [maxPayeeCategories]: one row per category, from the payee's [history] as
/// `GET /api/transactions?payeeId=` answered it (newest first).
///
/// Only **other** rows of **this** payee count — [history] is filtered here too, so a server that
/// ignored `payeeId` cannot put another shop's categories on the sheet. The row's own current
/// category is not offered (it is already the answer), and neither is a category in [archived]:
/// filing new money under one is refused by the picker too.
List<Transaction> payeeCategories(
  Transaction row,
  List<Transaction> history, {
  Set<String> archived = const {},
}) {
  final payee = row.payeeId;
  if (payee == null) return const [];
  final seen = <String>{};
  final out = <Transaction>[];
  for (final other in history) {
    final category = other.categoryId;
    if (other.id == row.id || other.payeeId != payee) continue;
    if (category == null || other.categoryName == null) continue;
    if (category == row.categoryId || archived.contains(category)) continue;
    if (!seen.add(category)) continue;
    out.add(other);
    if (out.length == maxPayeeCategories) break;
  }
  return out;
}
