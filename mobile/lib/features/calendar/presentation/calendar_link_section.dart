import 'dart:async';

import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/platform/sensitive_clipboard.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/calendar/data/calendar_feeds.dart';
import 'package:budget_owl/features/household/presentation/section_card.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart' show CardNote, Sentence;
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart' show DateFormat;
import 'package:material_ui/material_ui.dart';

/// Preferences → Calendar link (#153, calendar-feed.md, ADR-0075) — the web's
/// `CalendarLinkCardComponent`.
///
/// **The link is a credential**, handled as the invitation link is (`InviteSheet`):
///
/// - shown **once**, the moment it is made, and held in this widget's state only — the server keeps
///   a hash, and nothing here caches, stores or logs it;
/// - built from the server this phone is connected to ([buildCalendarLink]);
/// - on the clipboard **only when the member taps Copy link**, as protected as the platform allows,
///   and taken back when they leave the screen if the clipboard still holds it;
/// - before it is made, the section says who can read it and that a calendar provider keeps a copy.
///
/// Making a new one, or turning it off, ends the old one at once, so both ask first.
class CalendarLinkSection extends ConsumerStatefulWidget {
  const CalendarLinkSection({super.key});

  @override
  ConsumerState<CalendarLinkSection> createState() => _CalendarLinkSectionState();
}

class _CalendarLinkSectionState extends ConsumerState<CalendarLinkSection> {
  bool _includeAmounts = false;
  bool _busy = false;
  bool _turnedOff = false;
  bool _copied = false;
  AppError? _error;
  String? _link;

  CopiedText? _copiedText;
  SensitiveClipboard? _clipboard;

  @override
  void dispose() {
    final copied = _copiedText;
    if (copied != null) unawaited(_clipboard?.takeBack(copied));
    super.dispose();
  }

  Future<void> _create({required bool replacing}) async {
    final l = context.l10n;
    if (replacing) {
      final confirmed = await confirmAction(
        context,
        heading: l.calendar_replaceHeading,
        message: l.calendar_replaceMessage,
        action: l.calendar_replace,
        destructive: true,
      );
      if (!confirmed) return;
    }
    await _takeBackCopy();
    setState(() {
      _busy = true;
      _error = null;
      _turnedOff = false;
    });
    try {
      final link = await createCalendarLink(ref, includeAmounts: _includeAmounts);
      if (mounted) {
        setState(() {
          _link = link;
          _copied = false;
        });
      }
    } on AppError catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _turnOff(CalendarFeed feed) async {
    final l = context.l10n;
    final confirmed = await confirmAction(
      context,
      heading: l.calendar_turnOffHeading,
      message: l.calendar_turnOffMessage,
      action: l.calendar_turnOff,
      destructive: true,
    );
    if (!confirmed) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await turnOffCalendarLink(ref, feed);
      await _takeBackCopy();
      if (mounted) {
        setState(() {
          _link = null;
          _turnedOff = true;
        });
      }
    } on AppError catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  /// A deliberate act, and the only way the link reaches the clipboard.
  Future<void> _copy() async {
    final link = _link;
    if (link == null) return;
    final clipboard = ref.read(sensitiveClipboardProvider);
    _clipboard = clipboard;
    _copiedText = await clipboard.copy(link);
    if (mounted) setState(() => _copied = true);
  }

  Future<void> _takeBackCopy() async {
    final copied = _copiedText;
    if (copied != null) await _clipboard?.takeBack(copied);
    _copiedText = null;
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final snapshot = ref.watch(calendarFeedsProvider);
    final feeds = snapshot.data;
    return SectionCard(
      title: l.calendar_heading,
      children: [
        CardNote(l.calendar_lede),
        const SizedBox(height: SpaceTokens.s3),
        if (feeds == null)
          SnapshotView(
            snapshot: snapshot,
            onRetry: () => unawaited(ref.read(calendarFeedsProvider.notifier).refresh()),
            builder: (context, _, _) => const SizedBox.shrink(),
          )
        else
          ..._body(context, feeds),
      ],
    );
  }

  List<Widget> _body(BuildContext context, CalendarFeeds feeds) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    final error = _error;
    final feed = feeds.feed;
    final link = _link;
    const gap = SizedBox(height: SpaceTokens.s3);
    if (!feeds.available && feed == null) {
      return [CardNote(l.calendar_off)];
    }
    return [
      if (error != null) ...[NoticeBanner(text: writeErrorText(context, ref, error)), gap],
      if (_turnedOff) ...[NoticeBanner(text: l.calendar_turnedOffNotice, success: true), gap],
      if (link != null) ..._newLink(context, link),
      if (feed != null) _current(context, feed) else Sentence(l.calendar_none),
      gap,
      if (feeds.available) ...[
        Sentence(l.calendar_privacyAnyone),
        Sentence(l.calendar_privacyProvider),
        Sentence(l.calendar_privacyContents),
        Sentence(l.calendar_endsWhen),
        if (ref.read(signedInProvider)?.server.origin.scheme != 'https') ...[
          const SizedBox(height: SpaceTokens.s2),
          NoticeBanner(
            key: const ValueKey('calendar-plain-http'),
            icon: Icons.lock_open_outlined,
            text: l.calendar_plainHttp,
          ),
        ],
        CheckboxListTile(
          contentPadding: EdgeInsetsDirectional.zero,
          controlAffinity: ListTileControlAffinity.leading,
          value: _includeAmounts,
          title: Text(l.calendar_includeAmounts),
          subtitle: Text(l.calendar_includeAmountsHint),
          onChanged: _busy ? null : (value) => setState(() => _includeAmounts = value ?? false),
        ),
      ] else
        CardNote(l.calendar_off),
      gap,
      Wrap(
        spacing: SpaceTokens.s2,
        runSpacing: SpaceTokens.s2,
        children: [
          if (feeds.available && feed == null)
            FilledButton(
              onPressed: _busy || !online ? null : () => _create(replacing: false),
              child: Text(l.calendar_create),
            ),
          if (feeds.available && feed != null)
            OutlinedButton(
              onPressed: _busy || !online ? null : () => _create(replacing: true),
              child: Text(l.calendar_replace),
            ),
          if (feed != null)
            OutlinedButton(
              onPressed: _busy || !online ? null : () => _turnOff(feed),
              child: Text(l.calendar_turnOff),
            ),
        ],
      ),
      const OfflineNote(),
    ];
  }

  List<Widget> _newLink(BuildContext context, String link) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    return [
      NoticeBanner(text: l.calendar_made, success: true),
      const SizedBox(height: SpaceTokens.s2),
      Semantics(
        label: l.calendar_linkLabel,
        child: SelectableText(
          link,
          key: const ValueKey('calendar-link'),
          textDirection: TextDirection.ltr,
          style: text.bodyMedium,
        ),
      ),
      const SizedBox(height: SpaceTokens.s2),
      Wrap(
        spacing: SpaceTokens.s2,
        crossAxisAlignment: WrapCrossAlignment.center,
        children: [
          FilledButton.icon(
            onPressed: _copy,
            icon: const Icon(Icons.copy),
            label: Text(l.calendar_copy),
          ),
          if (_copied) Text(l.calendar_copied, style: text.bodySmall),
        ],
      ),
      const SizedBox(height: SpaceTokens.s3),
      Text(l.calendar_howHeading, style: text.titleSmall),
      Sentence(l.calendar_howIphone),
      Sentence(l.calendar_howGoogle),
      Sentence(l.calendar_howApple),
      Sentence(l.calendar_howOutlook),
      CardNote(l.calendar_reachable),
      const SizedBox(height: SpaceTokens.s3),
    ];
  }

  Widget _current(BuildContext context, CalendarFeed feed) {
    final l = context.l10n;
    final dates = DateFormat.yMMMd(context.localeName);
    final lastUsed = feed.lastUsedAt;
    return Column(
      key: const ValueKey('calendar-current'),
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Sentence('${l.calendar_madeOn}: ${dates.format(feed.createdAt.toLocal())}'),
        Sentence(
          '${l.calendar_lastRead}: '
          '${lastUsed == null ? l.calendar_neverRead : dates.format(lastUsed.toLocal())}',
        ),
        Sentence(
          '${l.calendar_amounts}: '
          '${feed.includeAmounts ? l.calendar_amountsShown : l.calendar_amountsHidden}',
        ),
      ],
    );
  }
}
