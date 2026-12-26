import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/domain/signed_balance.dart';
import 'package:material_ui/material_ui.dart';

/// What a [BalanceField] holds: the figure as typed, and which side of zero it is on (#147).
///
/// [ledger] is the signed string the API takes, so the forms around it send exactly what they
/// sent before. Until the person picks a side, or the field is filled with a figure that has one,
/// the side follows [card]: switching a new account to a card turns its figure into what is owed.
class BalanceController extends ChangeNotifier {
  BalanceController({bool card = false}) : _card = card, _negative = startingNegative(card: card);

  /// The figure, without a sign.
  final TextEditingController figure = TextEditingController();

  bool _card;
  bool _negative;
  bool _chosen = false;

  /// A card is asked what is owed; everything else what it holds.
  bool get card => _card;
  set card(bool value) {
    if (value == _card) return;
    _card = value;
    if (!_chosen) _negative = startingNegative(card: value);
    notifyListeners();
  }

  /// The ledger's sign: below zero. On a card that is owed; on anything else, overdrawn.
  bool get negative => _negative;

  /// The signed string to send: `-523.10` for a card owing 523.10.
  String get ledger => toLedger(figure.text, negative: _negative);

  /// The person picked a side.
  void choose({required bool negative}) {
    _negative = negative;
    _chosen = true;
    notifyListeners();
  }

  /// Fills the field from a signed string: the form opened, was reloaded, or was prefilled.
  void fill(String ledger) {
    final split = fromLedger(ledger, card: _card);
    figure.text = split.figure;
    _negative = split.negative;
    _chosen = !isZeroFigure(split.figure);
    notifyListeners();
  }

  /// A sign typed at the front, where a keyboard has one, moves to the choice and leaves the box.
  void takeTypedSign() {
    final read = readTypedSign(figure.text);
    final negative = read.negative;
    if (negative == null) return;
    final removed = figure.text.length - read.figure.length;
    final at = (figure.selection.baseOffset - removed).clamp(0, read.figure.length);
    figure.value = TextEditingValue(
      text: read.figure,
      selection: TextSelection.collapsed(offset: at),
    );
    choose(negative: negative);
  }

  @override
  void dispose() {
    figure.dispose();
    super.dispose();
  }
}

/// A balance field that works on any keyboard (#147): the figure, and a two-way choice for which
/// side of zero it is on. A card offers *I owe this* / *Card owes me*, anything else
/// *Money in it* / *Below zero (overdrawn)*. The web's `app-balance-field`.
class BalanceField extends StatelessWidget {
  const BalanceField({
    required this.controller,
    required this.label,
    this.helper,
    this.validator,
    this.onChanged,
    this.forceErrorText,
    this.enabled = true,
    super.key,
  });

  final BalanceController controller;
  final String label;
  final String? helper;

  /// Given [BalanceController.ledger], the signed string, not the figure alone.
  final String? Function(String ledger)? validator;

  /// After the figure or the side changed.
  final VoidCallback? onChanged;
  final String? forceErrorText;
  final bool enabled;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    return ListenableBuilder(
      listenable: controller,
      builder: (context, _) {
        final card = controller.card;
        final sides = card
            ? [(true, l.accounts_sign_owed), (false, l.accounts_sign_inCredit)]
            : [(false, l.accounts_sign_held), (true, l.accounts_sign_overdrawn)];
        return Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            TextFormField(
              controller: controller.figure,
              enabled: enabled,
              // Signed where the keyboard can offer a minus; the choice below works without one.
              keyboardType: const TextInputType.numberWithOptions(signed: true, decimal: true),
              textDirection: TextDirection.ltr,
              autocorrect: false,
              enableSuggestions: false,
              onChanged: (_) {
                controller.takeTypedSign();
                onChanged?.call();
              },
              decoration: InputDecoration(labelText: label, helperText: helper, helperMaxLines: 10),
              forceErrorText: forceErrorText,
              validator: validator == null ? null : (_) => validator!(controller.ledger),
            ),
            const SizedBox(height: SpaceTokens.s2),
            Semantics(
              container: true,
              label: card ? l.accounts_sign_cardLabel : l.accounts_sign_label,
              child: SegmentedButton<bool>(
                // The plain-words labels wrap at large text sizes: room above and below, centred,
                // so a second line does not touch the border.
                style: const ButtonStyle(
                  padding: WidgetStatePropertyAll(
                    EdgeInsets.symmetric(horizontal: SpaceTokens.s3, vertical: SpaceTokens.s1),
                  ),
                ),
                segments: [
                  for (final (negative, text) in sides)
                    ButtonSegment(
                      value: negative,
                      label: Text(text, textAlign: TextAlign.center),
                    ),
                ],
                selected: {controller.negative},
                showSelectedIcon: false,
                onSelectionChanged: enabled
                    ? (chosen) {
                        controller.choose(negative: chosen.first);
                        onChanged?.call();
                      }
                    : null,
              ),
            ),
          ],
        );
      },
    );
  }
}
