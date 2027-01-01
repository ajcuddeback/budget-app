import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart' show DateFormat, NumberFormat;
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/theme/app_theme.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/admin/data/logs_repository.dart';
import 'package:nightjar/features/admin/domain/logs.dart';
import 'package:nightjar/features/household/presentation/section_card.dart';
import 'package:nightjar/features/insights/data/csv_export.dart' show ShareOutcome;
import 'package:nightjar/shared/widgets/field_counter.dart';
import 'package:nightjar/shared/widgets/screen.dart';
import 'package:nightjar/shared/widgets/status.dart';

/// Where the list lives; its entry and settings screens are children of it.
const String logsPath = '/more/admin/logs';

/// Admin → Logs (logs.md, ADR-0090): what the server did, newest first, 50 a page.
///
/// Reached only from Admin, which only the instance administrator is offered, and the router sends
/// anybody else who opens `/more/admin/logs` back to More — courtesies both: the server answers
/// everybody else `403 not-instance-admin`. A server a release behind has no such route and
/// answers `404`: the screen says so rather than showing an error.
///
/// **Log text is untrusted.** Every message, logger and thread is drawn as plain [Text]: never
/// parsed, linked or styled by what it says.
class LogsScreen extends ConsumerStatefulWidget {
  const LogsScreen({super.key});

  @override
  ConsumerState<LogsScreen> createState() => _LogsScreenState();
}

class _LogsScreenState extends ConsumerState<LogsScreen> {
  Future<void> _openFilters(LogQuery current) async {
    final next = await showModalBottomSheet<LogQuery>(
      useRootNavigator: true,
      context: context,
      isScrollControlled: true,
      builder: (_) => _FilterSheet(query: current),
    );
    if (next != null) ref.read(logQueryProvider.notifier).apply(next);
  }

  Future<void> _refresh() async {
    ref.read(logQueryProvider.notifier).reanchor();
    await ref.read(logsPageProvider(ref.read(logQueryProvider)).notifier).refresh();
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final query = ref.watch(logQueryProvider);
    final snapshot = ref.watch(logsPageProvider(query));
    return Screen(
      title: l.logs_title,
      leading: IconButton(
        tooltip: l.logs_back,
        icon: const Icon(Icons.arrow_back),
        onPressed: () => context.go('/more/admin'),
      ),
      onRefresh: _refresh,
      actions: [
        IconButton(
          tooltip: l.logs_filters_heading,
          icon: Icon(query.filtered ? Icons.filter_alt : Icons.filter_alt_outlined),
          onPressed: () => _openFilters(query),
        ),
        TextButton(
          onPressed: () => showLogDownloadSheet(context, query),
          child: Text(l.logs_download_heading),
        ),
        TextButton(
          onPressed: () => context.go('$logsPath/settings'),
          child: Text(l.logs_settings_heading),
        ),
      ],
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(l.logs_lede),
          if (notOnServer(snapshot))
            Gutter(child: NoticeBanner(text: l.logs_phone_notOnServer))
          else ...[
            _ActiveFilters(query: query),
            _Entries(query: query, snapshot: snapshot),
          ],
        ],
      ),
    );
  }
}

/// A server a release behind: it has no logs routes and answers `404`, with nothing to show.
bool notOnServer<T>(Snapshot<T> snapshot) =>
    snapshot.data == null && !snapshot.loading && snapshot.error?.status == 404;

/// What the list is filtered by, a tag each, and the one-request chip with its Clear.
class _ActiveFilters extends ConsumerWidget {
  const _ActiveFilters({required this.query});

  final LogQuery query;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final search = query.search?.trim() ?? '';
    return Padding(
      padding: const EdgeInsetsDirectional.symmetric(
        horizontal: SpaceTokens.s4,
        vertical: SpaceTokens.s1,
      ),
      child: Wrap(
        spacing: SpaceTokens.s2,
        runSpacing: SpaceTokens.s2,
        crossAxisAlignment: WrapCrossAlignment.center,
        children: [
          Tag(logWindowName(l, query.window)),
          if (query.level != null) Tag(logLevelFilterName(l, query.level)),
          if (query.area != null) Tag(logAreaName(l, query.area!)),
          // The search as typed, isolated so its own direction cannot reorder the tags around it.
          if (search.isNotEmpty) Tag(isolated(search)),
          if (query.correlationId != null) Tag(l.logs_filters_oneRequest, strong: true),
          if (query.correlationId != null)
            TextButton(
              onPressed: () => ref.read(logQueryProvider.notifier).clearRequest(),
              child: Text(l.logs_filters_clear),
            ),
        ],
      ),
    );
  }
}

class _Entries extends ConsumerWidget {
  const _Entries({required this.query, required this.snapshot});

  final LogQuery query;
  final Snapshot<LogPage> snapshot;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    void retry() => unawaited(ref.read(logsPageProvider(query).notifier).refresh());
    if (snapshot.data == null && !snapshot.loading && snapshot.error != null) {
      return _LoadFailed(error: snapshot.error!, onRetry: retry);
    }
    return SnapshotView<LogPage>(
      snapshot: snapshot,
      onRetry: retry,
      builder: (context, page, stale) {
        final numbers = NumberFormat.decimalPattern(context.localeName);
        return Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            if (stale != null) Gutter(child: stale),
            SectionCard(
              title: l.logs_list_heading,
              children: [
                if (page.content.isEmpty)
                  Text(l.logs_list_empty, style: Theme.of(context).textTheme.bodyMedium)
                else ...[
                  Hint(l.logs_list_count(numbers.format(page.totalElements))),
                  const SizedBox(height: SpaceTokens.s2),
                  for (final (i, entry) in page.content.indexed) ...[
                    if (i > 0) const Divider(height: 1),
                    _EntryRow(
                      entry: entry,
                      onTap: () => context.go('$logsPath/entry/${Uri.encodeComponent(entry.id)}'),
                    ),
                  ],
                ],
              ],
            ),
            if (page.hasNewer || page.hasOlder) _Pager(page: page),
          ],
        );
      },
    );
  }
}

/// The list's failed state: its own sentence, the server's reference when it gave one, and Try
/// again.
class _LoadFailed extends StatelessWidget {
  const _LoadFailed({required this.error, required this.onRetry});

  final AppError error;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = error.isConnectivity
        ? l.error_network
        : error.status == 403
        ? context.errorMessage(error)
        : l.logs_list_loadFailed;
    return Padding(
      padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          NoticeBanner(text: text, icon: Icons.error_outline),
          if (error.correlationId != null) Hint(l.error_reference(error.correlationId!)),
          const SizedBox(height: SpaceTokens.s3),
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: OutlinedButton(onPressed: onRetry, child: Text(l.logs_list_retry)),
          ),
        ],
      ),
    );
  }
}

/// "Dec 27, 9:00:05 AM": the seconds matter in a log, and an absolute time reads the same later.
String logTime(BuildContext context, DateTime at) =>
    DateFormat.MMMd(context.localeName).add_jms().format(at.toLocal());

/// One line of the log: its time, a level tag, the area, and the message on one line.
class _EntryRow extends StatelessWidget {
  const _EntryRow({required this.entry, required this.onTap});

  final LogEntry entry;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    return InkWell(
      onTap: onTap,
      child: ConstrainedBox(
        constraints: const BoxConstraints(minHeight: 48),
        child: Padding(
          padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Wrap(
                spacing: SpaceTokens.s2,
                runSpacing: SpaceTokens.s1,
                crossAxisAlignment: WrapCrossAlignment.center,
                children: [
                  Tag(logLevelName(l, entry.level), strong: isSevere(entry.level)),
                  Text(logAreaName(l, entry.area), style: text.labelMedium),
                  Text(
                    logTime(context, entry.loggedAt),
                    style: text.bodySmall?.copyWith(color: c.ink2),
                  ),
                ],
              ),
              const SizedBox(height: SpaceTokens.s1),
              // Untrusted: plain text, one line, never interpreted.
              Text(
                entry.message,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: text.bodyMedium,
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// Newer and Older, as the web pages: the same window, page by page.
class _Pager extends ConsumerWidget {
  const _Pager({required this.page});

  final LogPage page;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final numbers = NumberFormat.decimalPattern(context.localeName);
    final notifier = ref.read(logQueryProvider.notifier);
    return Gutter(
      child: Wrap(
        alignment: WrapAlignment.spaceBetween,
        crossAxisAlignment: WrapCrossAlignment.center,
        spacing: SpaceTokens.s2,
        runSpacing: SpaceTokens.s2,
        children: [
          OutlinedButton(
            onPressed: page.hasNewer ? () => notifier.page(page.page - 1) : null,
            child: Text(l.logs_list_newer),
          ),
          Text(
            l.logs_phone_pageOf(numbers.format(page.page + 1), numbers.format(page.totalPages)),
            style: Theme.of(context).textTheme.bodySmall?.copyWith(color: context.colors.ink2),
          ),
          OutlinedButton(
            onPressed: page.hasOlder ? () => notifier.page(page.page + 1) : null,
            child: Text(l.logs_list_older),
          ),
        ],
      ),
    );
  }
}

/// The filters, in a sheet: Time, Level, Area and Search. Returns the new query, or null when
/// dismissed. The one-request filter is kept as it was: the chip clears it.
class _FilterSheet extends StatefulWidget {
  const _FilterSheet({required this.query});

  final LogQuery query;

  @override
  State<_FilterSheet> createState() => _FilterSheetState();
}

class _FilterSheetState extends State<_FilterSheet> {
  static const String _all = 'ALL';

  late LogWindow _window = widget.query.window;
  late String _level = widget.query.level ?? _all;
  late String _area = widget.query.area ?? _all;
  late final TextEditingController _search = TextEditingController(text: widget.query.search);

  @override
  void dispose() {
    _search.dispose();
    super.dispose();
  }

  void _apply() {
    final search = _search.text.trim();
    Navigator.of(context).pop(
      widget.query.copyWith(
        window: _window,
        level: () => _level == _all ? null : _level,
        area: () => _area == _all ? null : _area,
        search: () => search.isEmpty ? null : search,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    return SafeArea(
      child: Padding(
        padding: EdgeInsetsDirectional.only(bottom: MediaQuery.viewInsetsOf(context).bottom),
        child: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Gutter(
                child: Semantics(
                  header: true,
                  child: Text(
                    l.logs_filters_heading,
                    style: Theme.of(context).textTheme.titleLarge,
                  ),
                ),
              ),
              Gutter(
                child: ChoiceField(
                  label: l.logs_filters_time,
                  value: _window.key,
                  choices: [
                    for (final w in LogWindow.values)
                      (value: w.key, label: logWindowName(l, w), ltr: false),
                  ],
                  onChanged: (v) => setState(
                    () => _window = LogWindow.values.firstWhere(
                      (w) => w.key == v,
                      orElse: () => LogWindow.fortnight,
                    ),
                  ),
                ),
              ),
              Gutter(
                child: ChoiceField(
                  label: l.logs_filters_level,
                  value: _level,
                  choices: [
                    (value: _all, label: l.logs_filters_level_ALL, ltr: false),
                    for (final level in logFilterLevels)
                      (value: level, label: logLevelFilterName(l, level), ltr: false),
                  ],
                  onChanged: (v) => setState(() => _level = v ?? _all),
                ),
              ),
              Gutter(
                child: ChoiceField(
                  label: l.logs_filters_area,
                  value: _area,
                  choices: [
                    (value: _all, label: l.logs_filters_area_ALL, ltr: false),
                    for (final area in logFilterAreas)
                      (value: area, label: logAreaName(l, area), ltr: false),
                  ],
                  onChanged: (v) => setState(() => _area = v ?? _all),
                ),
              ),
              Gutter(
                child: TextField(
                  controller: _search,
                  maxLength: logSearchMaxLength,
                  buildCounter: nearLimitCounter,
                  autocorrect: false,
                  enableSuggestions: false,
                  textInputAction: TextInputAction.search,
                  decoration: InputDecoration(
                    labelText: l.logs_filters_search,
                    hintText: l.logs_filters_searchHint,
                    prefixIcon: const Icon(Icons.search),
                  ),
                  onSubmitted: (_) => _apply(),
                ),
              ),
              Gutter(
                child: Wrap(
                  alignment: WrapAlignment.end,
                  spacing: SpaceTokens.s2,
                  runSpacing: SpaceTokens.s2,
                  children: [
                    TextButton(
                      onPressed: () => Navigator.of(context).pop(),
                      child: Text(l.common_cancel),
                    ),
                    FilledButton(onPressed: _apply, child: Text(l.logs_settings_detail_apply)),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// Download: Text file or JSON file of what the filters show, through the share sheet.
Future<void> showLogDownloadSheet(BuildContext context, LogQuery query) =>
    showModalBottomSheet<void>(
      useRootNavigator: true,
      context: context,
      isScrollControlled: true,
      builder: (_) => _DownloadSheet(query: query),
    );

class _DownloadSheet extends ConsumerStatefulWidget {
  const _DownloadSheet({required this.query});

  final LogQuery query;

  @override
  ConsumerState<_DownloadSheet> createState() => _DownloadSheetState();
}

class _DownloadSheetState extends ConsumerState<_DownloadSheet> {
  LogExportFormat? _busy;
  String? _notice;
  String? _failure;

  Future<void> _download(LogExportFormat format) async {
    final l = context.l10n;
    final box = context.findRenderObject() as RenderBox?;
    final origin = box == null ? null : box.localToGlobal(Offset.zero) & box.size;
    setState(() {
      _busy = format;
      _notice = null;
      _failure = null;
    });
    try {
      final result = await ref
          .read(logExporterProvider)
          .export(widget.query, format, origin: origin);
      if (!mounted) return;
      setState(() {
        if (result.outcome == ShareOutcome.unavailable) {
          _failure = l.insights_shareFailed;
        } else if (result.truncated) {
          _notice = l.logs_download_truncated;
        }
      });
    } on AppError catch (error) {
      if (mounted) {
        setState(
          () => _failure = error.isConnectivity
              ? l.error_network
              // Another download still running on the server: one at a time per instance.
              : error.status == 409
              ? l.logs_download_busy
              : l.logs_download_failed,
        );
      }
    } on Object {
      // A file that could not be written, or a sheet that could not open: nothing was shared.
      if (mounted) setState(() => _failure = l.logs_download_failed);
    } finally {
      if (mounted) setState(() => _busy = null);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final busy = _busy != null;
    Widget button(LogExportFormat format, String label) => OutlinedButton.icon(
      onPressed: busy ? null : () => _download(format),
      icon: _busy == format
          ? Semantics(
              label: l.common_loading,
              child: const SizedBox.square(
                dimension: SpaceTokens.s4,
                child: CircularProgressIndicator(strokeWidth: 2),
              ),
            )
          : const Icon(Icons.ios_share),
      label: Text(label),
    );
    return SafeArea(
      child: SingleChildScrollView(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Gutter(
              child: Semantics(
                header: true,
                child: Text(l.logs_download_heading, style: Theme.of(context).textTheme.titleLarge),
              ),
            ),
            Gutter(child: Hint(l.logs_download_hint)),
            Gutter(child: Hint(l.logs_download_privacy)),
            Gutter(
              child: Wrap(
                spacing: SpaceTokens.s2,
                runSpacing: SpaceTokens.s2,
                children: [
                  button(LogExportFormat.text, l.logs_download_text),
                  button(LogExportFormat.json, l.logs_download_json),
                ],
              ),
            ),
            if (_notice != null) Gutter(child: NoticeBanner(text: _notice!)),
            if (_failure != null)
              Gutter(
                child: NoticeBanner(text: _failure!, icon: Icons.error_outline),
              ),
            const SizedBox(height: SpaceTokens.s4),
          ],
        ),
      ),
    );
  }
}
