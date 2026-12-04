import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/import/domain/import.dart';
import 'package:budget_owl/features/import/domain/import_answers.dart';
import 'package:budget_owl/features/import/domain/import_questions.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:material_ui/material_ui.dart';

/// The two per-row questions an import asks (file-import.md rule 13, #57 and #65), mirroring the
/// web's `import-same-one` and `import-card-question` components.
///
/// Presentational: the screen holds the answers and these report what the person chose. Every
/// payee is the statement's own text, never inside a sentence, so a right-to-left override in
/// somebody's file cannot reorder the words around it. **No amount is parsed to a `double`**: the
/// split's running total is exact [Decimal](package:decimal) arithmetic in `import_answers.dart`.

/// A framed question, so a list of them reads as separate questions.
class _QuestionFrame extends StatelessWidget {
  const _QuestionFrame({required this.child});

  final Widget child;

  // A Material, not a coloured box: the radio tiles inside paint their ink on the nearest one.
  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s3),
    child: Material(
      color: context.colors.surface,
      borderRadius: BorderRadius.circular(RadiusTokens.md),
      child: Padding(padding: const EdgeInsetsDirectional.all(SpaceTokens.s3), child: child),
    ),
  );
}

class _Muted extends StatelessWidget {
  const _Muted(this.text);

  final String text;

  @override
  Widget build(BuildContext context) => Text(
    text,
    style: Theme.of(context).textTheme.bodySmall?.copyWith(color: context.colors.muted),
  );
}

/// "Aug 5, 2026 · CORNER KITCHEN · −$4.50", each part its own text.
class _Line extends StatelessWidget {
  const _Line({required this.label, required this.date, required this.payee, required this.amount});

  final String label;
  final CalendarDate? date;
  final String? payee;
  final Money? amount;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    return Padding(
      padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(label, style: text.bodySmall?.copyWith(color: context.colors.muted)),
          Wrap(
            spacing: SpaceTokens.s2,
            children: [
              if (date != null) Text(context.date(date!), style: text.bodyMedium),
              Text(payee ?? context.l10n.transactions_noPayee, style: text.bodyMedium),
              if (amount != null)
                Text(
                  context.money(amount!),
                  textDirection: context.amountDirection,
                  style: text.bodyMedium?.copyWith(fontWeight: FontWeight.w600),
                ),
            ],
          ),
        ],
      ),
    );
  }
}

/// **Same one?** for a likely match (#57): the statement's line, the recorded row it resembles,
/// and three answers. Skip is the default (an unanswered question is today's left-out row), and
/// **Same one is offered only when the server says it may be** (`sameOffered`).
class SameOneQuestion extends StatelessWidget {
  const SameOneQuestion({
    required this.item,
    required this.answer,
    required this.onAnswer,
    super.key,
  });

  final Attention item;
  final SameOne answer;
  final ValueChanged<SameOne> onAnswer;

  @override
  Widget build(BuildContext context) {
    final match = item.likelyMatch;
    if (match == null) return const SizedBox.shrink();
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final choices = [
      if (match.sameOffered) (SameOne.same, l.import_same_SAME),
      (SameOne.newOne, l.import_same_NEW),
      (SameOne.skip, l.import_same_SKIP),
    ];
    return _QuestionFrame(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Semantics(header: true, child: Text(l.import_same_legend, style: text.titleSmall)),
          _Line(
            label: l.import_same_bank,
            date: item.date,
            payee: item.payeeName,
            amount: item.amount,
          ),
          _Line(
            label: l.import_same_recorded,
            date: match.date,
            payee: match.payeeName,
            amount: match.amount,
          ),
          RadioGroup<SameOne>(
            groupValue: answer,
            onChanged: (next) {
              if (next != null) onAnswer(next);
            },
            child: Column(
              children: [
                for (final (value, label) in choices)
                  RadioListTile<SameOne>(
                    key: ValueKey('same-${item.row}-${value.wire}'),
                    value: value,
                    contentPadding: EdgeInsetsDirectional.zero,
                    title: Text(label),
                  ),
              ],
            ),
          ),
          if (answer == SameOne.same)
            _Muted(match.adoptsDate ? l.import_same_takesDate : l.import_same_keepsDate),
          if (!match.sameOffered) _Muted(l.import_same_notOffered),
        ],
      ),
    );
  }
}

/// One card question (#65): which card a payment in the statement was for, that it was not a
/// card payment, or that it was split across two to five cards.
///
/// The server's suggestion arrives as the pre-selected [choice]; the person can change it and
/// nothing is applied unseen. On a card's own statement the only question is whether the incoming
/// row is the same payment as another account's outgoing one.
class CardQuestion extends StatelessWidget {
  const CardQuestion({required this.row, required this.choice, required this.onChosen, super.key});

  final CardPaymentRow row;

  /// Null while nothing is chosen.
  final CardChoice? choice;

  /// Null clears the answer: on a card's own statement, No is no answer at all.
  final ValueChanged<CardChoice?> onChosen;

  CardPaymentQuestion get _question => row.cardPayment;

  @override
  Widget build(BuildContext context) =>
      _question.side == CardSide.bank ? _bank(context) : _cardSide(context);

  String _cardLabel(AppLocalizations l, OfferedCard card) =>
      card.lastFour == null ? card.name : l.accounts_nameWithDigits(card.name, card.lastFour!);

  Widget _bank(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final current = choice;
    final selected = switch (current) {
      CardPick(:final cardAccountId) => 'card:$cardAccountId',
      SplitChoice() => 'split',
      NotCard() => 'not',
      _ => null,
    };
    final shown = Money(row.amount.amount.abs(), row.amount.currency);
    final pairing = current is CardPick ? _question.cardById(current.cardAccountId) : null;
    return _QuestionFrame(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Semantics(
            header: true,
            child: Text(
              l.import_card_legend(context.money(shown), context.date(row.date)),
              style: text.titleSmall,
            ),
          ),
          if (row.payeeName != null) _Muted(row.payeeName!),
          RadioGroup<String>(
            groupValue: selected,
            onChanged: (value) {
              if (value == null) return;
              if (value == 'split') {
                onChosen(
                  SplitChoice([
                    for (final card in _question.cards.take(minSplitParts))
                      SplitPart(cardAccountId: card.accountId, amount: ''),
                  ]),
                );
              } else if (value == 'not') {
                onChosen(const NotCard());
              } else {
                final card = _question.cardById(value.substring('card:'.length));
                if (card != null) onChosen(CardPick(card.accountId, pair: card.pairWith != null));
              }
            },
            child: Column(
              children: [
                for (final card in _question.cards)
                  RadioListTile<String>(
                    key: ValueKey('card-${row.row}-${card.accountId}'),
                    value: 'card:${card.accountId}',
                    contentPadding: EdgeInsetsDirectional.zero,
                    title: Text(_cardLabel(l, card)),
                    subtitle: _question.suggested == card.accountId
                        ? Text(l.import_card_suggested)
                        : null,
                  ),
                if (_question.cards.length >= minSplitParts)
                  RadioListTile<String>(
                    key: ValueKey('card-${row.row}-split'),
                    value: 'split',
                    contentPadding: EdgeInsetsDirectional.zero,
                    title: Text(l.import_card_split),
                  ),
                RadioListTile<String>(
                  key: ValueKey('card-${row.row}-not'),
                  value: 'not',
                  contentPadding: EdgeInsetsDirectional.zero,
                  title: Text(l.import_card_notCard),
                ),
              ],
            ),
          ),
          if (current is CardPick && pairing?.pairWith != null)
            CheckboxListTile(
              contentPadding: EdgeInsetsDirectional.zero,
              controlAffinity: ListTileControlAffinity.leading,
              value: current.pair,
              onChanged: (yes) => onChosen(CardPick(current.cardAccountId, pair: yes ?? false)),
              title: Text(
                l.import_card_pairWith(pairing!.name, context.date(pairing.pairWith!.date)),
              ),
            ),
          if (current is SplitChoice)
            _SplitEditor(
              key: ValueKey('split-${row.row}'),
              row: row,
              parts: current.parts,
              onChanged: (parts) => onChosen(SplitChoice(parts)),
            ),
        ],
      ),
    );
  }

  Widget _cardSide(BuildContext context) {
    final other = _question.pairWith;
    if (other == null) return const SizedBox.shrink();
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    return _QuestionFrame(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Semantics(
            header: true,
            child: Text(
              l.import_card_pairLegend(other.accountName ?? '', context.date(other.date)),
              style: text.titleSmall,
            ),
          ),
          Wrap(
            spacing: SpaceTokens.s2,
            children: [
              Text(context.date(row.date), style: text.bodySmall),
              Text(
                context.money(row.amount),
                textDirection: context.amountDirection,
                style: text.bodySmall?.copyWith(fontWeight: FontWeight.w600),
              ),
            ],
          ),
          RadioGroup<bool>(
            groupValue: choice is PairChoice,
            onChanged: (yes) => onChosen(yes ?? false ? const PairChoice() : null),
            child: Column(
              children: [
                RadioListTile<bool>(
                  key: ValueKey('pair-${row.row}-yes'),
                  value: true,
                  contentPadding: EdgeInsetsDirectional.zero,
                  title: Text(l.import_card_pairYes),
                ),
                RadioListTile<bool>(
                  key: ValueKey('pair-${row.row}-no'),
                  value: false,
                  contentPadding: EdgeInsetsDirectional.zero,
                  title: Text(l.import_card_pairNo),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

/// The split's parts: a card and a typed amount each (2 to 5), and a live, exact "Left to assign".
/// **The total is for the person**: the commit waits until the parts add up, the server checks
/// again and writes what it computes.
class _SplitEditor extends StatefulWidget {
  const _SplitEditor({required this.row, required this.parts, required this.onChanged, super.key});

  final CardPaymentRow row;
  final List<SplitPart> parts;
  final ValueChanged<List<SplitPart>> onChanged;

  @override
  State<_SplitEditor> createState() => _SplitEditorState();
}

class _SplitEditorState extends State<_SplitEditor> {
  late final List<TextEditingController> _amounts = [
    for (final part in widget.parts) TextEditingController(text: part.amount),
  ];

  List<OfferedCard> get _cards => widget.row.cardPayment.cards;

  @override
  void dispose() {
    for (final controller in _amounts) {
      controller.dispose();
    }
    super.dispose();
  }

  void _setCard(int index, String cardAccountId) => widget.onChanged([
    for (var i = 0; i < widget.parts.length; i++)
      if (i == index) widget.parts[i].copyWith(cardAccountId: cardAccountId) else widget.parts[i],
  ]);

  void _setAmount(int index, String amount) => widget.onChanged([
    for (var i = 0; i < widget.parts.length; i++)
      if (i == index) widget.parts[i].copyWith(amount: amount) else widget.parts[i],
  ]);

  void _add() {
    final used = {for (final part in widget.parts) part.cardAccountId};
    final next = _cards.where((card) => !used.contains(card.accountId)).firstOrNull;
    if (next == null) return;
    _amounts.add(TextEditingController());
    widget.onChanged([...widget.parts, SplitPart(cardAccountId: next.accountId, amount: '')]);
  }

  void _remove(int index) {
    _amounts.removeAt(index).dispose();
    widget.onChanged([
      for (var i = 0; i < widget.parts.length; i++)
        if (i != index) widget.parts[i],
    ]);
  }

  /// Cards another part has not taken, plus this part's own.
  List<OfferedCard> _optionsFor(int index) {
    final taken = {
      for (var i = 0; i < widget.parts.length; i++)
        if (i != index) widget.parts[i].cardAccountId,
    };
    return [
      for (final card in _cards)
        if (!taken.contains(card.accountId)) card,
    ];
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final summary = splitSummary(widget.row.amount, widget.parts);
    final canAdd = widget.parts.length < maxSplitParts && widget.parts.length < _cards.length;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        for (var i = 0; i < widget.parts.length; i++)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s3),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                DropdownButtonFormField<String>(
                  key: ValueKey('part-card-${widget.row.row}-$i-${widget.parts[i].cardAccountId}'),
                  initialValue: widget.parts[i].cardAccountId,
                  isExpanded: true,
                  decoration: InputDecoration(labelText: l.import_card_partCard('${i + 1}')),
                  items: [
                    for (final card in _optionsFor(i))
                      DropdownMenuItem(value: card.accountId, child: Text(card.name)),
                  ],
                  onChanged: (id) {
                    if (id != null) _setCard(i, id);
                  },
                ),
                const SizedBox(height: SpaceTokens.s2),
                TextField(
                  key: ValueKey('part-amount-${widget.row.row}-$i'),
                  controller: _amounts[i],
                  keyboardType: const TextInputType.numberWithOptions(decimal: true),
                  autocorrect: false,
                  enableSuggestions: false,
                  textDirection: TextDirection.ltr,
                  decoration: InputDecoration(labelText: l.import_card_partAmount('${i + 1}')),
                  onChanged: (typed) => _setAmount(i, typed),
                ),
                if (widget.parts.length > minSplitParts)
                  Align(
                    alignment: AlignmentDirectional.centerStart,
                    child: Semantics(
                      label: '${l.import_card_removePart} ${i + 1}',
                      button: true,
                      excludeSemantics: true,
                      child: TextButton(
                        onPressed: () => _remove(i),
                        child: Text(l.import_card_removePart),
                      ),
                    ),
                  ),
              ],
            ),
          ),
        if (canAdd)
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: TextButton(onPressed: _add, child: Text(l.import_card_addPart)),
          ),
        Padding(
          padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
          child: Semantics(
            liveRegion: true,
            child: Text(
              summary.exact
                  ? l.import_card_addsUp
                  : l.import_card_remaining(context.money(summary.remaining)),
              style: text.bodyMedium?.copyWith(
                fontWeight: FontWeight.w600,
                color: summary.exact ? null : context.colors.accentText,
              ),
            ),
          ),
        ),
      ],
    );
  }
}
