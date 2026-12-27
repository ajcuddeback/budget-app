import 'dart:async';

import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/admin/data/logs_repository.dart';
import 'package:budget_owl/features/admin/domain/logs.dart';
import 'package:budget_owl/features/admin/presentation/logs_screen.dart';
import 'package:budget_owl/features/admin/presentation/system_health_screen.dart' show healthBytes;
import 'package:budget_owl/features/household/presentation/section_card.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/write_failure.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart' show DateFormat, NumberFormat;
import 'package:material_ui/material_ui.dart';

/// Log settings (logs.md, UI): **Detail** — the app overall and each area, with its level and,
/// for Debug and Trace, how long; **Keep logs for** N days; **Storage**; and **Changes to
/// logging** — who changed these or downloaded the logs, kept a year by the server.
///
/// The writes are sent only when the last request reached the server, never queued, and the
/// server re-checks that the caller is the instance administrator on every one.
class LogSettingsScreen extends ConsumerWidget {
  const LogSettingsScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final snapshot = ref.watch(logSettingsProvider);
    return Screen(
      title: l.logs_settings_heading,
      leading: IconButton(
        tooltip: l.logs_phone_back,
        icon: const Icon(Icons.arrow_back),
        onPressed: () => context.go(logsPath),
      ),
      onRefresh: () => ref.read(logSettingsProvider.notifier).refresh(),
      body: notOnServer(snapshot)
          ? Gutter(child: NoticeBanner(text: l.logs_phone_notOnServer))
          : SnapshotView<LogSettings>(
              snapshot: snapshot,
              onRetry: () => unawaited(ref.read(logSettingsProvider.notifier).refresh()),
              builder: (context, settings, stale) => Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  if (stale != null) Gutter(child: stale),
                  const Gutter(child: OfflineNote()),
                  SectionCard(
                    title: l.logs_settings_detail_heading,
                    children: [
                      Hint(l.logs_settings_detail_lede),
                      for (final setting in settings.levels) ...[
                        const Divider(height: SpaceTokens.s6),
                        _LevelRow(
                          key: ValueKey('level-${setting.area}'),
                          setting: setting,
                          settings: settings,
                        ),
                      ],
                    ],
                  ),
                  _Retention(settings: settings),
                  _Storage(storage: settings.storage),
                  _Changes(changes: settings.changes),
                ],
              ),
            ),
    );
  }
}

/// "1 hour", "4 hours": a duration choice's words.
String hoursText(AppLocalizations l, int hours, String locale) => hours == 1
    ? l.duration_hour
    : l.duration_hours(NumberFormat.decimalPattern(locale).format(hours));

/// What a level is now: "Debug until 2:30 PM, then back to normal" while it lasts, else its name.
/// The time is the day's when it ends today, and carries its date when it ends on another.
String levelNowText(
  AppLocalizations l,
  LogLevelSetting setting, {
  required DateTime now,
  required String locale,
}) {
  final name = logLevelName(l, setting.level);
  final ends = setting.expiresAt;
  if (ends == null || !levelExpires(setting.level)) return name;
  final at = ends.toLocal();
  final today = now.toLocal();
  final sameDay = at.year == today.year && at.month == today.month && at.day == today.day;
  final time = sameDay
      ? DateFormat.jm(locale).format(at)
      : DateFormat.MMMd(locale).add_jm().format(at);
  return l.logs_settings_detail_until(name, time);
}

/// One area's level: what it is now, the choice of level, how long for Debug and Trace, Apply, and
/// Back to normal when it is not at its default.
class _LevelRow extends ConsumerStatefulWidget {
  const _LevelRow({required this.setting, required this.settings, super.key});

  final LogLevelSetting setting;
  final LogSettings settings;

  @override
  ConsumerState<_LevelRow> createState() => _LevelRowState();
}

class _LevelRowState extends ConsumerState<_LevelRow> {
  late String _level = widget.setting.level;
  late int _hours = widget.settings.defaultDebugDurationHours;

  /// A change is being made. Until then the row's own line says until when a level runs, and no
  /// "For how long" box sits beside it telling a different story (as on the web).
  bool _touched = false;
  bool _busy = false;
  String? _notice;
  String? _failure;

  @override
  void didUpdateWidget(_LevelRow old) {
    super.didUpdateWidget(old);
    // The server's copy changed (this row's write, another's, a refresh): show what it holds now.
    if (old.setting.level != widget.setting.level ||
        old.setting.expiresAt != widget.setting.expiresAt) {
      _level = widget.setting.level;
      _touched = false;
      _hours = widget.settings.defaultDebugDurationHours;
    }
    if (!widget.settings.debugDurationsHours.contains(_hours)) {
      _hours = widget.settings.defaultDebugDurationHours;
    }
  }

  Future<void> _run(Future<void> Function() write) async {
    setState(() {
      _busy = true;
      _notice = null;
      _failure = null;
    });
    try {
      await write();
      if (mounted) setState(() => _notice = context.l10n.logs_settings_detail_saved);
    } on AppError catch (error) {
      if (mounted) setState(() => _failure = writeFailureText(context, ref, error));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final setting = widget.setting;
    final writer = ref.read(logsWriterProvider);
    final area = logAreaName(l, setting.area);
    final now = ref.watch(clockProvider)();
    final changed = _touched && (_level != setting.level || levelExpires(_level));
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text(area, style: text.titleSmall),
        Text(
          levelNowText(l, setting, now: now, locale: context.localeName),
          style: text.bodySmall?.copyWith(color: c.muted),
        ),
        const SizedBox(height: SpaceTokens.s3),
        ChoiceField(
          label: l.logs_settings_detail_levelFor(area),
          // Info, Debug and Trace: never quieter than Info, which the server refuses.
          value: settableLogLevels.contains(_level) ? _level : null,
          choices: [
            for (final level in settableLogLevels)
              (value: level, label: logLevelName(l, level), ltr: false),
          ],
          onChanged: _busy
              ? null
              : (v) => setState(() {
                  _level = v ?? _level;
                  _touched = true;
                }),
        ),
        if (_touched && levelExpires(_level)) ...[
          const SizedBox(height: SpaceTokens.s3),
          ChoiceField(
            label: l.logs_settings_detail_duration,
            value: '$_hours',
            choices: [
              for (final h in widget.settings.debugDurationsHours)
                (value: '$h', label: hoursText(l, h, context.localeName), ltr: false),
            ],
            onChanged: _busy
                ? null
                : (v) => setState(() => _hours = int.tryParse(v ?? '') ?? _hours),
          ),
        ],
        // Apply only once there is something to apply (a new level, or a Debug or Trace to
        // start again), and Back to normal only away from the default: no row of dead buttons.
        if (changed || !setting.isNormal) ...[
          const SizedBox(height: SpaceTokens.s3),
          Wrap(
            spacing: SpaceTokens.s2,
            runSpacing: SpaceTokens.s2,
            children: [
              if (changed)
                FilledButton(
                  onPressed: _busy
                      ? null
                      : () => _run(
                          () => writer.setLevel(
                            setting.area,
                            _level,
                            durationHours: levelExpires(_level) ? _hours : null,
                          ),
                        ),
                  child: Text(l.logs_settings_detail_apply),
                ),
              if (!setting.isNormal)
                OutlinedButton(
                  onPressed: _busy ? null : () => _run(() => writer.backToNormal(setting)),
                  child: Text(l.logs_settings_detail_normal),
                ),
            ],
          ),
        ],
        if (_notice != null) ...[
          const SizedBox(height: SpaceTokens.s2),
          NoticeBanner(text: _notice!, success: true),
        ],
        if (_failure != null) ...[
          const SizedBox(height: SpaceTokens.s2),
          NoticeBanner(text: _failure!, icon: Icons.error_outline),
        ],
      ],
    );
  }
}

/// Keep logs for N days, with Save. Sent with the version the form was filled from; a `409` reads
/// the settings again, fills the form with the latest and says so.
class _Retention extends ConsumerStatefulWidget {
  const _Retention({required this.settings});

  final LogSettings settings;

  @override
  ConsumerState<_Retention> createState() => _RetentionState();
}

class _RetentionState extends ConsumerState<_Retention> {
  final _form = GlobalKey<FormState>();
  late final TextEditingController _days = TextEditingController(
    text: '${widget.settings.retentionDays}',
  );
  late int _version = widget.settings.version;
  bool _busy = false;
  String? _notice;
  String? _failure;

  @override
  void didUpdateWidget(_Retention old) {
    super.didUpdateWidget(old);
    // The server's copy moved on (a save here, a stale refusal, another tab): the form shows it.
    if (widget.settings.version != _version) {
      _version = widget.settings.version;
      _days.text = '${widget.settings.retentionDays}';
    }
  }

  @override
  void dispose() {
    _days.dispose();
    super.dispose();
  }

  String? _validate(String? value) {
    final s = widget.settings;
    final days = int.tryParse(value?.trim() ?? '');
    if (days == null || days < s.minRetentionDays || days > s.maxRetentionDays) {
      return context.l10n.logs_settings_retention_invalid(
        '${s.minRetentionDays}',
        '${s.maxRetentionDays}',
      );
    }
    return null;
  }

  Future<void> _save() async {
    final l = context.l10n;
    if (!(_form.currentState?.validate() ?? false)) return;
    final days = int.parse(_days.text.trim());
    setState(() {
      _busy = true;
      _notice = null;
      _failure = null;
    });
    try {
      final saved = await ref.read(logsWriterProvider).saveRetention(days, version: _version);
      if (mounted) {
        setState(() {
          _version = saved.version;
          _days.text = '${saved.retentionDays}';
          _notice = l.logs_settings_retention_saved('${saved.retentionDays}');
        });
      }
    } on AppError catch (error) {
      if (!mounted) return;
      setState(() {
        if (error.status == 409) {
          // Re-read by the writer: the latest is in the provider now, and in the form at once.
          final latest = ref.read(logSettingsProvider).data;
          if (latest != null) {
            _version = latest.version;
            _days.text = '${latest.retentionDays}';
          }
          _failure = l.logs_settings_retention_stale;
        } else {
          _failure = writeFailureText(context, ref, error);
        }
      });
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final s = widget.settings;
    return SectionCard(
      title: l.logs_settings_retention_heading,
      children: [
        Form(
          key: _form,
          child: TextFormField(
            controller: _days,
            keyboardType: TextInputType.number,
            inputFormatters: [
              FilteringTextInputFormatter.digitsOnly,
              LengthLimitingTextInputFormatter(3),
            ],
            decoration: InputDecoration(
              labelText: l.logs_settings_retention_label,
              helperText: l.logs_settings_retention_hint(
                '${s.minRetentionDays}',
                '${s.maxRetentionDays}',
              ),
              helperMaxLines: 3,
              errorMaxLines: 3,
            ),
            validator: _validate,
            onFieldSubmitted: (_) => _busy ? null : _save(),
          ),
        ),
        const SizedBox(height: SpaceTokens.s3),
        Align(
          alignment: AlignmentDirectional.centerStart,
          child: FilledButton(
            onPressed: _busy ? null : _save,
            child: Text(l.logs_settings_retention_save),
          ),
        ),
        if (_notice != null) ...[
          const SizedBox(height: SpaceTokens.s2),
          NoticeBanner(text: _notice!, success: true),
        ],
        if (_failure != null) ...[
          const SizedBox(height: SpaceTokens.s2),
          NoticeBanner(text: _failure!, icon: Icons.error_outline),
        ],
      ],
    );
  }
}

/// Entries, the oldest entry, space used, the cap, and events dropped only when there were any.
class _Storage extends StatelessWidget {
  const _Storage({required this.storage});

  final LogStorage storage;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final numbers = NumberFormat.decimalPattern(context.localeName);
    final oldest = storage.oldestAt;
    return SectionCard(
      title: l.logs_settings_storage_heading,
      children: [
        _Fact(l.logs_settings_storage_rows, numbers.format(storage.rows)),
        _Fact(
          l.logs_settings_storage_oldest,
          oldest == null
              ? l.logs_settings_storage_none
              : DateFormat.yMMMd(context.localeName).add_jm().format(oldest.toLocal()),
        ),
        _Fact(l.logs_settings_storage_bytes, healthBytes(context, storage.bytes)),
        _Fact(l.logs_settings_storage_maxRows, numbers.format(storage.maxRows)),
        if (storage.droppedSinceStart > 0)
          _Fact(l.logs_settings_storage_dropped, numbers.format(storage.droppedSinceStart)),
      ],
    );
  }
}

/// Who raised a level, changed how long logs are kept, or downloaded them; newest first. Kept by the
/// server for a year, apart from the log itself, so it is here whatever the settings above say.
class _Changes extends StatelessWidget {
  const _Changes({required this.changes});

  final List<LogChange> changes;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final when = DateFormat.MMMd(context.localeName).add_jm();
    return SectionCard(
      title: l.logs_changes_heading,
      children: [
        Hint(l.logs_changes_lede),
        if (changes.isEmpty)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s3),
            child: Text(
              l.logs_changes_empty,
              style: text.bodyMedium?.copyWith(color: context.colors.muted),
            ),
          ),
        for (final change in changes) ...[
          const Divider(height: SpaceTokens.s6),
          Text(logChangeText(l, change), style: text.bodyLarge),
          Text(
            l.logs_changes_by(logChangeWho(l, change), when.format(change.occurredAt.toLocal())),
            style: text.bodySmall?.copyWith(color: context.colors.muted),
          ),
        ],
      ],
    );
  }
}

class _Fact extends StatelessWidget {
  const _Fact(this.label, this.value);

  final String label;
  final String value;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    return Padding(
      padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s3),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(label, style: text.labelMedium?.copyWith(color: context.colors.muted)),
          Text(value, style: text.bodyLarge),
        ],
      ),
    );
  }
}
