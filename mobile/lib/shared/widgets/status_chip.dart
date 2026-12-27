import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/shared/widgets/bo_icon.dart';
import 'package:material_ui/material_ui.dart';

/// What a chip says, by colour and by icon together: no meaning by colour alone. [accent] is the
/// Needs-you colour, for a question waiting on a row (transactions.md).
enum ChipTone {
  positive(BoIcons.check),
  negative(BoIcons.alert),
  warning(BoIcons.clock),
  info(BoIcons.info),
  bank(BoIcons.link),
  byHand(BoIcons.pencil),
  brand(null),
  accent(BoIcons.sparkle);

  ChipTone(this.icon);

  /// The icon a chip of this tone shows unless told otherwise.
  final BoIcons? icon;
}

/// A short status in words, on its tone's soft ground with its icon: *Paid*, *Over by $11.20*,
/// *Bank · 6:00 AM*. The web's `app-chip`. Not a control: a chip that filters is a button.
class StatusChip extends StatelessWidget {
  const StatusChip({required this.tone, required this.label, this.icon, super.key});

  final ChipTone tone;
  final String label;

  /// Another icon than the tone's (`repeat` for *Every month*).
  final BoIcons? icon;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final (ground, ink) = switch (tone) {
      ChipTone.positive => (c.positiveSoft, c.positive),
      ChipTone.negative => (c.negativeSoft, c.negative),
      ChipTone.warning => (c.warningSoft, c.warning),
      ChipTone.info => (c.infoSoft, c.info),
      ChipTone.bank => (c.bankSoft, c.bank),
      ChipTone.byHand => (c.byHandSoft, c.byHand),
      ChipTone.brand => (c.brandSoft, c.brand),
      ChipTone.accent => (c.accentSoft, c.accentInk),
    };
    final shown = icon ?? tone.icon;
    final scale = MediaQuery.textScalerOf(context);
    // Keeps its own size where a parent would stretch it (a list, a stretched column).
    return Align(
      alignment: AlignmentDirectional.centerStart,
      widthFactor: 1,
      heightFactor: 1,
      child: Container(
        constraints: BoxConstraints(minHeight: scale.scale(SizeTokens.chipH)),
        padding: const EdgeInsetsDirectional.symmetric(
          horizontal: SizeTokens.chipPadX,
          vertical: SpaceTokens.s1,
        ),
        decoration: BoxDecoration(
          color: ground,
          borderRadius: BorderRadius.circular(RadiusTokens.pill),
        ),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          spacing: SpaceTokens.s1,
          children: [
            if (shown != null) BoIcon(shown, size: scale.scale(SizeTokens.chipIcon), color: ink),
            Flexible(
              child: Text(
                label,
                style: typeface(
                  size: TypeScaleTokens.small,
                  weight: WeightTokens.medium,
                  height: LeadingTokens.snug,
                  color: ink,
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
