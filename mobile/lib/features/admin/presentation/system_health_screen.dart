import 'dart:async';

import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/admin/data/admin_repository.dart';
import 'package:budget_owl/features/admin/domain/system_health.dart';
import 'package:budget_owl/features/household/presentation/section_card.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart' show DateFormat, NumberFormat;
import 'package:material_ui/material_ui.dart';

/// Admin → System health (system-health.md, ADR-0070): is this server alright.
///
/// **Read-only.** Nothing on it changes anything; pulling down reads it again. Reached only from
/// Admin, which only the instance administrator is offered, and the router sends anybody else who
/// opens `/more/admin/health` back to More — courtesies both: the server answers everybody else
/// `403 not-instance-admin`, and this screen shows that refusal translated.
///
/// The cues are the server's, so the phone and the web point at the same things; this only words
/// them. Times are absolute ("Aug 20, 2026, 7:00 AM"), never "3 hours ago", so the screen means
/// the same when it is read from the cache offline.
class SystemHealthScreen extends ConsumerWidget {
  const SystemHealthScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final health = ref.watch(systemHealthProvider);
    return Screen(
      title: l.health_title,
      leading: IconButton(
        tooltip: l.health_back,
        icon: const Icon(Icons.arrow_back),
        onPressed: () => context.go('/more/admin'),
      ),
      onRefresh: () => ref.read(systemHealthProvider.notifier).refresh(),
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(l.health_lede),
          SnapshotView(
            snapshot: health,
            onRetry: () => unawaited(ref.read(systemHealthProvider.notifier).refresh()),
            builder: (context, h, stale) => Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                if (stale != null) Gutter(child: stale),
                Gutter(child: _Cues(health: h)),
                _Server(health: h),
                _Backups(health: h),
                _Database(health: h),
                _Jobs(health: h),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

String _dateTime(BuildContext context, DateTime at) =>
    DateFormat.yMMMd(context.localeName).add_jm().format(at.toLocal());

String _count(BuildContext context, int n) =>
    NumberFormat.decimalPattern(context.localeName).format(n);

/// "18.9 MB": decimal units, as disks are sold; one decimal place above a kilobyte.
String healthBytes(BuildContext context, int bytes) {
  final l = context.l10n;
  if (bytes < 1000) return l.health_bytes(_count(context, bytes));
  final units = [l.health_kilobytes, l.health_megabytes, l.health_gigabytes, l.health_terabytes];
  var value = bytes / 1000;
  var unit = 0;
  while (value >= 1000 && unit < units.length - 1) {
    value /= 1000;
    unit++;
  }
  final number = NumberFormat('#,##0.#', context.localeName).format(value);
  return units[unit](number);
}

/// "2 days": the largest whole unit, rounded down.
String healthSpan(AppLocalizations l, int totalSeconds, String localeName) {
  final seconds = totalSeconds < 0 ? 0 : totalSeconds;
  String n(int v) => NumberFormat.decimalPattern(localeName).format(v);
  if (seconds >= 86400) {
    final d = seconds ~/ 86400;
    return d == 1 ? l.health_spanDay : l.health_spanDays(n(d));
  }
  if (seconds >= 3600) {
    final h = seconds ~/ 3600;
    return h == 1 ? l.health_spanHour : l.health_spanHours(n(h));
  }
  if (seconds >= 60) {
    final m = seconds ~/ 60;
    return m == 1 ? l.health_spanMinute : l.health_spanMinutes(n(m));
  }
  return l.health_spanSeconds(n(seconds));
}

/// A label over its value, and a muted line under it: the console's facts.
class _Fact extends StatelessWidget {
  const _Fact(this.label, this.value, {this.subs = const []});

  final String label;
  final String value;
  final List<String> subs;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    return Padding(
      padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s3),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(label, style: text.labelMedium?.copyWith(color: c.muted)),
          Text(value, style: text.bodyLarge),
          for (final sub in subs) Text(sub, style: text.bodySmall?.copyWith(color: c.muted)),
        ],
      ),
    );
  }
}

/// A name and its figure on one line; the name wraps, the figure never moves under it.
class _FigureRow extends StatelessWidget {
  const _FigureRow(this.label, this.trailing);

  final String label;
  final Widget trailing;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
    child: Row(
      children: [
        Expanded(child: Text(label, style: Theme.of(context).textTheme.titleSmall)),
        const SizedBox(width: SpaceTokens.s3),
        trailing,
      ],
    ),
  );
}

class _Cues extends StatelessWidget {
  const _Cues({required this.health});

  final SystemHealth health;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    if (health.warnings.isEmpty) {
      return NoticeBanner(text: l.health_allWell, success: true);
    }
    final lines = [
      l.health_cuesTitle,
      for (final w in health.warnings)
        '• ${warningText(l, w, health, span: (s) => healthSpan(l, s, context.localeName), dateTime: (at) => _dateTime(context, at))}',
    ];
    return NoticeBanner(text: lines.join('\n'));
  }
}

class _Server extends StatelessWidget {
  const _Server({required this.health});

  final SystemHealth health;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final schema = health.schema;
    final applied = schema?.appliedAt;
    return SectionCard(
      title: l.health_serverHeading,
      children: [
        Text(
          l.health_checkedAt(_dateTime(context, health.checkedAt)),
          style: Theme.of(context).textTheme.bodySmall?.copyWith(color: context.colors.muted),
        ),
        const SizedBox(height: SpaceTokens.s3),
        _Fact(l.health_version, health.version),
        _Fact(
          l.health_upFor,
          healthSpan(l, health.uptimeSeconds, context.localeName),
          subs: [l.health_since(_dateTime(context, health.startedAt))],
        ),
        _Fact(
          l.health_timeZone,
          health.timeZone,
          subs: [if (!health.timeZoneChosen) l.health_timeZoneNotChosen],
        ),
        // Where the connections key came from, never the key; a source this app does not know,
        // or none from an older server, says nothing rather than something wrong.
        if (switch (health.connectionsKeySource) {
              'MANAGED' => l.health_connectionsKey_MANAGED,
              'ENVIRONMENT' => l.health_connectionsKey_ENVIRONMENT,
              'UNAVAILABLE' => l.health_connectionsKey_UNAVAILABLE,
              _ => null,
            }
            case final source?)
          _Fact(
            l.health_connectionsKey,
            source,
            subs: [
              for (final code in health.connectionsKeyWarnings)
                ?switch (code) {
                  'STORED_UNREADABLE' => l.bank_keyWarning_STORED_UNREADABLE,
                  'FILE_UNUSED' => l.bank_keyWarning_FILE_UNUSED,
                  _ => null,
                },
            ],
          ),
        if (schema == null)
          _Fact(l.health_schema, l.health_notRecorded)
        else
          _Fact(
            l.health_schema,
            l.health_schemaVersion(schema.version),
            subs: [
              schema.description,
              if (applied != null) l.health_schemaApplied(_dateTime(context, applied)),
            ],
          ),
      ],
    );
  }
}

class _Backups extends StatelessWidget {
  const _Backups({required this.health});

  final SystemHealth health;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final b = health.backup;
    final text = Theme.of(context).textTheme;
    String disk(HealthDisk? d) => d == null
        ? l.health_diskUnknown
        : l.health_diskFree(healthBytes(context, d.freeBytes), healthBytes(context, d.totalBytes));
    List<String> percent(HealthDisk? d) => [
      if (d != null) l.health_diskPercent('${d.freePercent}'),
    ];
    return SectionCard(
      title: l.health_backupHeading,
      children: [
        if (b.lastFailure case final failed?) ...[
          _Fact(
            l.health_lastAttempt,
            l.health_lastAttemptFailed(_dateTime(context, failed.failedAt)),
            subs: [failureReason(l, failed.reason)],
          ),
          const Divider(),
          const SizedBox(height: SpaceTokens.s2),
        ],
        if (b.recorded) ...[
          _Fact(l.health_backupFinished, _dateTime(context, b.finishedAt!)),
          _Fact(l.health_backupSize, healthBytes(context, b.sizeBytes ?? 0)),
          _Fact(l.health_backupEncrypted, b.encrypted ?? false ? l.health_yes : l.health_no),
          if (b.label != null) _Fact(l.health_backupLabel, b.label!),
          const Divider(),
          const SizedBox(height: SpaceTokens.s2),
          Semantics(header: true, child: Text(l.health_diskHeading, style: text.titleSmall)),
          Hint(l.health_diskNote),
          const SizedBox(height: SpaceTokens.s3),
          _Fact(l.health_databaseDisk, disk(b.databaseDisk), subs: percent(b.databaseDisk)),
          _Fact(l.health_backupDisk, disk(b.backupDisk), subs: percent(b.backupDisk)),
        ] else if (b.none) ...[
          Text(l.health_noBackupRecord, style: text.titleSmall),
          Hint(l.health_noBackupHint),
          Hint(l.health_diskNotVisible),
        ] else
          Text(l.health_backupUnreadable, style: text.bodyMedium),
      ],
    );
  }
}

class _Database extends StatelessWidget {
  const _Database({required this.health});

  final SystemHealth health;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final db = health.database;
    final text = Theme.of(context).textTheme;
    final figure = text.bodyMedium?.copyWith(
      fontWeight: FontWeight.w600,
      fontFeatures: const [FontFeature.tabularFigures()],
    );
    return SectionCard(
      title: l.health_databaseHeading,
      children: [
        _Fact(l.health_databaseSize, healthBytes(context, db.sizeBytes)),
        if (db.postgresVersion != null) _Fact(l.health_postgres, db.postgresVersion!),
        const Divider(),
        const SizedBox(height: SpaceTokens.s2),
        Semantics(header: true, child: Text(l.health_largestTables, style: text.titleSmall)),
        for (final (i, t) in db.largestTables.indexed) ...[
          if (i > 0) const Divider(),
          // A table's name is the schema's own word, read left to right in every language.
          _FigureRow(t.name, Text(healthBytes(context, t.sizeBytes), style: figure)),
        ],
        const Divider(),
        const SizedBox(height: SpaceTokens.s2),
        Semantics(header: true, child: Text(l.health_rowsHeading, style: text.titleSmall)),
        for (final (i, c) in db.rowCounts.indexed) ...[
          if (i > 0) const Divider(),
          _FigureRow(rowCountLabel(l, c.table), Text(_count(context, c.rows), style: figure)),
        ],
      ],
    );
  }
}

class _Jobs extends StatelessWidget {
  const _Jobs({required this.health});

  final SystemHealth health;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    return SectionCard(
      title: l.health_jobsHeading,
      children: [
        Hint(l.health_jobsNote),
        const SizedBox(height: SpaceTokens.s2),
        for (final (i, job) in health.jobs.indexed) ...[
          if (i > 0) const Divider(),
          Padding(
            padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(jobName(l, job.key), style: text.titleSmall),
                      Text(
                        l.health_every(healthSpan(l, job.everySeconds, context.localeName)),
                        style: text.bodySmall?.copyWith(color: c.muted),
                      ),
                      if (job.lastFinishedAt != null)
                        Text(
                          l.health_lastRun(_dateTime(context, job.lastFinishedAt!)),
                          style: text.bodySmall?.copyWith(color: c.muted),
                        ),
                    ],
                  ),
                ),
                const SizedBox(width: SpaceTokens.s3),
                // A failed run is the accent-edged tag, as the administrator's row is: the palette
                // has no red to lean on.
                Tag(jobResult(l, job), strong: job.bad),
              ],
            ),
          ),
        ],
      ],
    );
  }
}
