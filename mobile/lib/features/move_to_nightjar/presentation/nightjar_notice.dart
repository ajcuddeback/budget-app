import 'dart:async';

import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/move_to_nightjar/data/nightjar_notice.dart';
import 'package:budget_owl/features/move_to_nightjar/presentation/nightjar_sheet.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// Home's "Budget Owl is now Nightjar Budget" notice (mobile-app.md, "Moving to Nightjar"), shown
/// only once the server reports 0.10.0 or later ([nightjarNoticeShownProvider]). Calm, never a
/// dialog: **How to switch** opens the three steps, **Not now** hides it on this phone for a week,
/// and then it comes back, because this app gets no more updates.
class NightjarNotice extends ConsumerWidget {
  const NightjarNotice({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    if (!ref.watch(nightjarNoticeShownProvider)) return const SizedBox.shrink();
    final l = context.l10n;
    return Gutter(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          NoticeBanner(title: l.nightjar_noticeTitle, text: l.nightjar_noticeBody),
          const SizedBox(height: SpaceTokens.s1),
          Wrap(
            alignment: WrapAlignment.end,
            children: [
              TextButton(
                onPressed: () => unawaited(showNightjarSheet(context)),
                child: Text(l.nightjar_howToSwitch),
              ),
              TextButton(
                onPressed: () =>
                    unawaited(ref.read(nightjarNoticePutOffProvider.notifier).putOff()),
                child: Text(l.nightjar_notNow),
              ),
            ],
          ),
        ],
      ),
    );
  }
}
