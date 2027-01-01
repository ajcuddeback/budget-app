import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/session/session.dart';
import 'package:nightjar/features/bills/data/bills_repository.dart';
import 'package:nightjar/features/transactions/domain/transaction.dart';

/// "Delete this transaction?" in words, with the move from savings a bill's payment recorded
/// (#212), which deleting it removes too.
Future<String> deleteMessageFor(BuildContext context, WidgetRef ref, Transaction row) async {
  final l = context.l10n;
  final chip = row.bill;
  final move = chip == null
      ? null
      : await readPaymentMove(ref.read(apiClientProvider), chip.billId, chip.dueDate);
  if (move == null || !context.mounted) return l.transactions_deleteMessage;
  return '${l.transactions_deleteAlsoMove(context.money(move.amount), move.account)} '
      '${l.transactions_deleteMessage}';
}
