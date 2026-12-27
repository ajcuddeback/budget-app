import 'dart:async';

import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/admin/data/logs_repository.dart';
import 'package:budget_owl/features/admin/domain/logs.dart';
import 'package:budget_owl/features/admin/presentation/logs_screen.dart';
import 'package:budget_owl/features/household/presentation/section_card.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart' show DateFormat;
import 'package:material_ui/material_ui.dart';

/// One log entry in full (`GET /api/admin/logs/{id}`): the message, the exception summary when
/// there is one, the facts, and "Show everything from this request".
///
/// Everything the server logged is **plain [Text]**: untrusted, never interpreted. An id the
/// server no longer keeps (cleaned up by retention, or never there) answers `404` and the screen
/// says so.
class LogEntryScreen extends ConsumerWidget {
  const LogEntryScreen({required this.id, super.key});

  final String id;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final snapshot = ref.watch(logEntryProvider(id));
    return Screen(
      title: l.logs_entry_heading,
      leading: IconButton(
        tooltip: l.logs_phone_back,
        icon: const Icon(Icons.arrow_back),
        onPressed: () => context.go(logsPath),
      ),
      onRefresh: () => ref.read(logEntryProvider(id).notifier).refresh(),
      body: notOnServer(snapshot)
          ? Gutter(child: NoticeBanner(text: l.logs_phone_entryGone))
          : SnapshotView<LogEntry>(
              snapshot: snapshot,
              onRetry: () => unawaited(ref.read(logEntryProvider(id).notifier).refresh()),
              builder: (context, entry, stale) => Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  if (stale != null) Gutter(child: stale),
                  _Body(entry: entry),
                ],
              ),
            ),
    );
  }
}

class _Body extends ConsumerWidget {
  const _Body({required this.entry});

  final LogEntry entry;

  void _showRequest(BuildContext context, WidgetRef ref, String correlationId) {
    ref.read(logQueryProvider.notifier).showRequest(correlationId);
    context.go(logsPath);
  }

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final correlationId = entry.correlationId;
    final exception = entry.exception;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        SectionCard(
          title: l.logs_entry_message,
          // Untrusted: plain text, as the server stored it after redaction.
          children: [Text(entry.message, style: text.bodyMedium)],
        ),
        if (exception != null && exception.isNotEmpty)
          SectionCard(
            title: l.logs_entry_exception,
            // A stack summary is code: left to right in every language.
            children: [Text(exception, style: text.bodySmall, textDirection: TextDirection.ltr)],
          ),
        Gutter(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              _Fact(
                l.logs_entry_time,
                DateFormat.yMMMd(context.localeName).add_jms().format(entry.loggedAt.toLocal()),
              ),
              _Fact(l.logs_entry_level, logLevelName(l, entry.level)),
              _Fact(l.logs_entry_area, logAreaName(l, entry.area)),
              // A logger's and a thread's names are code identifiers: left to right everywhere.
              _Fact(l.logs_entry_logger, entry.logger, ltr: true),
              _Fact(l.logs_entry_thread, entry.thread, ltr: true),
              _Fact(
                l.logs_entry_correlationId,
                correlationId ?? l.logs_entry_noCorrelationId,
                ltr: correlationId != null,
              ),
              if (correlationId != null && isCorrelationId(correlationId)) ...[
                const SizedBox(height: SpaceTokens.s2),
                Align(
                  alignment: AlignmentDirectional.centerStart,
                  child: FilledButton(
                    onPressed: () => _showRequest(context, ref, correlationId),
                    child: Text(l.logs_entry_showRequest),
                  ),
                ),
              ],
            ],
          ),
        ),
      ],
    );
  }
}

/// A label over its value: the entry's facts.
class _Fact extends StatelessWidget {
  const _Fact(this.label, this.value, {this.ltr = false});

  final String label;
  final String value;
  final bool ltr;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    return Padding(
      padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s3),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(label, style: text.labelMedium?.copyWith(color: context.colors.muted)),
          Text(value, style: text.bodyLarge, textDirection: ltr ? TextDirection.ltr : null),
        ],
      ),
    );
  }
}
