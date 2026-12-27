import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:material_ui/material_ui.dart';

/// The tallest a sheet grows: 92 % of the screen, as on the web.
const double sheetMaxHeight = 0.92;

/// A row's detail, or a short form, rising from the bottom: the web's `app-sheet` below 64 rem.
///
/// A modal bottom sheet with a drag handle, on the card's ground with the largest top corners,
/// that opens at [initialHeight] of the screen and drags up to [sheetMaxHeight]. [builder] gets the
/// sheet's scroll controller: give it to the one scrolling list inside, so dragging the list past
/// its top moves the sheet. [label] names it for a screen reader. It rises over the slow duration
/// with the gentle curve, and appears at once when the platform asks for no animations.
Future<T?> showBoSheet<T>(
  BuildContext context, {
  required String label,
  required Widget Function(BuildContext context, ScrollController controller) builder,
  double initialHeight = 0.6,
}) {
  final c = context.colors;
  return showModalBottomSheet<T>(
    context: context,
    isScrollControlled: true,
    useSafeArea: true,
    backgroundColor: c.surface,
    barrierColor: c.scrim,
    shape: const RoundedRectangleBorder(
      borderRadius: BorderRadius.vertical(top: Radius.circular(RadiusTokens.xl)),
    ),
    sheetAnimationStyle: MediaQuery.disableAnimationsOf(context)
        ? AnimationStyle.noAnimation
        : const AnimationStyle(duration: MotionTokens.slow, curve: MotionTokens.easeGentle),
    builder: (context) => DraggableScrollableSheet(
      expand: false,
      initialChildSize: initialHeight,
      maxChildSize: sheetMaxHeight,
      builder: (context, controller) => Semantics(
        label: label,
        namesRoute: true,
        scopesRoute: true,
        explicitChildNodes: true,
        child: builder(context, controller),
      ),
    ),
  );
}
