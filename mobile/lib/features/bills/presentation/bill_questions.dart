import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/bills/data/statement_names.dart';
import 'package:budget_owl/features/bills/domain/bills_month.dart';
import 'package:budget_owl/features/needs_you/data/answering.dart';
import 'package:budget_owl/features/needs_you/domain/needs_you.dart';
import 'package:budget_owl/features/needs_you/presentation/answer_note.dart';
import 'package:budget_owl/shared/widgets/bo_icons.g.dart';
import 'package:budget_owl/shared/widgets/inbox.dart';
import 'package:budget_owl/shared/widgets/payee_avatar.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/write_failure.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// The bill questions in the one Needs you list (#163, ADR-0083): a row whose statement name
/// matched, but whose amount, date or bill was not certain: each one shared [InboxItem], a line of
/// detail and at most two taps. Draws nothing when there is none, or on a server without them. A
/// viewer reads them and has no buttons.
///
/// A debt's bill paid above its range, in a month with a planned extra left, asks instead "Count the
/// extra $X toward December 2026's planned extra?" (#170): Yes and No, with Not this bill one tap
/// further in, so the item still has two answers.
///
/// A card payment that landed any other way than Pay a card, on a card whose debt has a planned
/// extra open that month, asks the same question in the same list (#172): *Yes, count it* and *No*.
/// A planning figure; nothing moves either way.
///
/// A bank row that reads as a card payment for a card kept by hand asks "Was this a payment to
/// {card}?" (#176, G11): Yes records it as Pay a card would, with the bank's row as the money that
/// left; with several such cards, Yes shows them to choose from. No stops asking.
///
/// Under each item's answers, one line says what the primary tap moves (`needs_you.dart`).
class BillQuestionsSection extends ConsumerStatefulWidget {
  const BillQuestionsSection({this.gutter = true, this.shown, this.about, super.key});

  /// False inside the check-in's step, which already has its own gutters.
  final bool gutter;

  /// How many of each kind to draw (Home's first three); every one when null.
  final Shown? shown;

  /// On Bills & income, under Still to pay: only the bill questions about these occurrences
  /// ([dueKey]s), and none of the card or debt questions, which stay on Needs you.
  final Set<String>? about;

  @override
  ConsumerState<BillQuestionsSection> createState() => _BillQuestionsSectionState();
}

class _BillQuestionsSectionState extends ConsumerState<BillQuestionsSection> {
  String? _busy;
  String? _error;

  /// What the last Yes did, said as the bank's *Same one* says "Matched to your entry." (#176).
  String? _done;

  /// Takes back what that Yes recorded, and only that; null when there is nothing to take back.
  Future<void> Function()? _undo;

  /// What Undo says once done; "Undone." when null.
  String? _undone;

  /// The question whose bills are showing (several bills share the name).
  String? _open;

  /// The question whose other answers (Not this bill) are showing, on "Count the extra?".
  String? _more;

  Future<void> _answer(BillAsk ask, AskChoice? choice, {bool? countExtra}) async {
    final answering = ref.read(needsYouAnsweringProvider.notifier);
    if (!answering.begin()) return;
    setState(() {
      _busy = ask.id;
      _error = null;
    });
    try {
      final writer = ref.read(statementNamesWriterProvider);
      if (choice == null) {
        await writer.notThisBill(ask.id);
      } else {
        await writer.markPaid(ask.id, choice, countExtra: countExtra);
      }
    } on AppError catch (error) {
      if (mounted) setState(() => _error = writeFailureText(context, ref, error));
    } finally {
      answering.end();
      if (mounted) setState(() => _busy = null);
    }
  }

  Future<void> _answerCard(CardExtraAsk ask, {required bool count}) async {
    final answering = ref.read(needsYouAnsweringProvider.notifier);
    if (!answering.begin()) return;
    setState(() {
      _busy = ask.transferGroupId;
      _error = null;
    });
    try {
      await ref.read(statementNamesWriterProvider).countCardExtra(ask, count: count);
    } on AppError catch (error) {
      if (mounted) setState(() => _error = writeFailureText(context, ref, error));
    } finally {
      answering.end();
      if (mounted) setState(() => _busy = null);
    }
  }

  Future<void> _answerClaim(ClaimAsk ask, {required bool same}) async {
    final l = context.l10n;
    final due = context.date(ask.dueDate);
    final answering = ref.read(needsYouAnsweringProvider.notifier);
    if (!answering.begin()) return;
    setState(() {
      _busy = ask.occurrenceId;
      _error = null;
      _done = null;
      _undo = null;
      _undone = null;
    });
    try {
      final writer = ref.read(statementNamesWriterProvider);
      await writer.answerClaim(ask, same: same);
      final debtId = ask.debtId;
      if (same && mounted) {
        setState(() {
          _done = l.billMatch_claim_done(due);
          _undo = debtId == null ? null : () => writer.unclaim(debtId, ask.paymentId);
        });
      }
    } on AppError catch (error) {
      if (mounted) setState(() => _error = writeFailureText(context, ref, error));
    } finally {
      answering.end();
      if (mounted) setState(() => _busy = null);
    }
  }

  Future<void> _answerHeld(HeldAsk ask, {required bool record}) async {
    final l = context.l10n;
    final answering = ref.read(needsYouAnsweringProvider.notifier);
    if (!answering.begin()) return;
    setState(() {
      _busy = ask.occurrenceId;
      _error = null;
      _done = null;
      _undo = null;
      _undone = null;
    });
    try {
      final writer = ref.read(statementNamesWriterProvider);
      final payment = await writer.answerHeld(ask, record: record);
      final debtId = ask.debtId;
      if (mounted) {
        setState(() {
          if (!record) {
            // Nothing was recorded, so there is nothing to undo.
            _done = l.billMatch_held_left;
            return;
          }
          _done = l.billMatch_held_recorded(ask.debtName);
          _undo = payment == null || debtId == null
              ? null
              : () => writer.deleteHeldPayment(debtId, payment);
          // The server spends the date's hold, so it is not asked about again.
          _undone = l.billMatch_held_undone;
        });
      }
    } on AppError catch (error) {
      if (mounted) setState(() => _error = writeFailureText(context, ref, error));
    } finally {
      answering.end();
      if (mounted) setState(() => _busy = null);
    }
  }

  /// [cardId] is Yes, to that card; null is No.
  Future<void> _answerCardPayment(CardPaymentAsk ask, String? cardId) async {
    final l = context.l10n;
    final answering = ref.read(needsYouAnsweringProvider.notifier);
    if (!answering.begin()) return;
    setState(() {
      _busy = ask.transactionId;
      _error = null;
      _done = null;
      _undo = null;
      _undone = null;
    });
    try {
      final writer = ref.read(statementNamesWriterProvider);
      if (cardId == null) {
        await writer.notACardPayment(ask);
      } else {
        final transfer = await writer.payCardFromRow(ask, cardId);
        final card = ask.cards.where((one) => one.id == cardId).firstOrNull?.name ?? '';
        if (mounted) {
          setState(() {
            _done = l.billMatch_cardPayment_done(card);
            _undo = transfer == null ? null : () => writer.undoCardPayment(transfer);
          });
        }
      }
    } on AppError catch (error) {
      if (mounted) setState(() => _error = writeFailureText(context, ref, error));
    } finally {
      answering.end();
      if (mounted) setState(() => _busy = null);
    }
  }

  /// Undo of the last Yes: then "Undone.", and the question is asked again if the server says so.
  Future<void> _undoAnswer() async {
    final undo = _undo;
    if (undo == null) return;
    final l = context.l10n;
    final answering = ref.read(needsYouAnsweringProvider.notifier);
    if (!answering.begin()) return;
    setState(() {
      _busy = 'undo';
      _error = null;
    });
    try {
      await undo();
      if (mounted) {
        setState(() {
          _done = _undone ?? l.billMatch_answer_undone;
          _undo = null;
          _undone = null;
        });
      }
    } on AppError catch (error) {
      if (mounted) setState(() => _error = writeFailureText(context, ref, error));
    } finally {
      answering.end();
      if (mounted) setState(() => _busy = null);
    }
  }

  @override
  Widget build(BuildContext context) {
    final writer = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;
    final online = canWriteNow(ref);
    final whole = ref.watch(billMatchesProvider).data;
    final about = widget.about;
    final inbox = whole == null || about == null
        ? whole
        : BillMatchInbox(
            marked: const [],
            asks: asksAbout(whole.asks, about),
            asksTotal: whole.asksTotal,
          );
    if (inbox == null ||
        (inbox.asks.isEmpty &&
            inbox.cardExtras.isEmpty &&
            inbox.cardPaymentAsks.isEmpty &&
            inbox.claimAsks.isEmpty &&
            inbox.heldAsks.isEmpty &&
            _error == null &&
            _done == null)) {
      return const SizedBox.shrink();
    }
    final l = context.l10n;
    Widget gutter(Widget child) => widget.gutter ? Gutter(child: child) : child;
    List<T> cut<T>(List<T> all, NeedsYouKind kind) =>
        all.take(widget.shown?[kind] ?? all.length).toList();
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: SpaceTokens.s2,
      children: [
        if (_done case final done?)
          gutter(
            NoticeBanner(
              text: done,
              success: true,
              action: _undo == null || !writer
                  ? null
                  : TextButton(
                      onPressed: online && _busy == null && !ref.watch(needsYouAnsweringProvider)
                          ? _undoAnswer
                          : null,
                      child: Text(l.billMatch_review_undo),
                    ),
            ),
          ),
        if (_error != null) gutter(NoticeBanner(text: _error!, icon: Icons.error_outline)),
        for (final ask in cut(inbox.asks, NeedsYouKind.billAsk))
          gutter(_item(context, ask, canAnswer: writer, online: online)),
        for (final ask in cut(inbox.cardExtras, NeedsYouKind.cardExtra))
          gutter(_cardItem(context, ask, canAnswer: writer, online: online)),
        for (final ask in cut(inbox.claimAsks, NeedsYouKind.claim))
          gutter(_claimItem(context, ask, canAnswer: writer, online: online)),
        for (final ask in cut(inbox.heldAsks, NeedsYouKind.held))
          gutter(_heldItem(context, ask, canAnswer: writer, online: online)),
        for (final ask in cut(inbox.cardPaymentAsks, NeedsYouKind.cardPayment))
          gutter(_cardPaymentItem(context, ask, canAnswer: writer, online: online)),
      ],
    );
  }

  /// "Was your $1,800.00 payment on Dec 3 the Dec 19 payment for Mortgage?" (#176).
  Widget _claimItem(
    BuildContext context,
    ClaimAsk ask, {
    required bool canAnswer,
    required bool online,
  }) {
    final l = context.l10n;
    final enabled = online && _busy == null && !ref.watch(needsYouAnsweringProvider);
    return InboxItem(
      key: ValueKey(ask.occurrenceId),
      leading: PayeeAvatar(name: ask.billName, size: AvatarSize.sm),
      title: l.billMatch_claim_title(
        context.money(ask.paymentAmount),
        context.date(ask.paymentDate),
        context.date(ask.dueDate),
        ask.debtName,
      ),
      detail: l.billMatch_claim_detail(
        ask.billName,
        context.money(ask.rowAmount),
        context.date(ask.rowDate),
      ),
      note: answerNoteText(context, ClaimNote(ask.debtName)),
      actions: canAnswer
          ? [
              InboxAction(
                l.billMatch_claim_same,
                enabled ? () => _answerClaim(ask, same: true) : null,
                primary: true,
              ),
              InboxAction(
                l.billMatch_claim_another,
                enabled ? () => _answerClaim(ask, same: false) : null,
              ),
            ]
          : const [],
    );
  }

  /// "Your bank paid Mortgage $1,800.00 on Dec 19. Record it on Mortgage?" (#176).
  Widget _heldItem(
    BuildContext context,
    HeldAsk ask, {
    required bool canAnswer,
    required bool online,
  }) {
    final l = context.l10n;
    final enabled = online && _busy == null && !ref.watch(needsYouAnsweringProvider);
    return InboxItem(
      key: ValueKey('held-${ask.occurrenceId}'),
      leading: PayeeAvatar(name: ask.billName, size: AvatarSize.sm),
      title: l.billMatch_held_title(
        ask.billName,
        context.money(ask.rowAmount),
        context.date(ask.rowDate),
        ask.debtName,
      ),
      detail: l.billMatch_held_detail(ask.debtName),
      note: answerNoteText(context, HeldNote(ask.debtName)),
      actions: canAnswer
          ? [
              InboxAction(
                l.billMatch_held_record,
                enabled ? () => _answerHeld(ask, record: true) : null,
                primary: true,
              ),
              InboxAction(
                l.billMatch_held_leave,
                enabled ? () => _answerHeld(ask, record: false) : null,
              ),
            ]
          : const [],
    );
  }

  /// "Was this a payment to Capital One?" (#176, G11).
  Widget _cardPaymentItem(
    BuildContext context,
    CardPaymentAsk ask, {
    required bool canAnswer,
    required bool online,
  }) {
    final l = context.l10n;
    final enabled = online && _busy == null && !ref.watch(needsYouAnsweringProvider);
    final one = ask.cards.length == 1 ? ask.cards.single : null;
    return InboxItem(
      key: ValueKey(ask.transactionId),
      leading: PayeeAvatar(name: ask.payeeName, size: AvatarSize.sm),
      title: one == null
          ? l.billMatch_cardPayment_titleMany
          : l.billMatch_cardPayment_titleOne(one.name),
      detail: l.billMatch_cardPayment_detail(
        ask.payeeName,
        context.money(ask.amount),
        ask.accountName,
        context.date(ask.date),
      ),
      note: answerNoteText(context, cardPaymentNote(ask)),
      actions: canAnswer
          ? [
              InboxAction(
                one == null
                    ? l.billMatch_cardPayment_yesMany
                    : l.billMatch_cardPayment_yesOne(one.name),
                !enabled
                    ? null
                    : one != null
                    ? () => _answerCardPayment(ask, one.id)
                    : () => setState(
                        () => _open = _open == ask.transactionId ? null : ask.transactionId,
                      ),
                primary: true,
              ),
              InboxAction(
                l.billMatch_cardPayment_no,
                enabled ? () => _answerCardPayment(ask, null) : null,
              ),
            ]
          : const [],
      child: canAnswer && _open == ask.transactionId
          ? Wrap(
              spacing: SpaceTokens.s2,
              runSpacing: SpaceTokens.s2,
              children: [
                for (final card in ask.cards)
                  OutlinedButton(
                    onPressed: enabled ? () => _answerCardPayment(ask, card.id) : null,
                    child: Text(card.name),
                  ),
              ],
            )
          : null,
    );
  }

  /// "Count the extra $X toward August 2026's planned extra?" about a card payment (#172).
  Widget _cardItem(
    BuildContext context,
    CardExtraAsk ask, {
    required bool canAnswer,
    required bool online,
  }) {
    final l = context.l10n;
    final enabled = online && _busy == null && !ref.watch(needsYouAnsweringProvider);
    return InboxItem(
      key: ValueKey(ask.transferGroupId),
      leading: PayeeAvatar(name: ask.cardName, icon: BoIcons.card, size: AvatarSize.sm),
      title: l.billMatch_ask_countExtra(
        context.money(ask.countExtra.amount),
        monthText(ask.countExtra.month, context.localeName),
      ),
      detail: l.billMatch_ask_cardExtra(
        ask.cardName,
        context.money(ask.amount),
        ask.fromAccountName,
        context.date(ask.date),
      ),
      note: answerNoteText(context, const CardExtraNote()),
      actions: canAnswer
          ? [
              InboxAction(
                l.billMatch_action_countExtra,
                enabled ? () => _answerCard(ask, count: true) : null,
                primary: true,
              ),
              InboxAction(
                l.billMatch_action_dontCountCard,
                enabled ? () => _answerCard(ask, count: false) : null,
              ),
            ]
          : const [],
    );
  }

  /// One shared inbox item (as the bank matcher's are): Mark paid and Not this bill. When the name
  /// fits several bills, Mark paid opens the short list of them in place.
  Widget _item(BuildContext context, BillAsk ask, {required bool canAnswer, required bool online}) {
    final l = context.l10n;
    final payable = payableChoices(ask);
    final enabled = online && _busy == null && !ref.watch(needsYouAnsweringProvider);
    final note = answerNoteText(context, billAskNote(ask));
    if (countsExtra(ask)) {
      return InboxItem(
        key: ValueKey(ask.id),
        leading: PayeeAvatar(name: ask.payeeName, size: AvatarSize.sm),
        title: l.billMatch_ask_countExtra(
          context.money(ask.countExtra!.amount),
          monthText(ask.countExtra!.month, context.localeName),
        ),
        detail: _countExtraDetail(context, ask),
        note: note,
        actions: canAnswer
            ? [
                InboxAction(
                  l.billMatch_action_countExtra,
                  enabled ? () => _answer(ask, payable.single, countExtra: true) : null,
                  primary: true,
                ),
                InboxAction(
                  l.billMatch_action_dontCount,
                  enabled ? () => _answer(ask, payable.single, countExtra: false) : null,
                ),
              ]
            : const [],
        child: !canAnswer
            ? null
            : _more == ask.id
            ? Align(
                alignment: AlignmentDirectional.centerStart,
                child: OutlinedButton(
                  onPressed: enabled ? () => _answer(ask, null) : null,
                  child: Text(l.billMatch_action_notThisBill),
                ),
              )
            : Align(
                alignment: AlignmentDirectional.centerStart,
                child: TextButton(
                  onPressed: () => setState(() => _more = ask.id),
                  child: Text(l.billMatch_ask_otherAnswers),
                ),
              ),
      );
    }
    return InboxItem(
      key: ValueKey(ask.id),
      leading: PayeeAvatar(name: ask.payeeName, size: AvatarSize.sm),
      title: _title(context, ask),
      detail: _detail(context, ask),
      note: note,
      actions: canAnswer
          ? [
              if (payable.isNotEmpty)
                InboxAction(
                  l.billMatch_action_markPaid,
                  !enabled
                      ? null
                      : payable.length == 1
                      ? () => _answer(ask, payable.single)
                      : () => setState(() => _open = _open == ask.id ? null : ask.id),
                  primary: true,
                ),
              InboxAction(
                l.billMatch_action_notThisBill,
                enabled ? () => _answer(ask, null) : null,
              ),
            ]
          : const [],
      child: canAnswer && _open == ask.id
          ? Wrap(
              spacing: SpaceTokens.s2,
              runSpacing: SpaceTokens.s2,
              children: [
                for (final choice in payable)
                  OutlinedButton(
                    onPressed: enabled ? () => _answer(ask, choice) : null,
                    child: Text(l.billMatch_action_markBill(choice.billName)),
                  ),
              ],
            )
          : null,
    );
  }

  String _countExtraDetail(BuildContext context, BillAsk ask) {
    final l = context.l10n;
    final first = ask.choices.first;
    final amount = context.money(ask.amount);
    final date = context.date(ask.date);
    return first.low.amount == first.high.amount
        ? l.billMatch_ask_countExtraFixed(first.billName, amount, date, context.money(first.low))
        : l.billMatch_ask_countExtraRange(
            first.billName,
            amount,
            date,
            context.money(first.low),
            context.money(first.high),
          );
  }

  String _title(BuildContext context, BillAsk ask) {
    final l = context.l10n;
    final amount = context.money(ask.amount);
    final date = context.date(ask.date);
    final bill = ask.choices.isEmpty ? null : ask.choices.first.billName;
    return ask.reason == AskReason.severalBills || bill == null
        ? l.billMatch_ask_titlePayee(amount, ask.payeeName, date)
        : l.billMatch_ask_title(bill, amount, date);
  }

  String _detail(BuildContext context, BillAsk ask) {
    final l = context.l10n;
    final first = ask.choices.isEmpty ? null : ask.choices.first;
    return switch (ask.reason) {
      AskReason.outOfRange when first == null => '',
      AskReason.outOfRange =>
        first!.low.amount == first.high.amount
            ? l.billMatch_ask_fixed(context.money(first.low))
            : l.billMatch_ask_range(context.money(first.low), context.money(first.high)),
      AskReason.twoDates => l.billMatch_ask_twoDates(first?.billName ?? ''),
      AskReason.noDate => l.billMatch_ask_noDate(first?.billName ?? ''),
      AskReason.severalBills => l.billMatch_ask_severalBills(
        ask.choices.isEmpty ? '' : ask.choices[0].billName,
        ask.choices.length < 2 ? '' : ask.choices[1].billName,
      ),
    };
  }
}
