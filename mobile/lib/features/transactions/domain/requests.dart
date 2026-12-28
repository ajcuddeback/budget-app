import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/transactions/domain/transaction.dart';
import 'package:decimal/decimal.dart';

/// Which way the money went. Chosen, never typed: nobody writing down a £42 shop types a minus
/// sign, and asking them to is how a month of income ends up recorded as spending.
enum Direction { out, into }

/// What the entry sheet holds. [amount] is the magnitude as typed.
final class TransactionForm {
  const TransactionForm({
    required this.accountId,
    required this.date,
    required this.direction,
    required this.amount,
    this.payeeName = '',
    this.categoryId,
    this.note = '',
    this.status = TransactionStatus.cleared,
    this.envelopeId,
    this.planLink,
    this.splits,
    this.tags,
  });

  /// An existing row, for editing it.
  factory TransactionForm.of(Transaction t) => TransactionForm(
    accountId: t.accountId,
    date: t.date,
    direction: t.outgoing ? Direction.out : Direction.into,
    amount: ValidAmount(magnitudeOf(t.wireAmount)),
    payeeName: t.payeeName ?? '',
    categoryId: t.categoryId,
    note: t.note ?? '',
    status: t.status == TransactionStatus.pending
        ? TransactionStatus.pending
        : TransactionStatus.cleared,
    splits: t.isSplit
        ? [
            for (final line in t.splits)
              SplitForm(
                categoryId: line.categoryId,
                amount: ValidAmount(magnitudeOf(line.wireAmount)),
              ),
          ]
        : null,
    tags: [for (final tag in t.tags) tag.name],
  );

  /// The same form under another category: *What was it?*'s payee chips, whose save is the edit
  /// form's own (a patch of what changed, so only `categoryId` and the version).
  TransactionForm withCategory(String? categoryId) => TransactionForm(
    accountId: accountId,
    date: date,
    direction: direction,
    amount: amount,
    payeeName: payeeName,
    categoryId: categoryId,
    note: note,
    status: status,
    envelopeId: envelopeId,
    planLink: planLink,
    splits: splits,
    tags: tags,
  );

  final String accountId;
  final CalendarDate date;
  final Direction direction;
  final ValidAmount amount;
  final String payeeName;

  /// Null is "Needs a category", which is a choice and not a failure to choose.
  final String? categoryId;
  final String note;
  final TransactionStatus status;

  /// "Envelope": also file it there, in the same save. Only a new transaction sends it.
  final String? envelopeId;

  /// "Pays a bill" / "Paycheck": the body of the hand attach, `{billId, dueDate, rememberRule?,
  /// recordDebtPayment?}` or `{incomeSourceId, payDate}`, built from what the server listed. Saved
  /// and attached in one request, so a refusal leaves nothing behind. **Never sent with
  /// [envelopeId]**: one owner per transaction.
  final Map<String, Object>? planLink;

  /// The lines of a split, each typed unsigned and taking [direction]; null is not split. Never
  /// sent with a `categoryId` (transactions.md rule 13).
  final List<SplitForm>? splits;

  /// Tag names as typed. **Null is "the form has no tags field"** (a server older than #96), and
  /// nothing is sent: that server refuses a property it does not know.
  final List<String>? tags;

  String get signedAmount => _signed(amount.text);

  String _signed(String magnitude) => direction == Direction.out ? '-$magnitude' : magnitude;

  /// The split's lines as the API takes them, signed with the transaction.
  List<Map<String, Object?>>? get splitBody => switch (splits) {
    final List<SplitForm> lines => [
      for (final line in lines)
        {'categoryId': ?line.categoryId, 'amount': _signed(line.amount.text)},
    ],
    null => null,
  };
}

/// One line of the split as typed: an unsigned magnitude and a category (or none).
final class SplitForm {
  const SplitForm({required this.amount, this.categoryId});

  final ValidAmount amount;
  final String? categoryId;
}

/// The most lines a split may have, and the fewest (rule 12).
const int maxSplitLines = 20;
const int minSplitLines = 2;

/// The most tags one transaction carries, and the longest name (rule 20).
const int maxTagsPerTransaction = 10;
const int maxTagLength = 40;

/// **Left to split**: the amount less the lines, both unsigned, as the person typed them — in
/// [Decimal], never a `double`. Null while the amount or any line is not an amount yet. Negative
/// when the lines come to more than the amount.
Decimal? splitRemainder(String amount, List<String> lines) {
  final total = parseAmountInput(amount, allowSign: true);
  if (total is! ValidAmount) return null;
  var left = Decimal.parse(total.text);
  for (final line in lines) {
    final typed = parseAmountInput(line);
    if (typed is! ValidAmount) return null;
    left -= Decimal.parse(typed.text);
  }
  return left;
}

/// The tag names a person typed, in order, trimmed, without blanks and without a second copy of a
/// name in another case: "Trip, trip" is one tag, as the server would make it.
List<String> addTagNames(List<String> chosen, String typed) {
  final out = [...chosen];
  for (final part in typed.split(',')) {
    final name = part.trim();
    if (name.isEmpty || name.length > maxTagLength) continue;
    if (out.any((t) => t.toLowerCase() == name.toLowerCase())) continue;
    out.add(name);
  }
  return out;
}

/// The body for `POST /api/transactions`, exactly as the web builds it: optional fields omitted
/// rather than sent empty, since an empty payee name is a validation failure and no payee at all
/// is an ordinary transaction.
Map<String, Object?> createTransactionBody(TransactionForm form) => {
  'accountId': form.accountId,
  'date': form.date.iso,
  'amount': form.signedAmount,
  'status': form.status.wire,
  if (form.payeeName.trim().isNotEmpty) 'payeeName': form.payeeName.trim(),
  // A split files the money by its lines; the row itself has no category (rule 13).
  if (form.categoryId != null && form.splits == null) 'categoryId': form.categoryId,
  'splits': ?form.splitBody,
  if (form.tags case final List<String> tags when tags.isNotEmpty) 'tags': tags,
  if (form.note.trim().isNotEmpty) 'note': form.note.trim(),
  // Only money leaving can be envelope spending: a choice left behind by switching direction is
  // not sent.
  if (form.envelopeId != null && form.direction == Direction.out) 'envelopeId': form.envelopeId,
  // One owner per transaction: the envelope wins if both were somehow set, and the form offers
  // only one of the two at a time.
  if (form.planLink != null && form.envelopeId == null) 'planLink': form.planLink,
};

/// The patch for an edit: the version and **only what changed**.
///
/// `payeeName`, `categoryId` and `note` are three-way: absent keeps, null clears, a value sets.
/// Sending the form wholesale would clear whatever the person had not touched. There is no
/// `accountId` — the server accepts none (transactions.md rule 7). Amounts are compared as
/// decimals, so `-42.5` and the server's `-42.5000` are no change.
Map<String, Object?> transactionPatch(Transaction original, TransactionForm form) {
  final patch = <String, Object?>{'version': original.version};
  if (form.date != original.date) patch['date'] = form.date.iso;
  if (!sameAmount(form.signedAmount, original.wireAmount)) patch['amount'] = form.signedAmount;
  final payee = form.payeeName.trim();
  if (payee != (original.payeeName ?? '')) patch['payeeName'] = payee.isEmpty ? null : payee;
  final lines = form.splitBody;
  if (lines != null) {
    // A new amount on a split row needs its lines with it (rule 16), and lines that changed are
    // sent whole. The row's category is the server's to clear: none is sent beside them.
    if (patch.containsKey('amount') || !_sameLines(original.splits, lines)) patch['splits'] = lines;
  } else {
    // Unsplitting is `splits: null` with the category to return to, or none (rule 17).
    if (original.isSplit) patch['splits'] = null;
    if (form.categoryId != original.categoryId) patch['categoryId'] = form.categoryId;
  }
  final tags = form.tags;
  if (tags != null && !_sameTags(original.tags, tags)) patch['tags'] = tags;
  final note = form.note.trim();
  if (note != (original.note ?? '')) patch['note'] = note.isEmpty ? null : note;
  final originalStatus = original.status == TransactionStatus.pending
      ? TransactionStatus.pending
      : original.status == TransactionStatus.cleared
      ? TransactionStatus.cleared
      : null;
  if (originalStatus != null && form.status != originalStatus) patch['status'] = form.status.wire;
  // The edit is applied first and the attach judged on what was corrected (transactions.md).
  if (form.planLink != null) patch['planLink'] = form.planLink;
  return patch;
}

bool _sameLines(List<SplitLine> original, List<Map<String, Object?>> lines) {
  if (original.length != lines.length) return false;
  for (var i = 0; i < lines.length; i++) {
    if (original[i].categoryId != lines[i]['categoryId']) return false;
    if (!sameAmount(original[i].wireAmount, lines[i]['amount']! as String)) return false;
  }
  return true;
}

/// The same names in any order: the server keeps them by name, and case is the tag's own.
bool _sameTags(List<TagChip> original, List<String> names) {
  if (original.length != names.length) return false;
  final had = {for (final t in original) t.name};
  return names.every(had.contains);
}

/// Whether a patch would change anything beyond the version it carries. An untouched sheet sends
/// nothing: a `PATCH` would bump the version and make somebody else's open edit stale.
bool patchIsEmpty(Map<String, Object?> patch) => patch.length == 1;

/// What the transfer sheet holds. Both amounts are unsigned: the direction is the two accounts.
final class TransferForm {
  const TransferForm({
    required this.fromAccountId,
    required this.toAccountId,
    required this.date,
    required this.amount,
    this.amountReceived,
    this.note = '',
    this.goalId = '',
  });

  final String fromAccountId;
  final String toAccountId;
  final CalendarDate date;
  final ValidAmount amount;

  /// Only across currencies, where it is required; never sent within one (ADR-0033).
  final ValidAmount? amountReceived;
  final String note;

  /// "Counts toward a goal", on a new transfer: `''` is none (money-flow.md, step 3).
  final String goalId;
}

/// `POST /api/transfers`. `amountReceived` is included **when and only when** [crossCurrency]:
/// absent across currencies is a `400`, and so is present within one.
Map<String, Object?> createTransferBody(TransferForm form, {required bool crossCurrency}) => {
  'fromAccountId': form.fromAccountId,
  'toAccountId': form.toAccountId,
  'date': form.date.iso,
  'amount': form.amount.text,
  if (crossCurrency && form.amountReceived != null) 'amountReceived': form.amountReceived!.text,
  if (form.note.trim().isNotEmpty) 'note': form.note.trim(),
  if (form.goalId.isNotEmpty) 'goalId': form.goalId,
};

/// The patch for a transfer edit: the pair's version and only what changed. The date compares
/// with the outgoing leg's, so an untouched date leaves each leg its own (file-import.md rule 12);
/// `amountReceived` is sent only across currencies and only when changed. No account ids.
Map<String, Object?> transferPatch(Transfer original, TransferForm form) {
  final patch = <String, Object?>{'version': original.version};
  if (form.date != original.fromDate) patch['date'] = form.date.iso;
  if (!sameAmount(form.amount.text, original.sentWire)) patch['amount'] = form.amount.text;
  final received = form.amountReceived;
  if (original.crossCurrency &&
      received != null &&
      !sameAmount(received.text, original.receivedWire)) {
    patch['amountReceived'] = received.text;
  }
  final note = form.note.trim();
  if (note != (original.fromNote ?? '')) patch['note'] = note.isEmpty ? null : note;
  return patch;
}
