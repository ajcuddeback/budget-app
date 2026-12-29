import 'dart:async';

import 'package:budget_owl/core/config/app_version.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/whats_new/data/whats_new_dismissed.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// Home's one-line "Updated to 0.5.1 · See what's new", until it is dismissed on this phone.
///
/// It names this app's own version, so it needs no request: a phone that has just been updated says
/// so, and nothing is shown until the stored choice has been read.
class WhatsNewNotice extends ConsumerWidget {
  const WhatsNewNotice({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final dismissed = ref.watch(whatsNewDismissedProvider);
    final version = ref.watch(appVersionProvider);
    if (!dismissed.loaded || dismissed.version == version) return const SizedBox.shrink();
    final l = context.l10n;
    return Gutter(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          NoticeBanner(text: l.whatsNew_notice(version)),
          const SizedBox(height: SpaceTokens.s1),
          Wrap(
            alignment: WrapAlignment.end,
            children: [
              TextButton(
                onPressed: () {
                  unawaited(ref.read(whatsNewDismissedProvider.notifier).dismiss());
                  context.go('/more/whats-new');
                },
                child: Text(l.whatsNew_seeIt),
              ),
              TextButton(
                onPressed: () => unawaited(ref.read(whatsNewDismissedProvider.notifier).dismiss()),
                child: Text(l.common_dismiss),
              ),
            ],
          ),
        ],
      ),
    );
  }
}
