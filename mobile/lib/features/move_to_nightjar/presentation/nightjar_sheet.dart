import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/shared/widgets/sheet.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart' as intl;
import 'package:material_ui/material_ui.dart';

/// **How to switch**: the four steps from Budget Owl to Nightjar Budget, in a sheet. The app links
/// to no user-guide page, so the steps are here; the guide's own page,
/// `userguide/features/move-to-the-nightjar-app.md`, ships with the 0.10.0 server. Obtainium cannot
/// update Budget Owl into Nightjar ("package ID does not match"), which is why this is needed.
Future<void> showNightjarSheet(BuildContext context) => showBoSheet<void>(
  // Over the bottom navigation and the add button, as the ledger's sheets are.
  Navigator.of(context, rootNavigator: true).context,
  label: context.l10n.nightjar_sheetTitle,
  initialHeight: 0.7,
  builder: (context, controller) => NightjarSteps(controller: controller),
);

/// The steps themselves. Steps 1 and 4 say how *this* phone gets and removes apps from outside the
/// store: Obtainium on Android, the person who runs the server on an iPhone
/// (use-budget-owl-on-your-phone.md).
class NightjarSteps extends ConsumerWidget {
  const NightjarSteps({this.controller, super.key});

  final ScrollController? controller;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final server = ref.watch(currentServerProvider);
    final ios = ref.watch(targetPlatformProvider) == TargetPlatform.iOS;
    final steps = [
      if (ios) l.nightjar_stepInstallIos else l.nightjar_stepInstallAndroid,
      if (server == null) l.nightjar_stepSignInHere else l.nightjar_stepSignIn(server.display),
      // Signing out revokes this phone's token and cancels its card reminders, which uninstalling
      // alone would leave booked on iOS until they fire.
      l.nightjar_stepSignOut,
      if (ios) l.nightjar_stepRemoveIos else l.nightjar_stepRemoveAndroid,
    ];
    final number = intl.NumberFormat.decimalPattern(context.localeName);
    return ListView(
      controller: controller,
      padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
      children: [
        Semantics(header: true, child: Text(l.nightjar_sheetTitle, style: text.titleLarge)),
        const SizedBox(height: SpaceTokens.s2),
        Text(l.nightjar_sheetLede, style: text.bodyMedium?.copyWith(color: c.ink2)),
        const SizedBox(height: SpaceTokens.s4),
        for (final (i, step) in steps.indexed)
          Padding(
            padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s3),
            child: MergeSemantics(
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    l.home_welcome_step(number.format(i + 1)),
                    style: text.labelMedium?.copyWith(color: c.ink3),
                  ),
                  const SizedBox(width: SpaceTokens.s3),
                  Expanded(child: Text(step, style: text.bodyLarge)),
                ],
              ),
            ),
          ),
        const SizedBox(height: SpaceTokens.s1),
        Text(l.nightjar_fresh, style: text.bodySmall?.copyWith(color: c.ink3)),
        const SizedBox(height: SpaceTokens.s4),
        Align(
          alignment: AlignmentDirectional.centerEnd,
          child: FilledButton(
            onPressed: () => Navigator.of(context).pop(),
            child: Text(l.common_close),
          ),
        ),
      ],
    );
  }
}
