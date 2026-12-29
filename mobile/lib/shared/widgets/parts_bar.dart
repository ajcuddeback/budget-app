import 'dart:math' as math;

import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:material_ui/material_ui.dart';

/// One part of a [PartsBar]: a share of the track, from 0 to 1, and its colour.
typedef BarPart = ({double share, Color color, Key? key});

/// A track with its parts laid end to end from the start edge: *Paid so far*'s paid, overdue and
/// still to pay, or one fill alone (*this month against last*). **Geometry only**: every share is a
/// ratio of amounts the server sent (`amountFraction`); the words beside the bar carry the figures,
/// so the drawing is left out of semantics and colour carries nothing on its own.
class PartsBar extends StatelessWidget {
  const PartsBar({required this.parts, this.height = SpaceTokens.s3, this.pill = false, super.key});

  final List<BarPart> parts;
  final double height;

  /// Fully rounded ends (the web's `--radius-pill`); otherwise the small radius.
  final bool pill;

  /// A non-zero part stays visible: at least this many logical pixels.
  static const double minPart = 2;

  @override
  Widget build(BuildContext context) {
    final radius = pill ? RadiusTokens.pill : RadiusTokens.sm;
    return ExcludeSemantics(
      child: ClipRRect(
        borderRadius: BorderRadius.circular(radius),
        child: SizedBox(
          height: height,
          child: LayoutBuilder(
            builder: (context, box) {
              var start = 0.0;
              final drawn = <Widget>[];
              for (final part in parts) {
                final share = part.share.clamp(0.0, 1.0);
                if (share <= 0) continue;
                final room = box.maxWidth - start;
                if (room <= 0) break;
                // Never past the track's end, even when the parts before took the last pixels.
                final width = math.min(room, math.max(minPart, box.maxWidth * share));
                drawn.add(
                  PositionedDirectional(
                    start: start,
                    top: 0,
                    bottom: 0,
                    width: width,
                    child: ColoredBox(key: part.key, color: part.color),
                  ),
                );
                start += width;
              }
              return Stack(
                children: [
                  Positioned.fill(child: ColoredBox(color: context.colors.barTrack)),
                  ...drawn,
                ],
              );
            },
          ),
        ),
      ),
    );
  }
}

/// A key's swatch: the colour of the part the words beside it name.
class BarKey extends StatelessWidget {
  const BarKey(this.color, {super.key});

  final Color color;

  @override
  Widget build(BuildContext context) => ExcludeSemantics(
    child: Container(
      width: SpaceTokens.s3,
      height: SpaceTokens.s3,
      decoration: BoxDecoration(color: color, borderRadius: BorderRadius.circular(RadiusTokens.xs)),
    ),
  );
}
