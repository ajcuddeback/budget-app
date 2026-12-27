import 'package:budget_owl/features/bank/data/bank_pairs_repository.dart';
import 'package:budget_owl/features/bank/data/bank_repository.dart';
import 'package:budget_owl/features/bills/data/statement_names.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// The number of cards on *Needs you*, for the app bar's inbox and More (bank-connections.md,
/// "The count"): "Same one?" questions, the matcher's questions and asks, and the bill questions.
///
/// Added up from the reads *Needs you* makes until the server sends one figure
/// (`GET /api/needs-you/summary`). Each read refreshes after every write, so the count follows an
/// answer. A read that failed or has not landed counts as nothing.
final needsYouCountProvider = Provider.autoDispose<int>(
  (ref) =>
      (ref.watch(bankStatusProvider).data?.needsYou ?? 0) +
      (ref.watch(bankPairsProvider).data?.needsYou ?? 0) +
      (ref.watch(billMatchesProvider).data?.waiting ?? 0),
);
