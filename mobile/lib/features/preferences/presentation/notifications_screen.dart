import 'dart:async';

import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/household/presentation/section_card.dart';
import 'package:budget_owl/features/preferences/data/notifications_repository.dart';
import 'package:budget_owl/features/preferences/domain/notification_settings.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart' show DateFormat;
import 'package:material_ui/material_ui.dart';

/// A member's own notifications (docs/features/notifications.md, ADR-0074), the web's
/// Preferences → Notifications: where they go, which alerts, and what a message may say.
///
/// The saved destination is shown as the server describes it, its kind and host only. The form
/// never holds a saved URL, topic or token, because the phone is never given one: changing the
/// destination means typing it again, with the saved token kept only on request. Every role may
/// use this screen, a `VIEWER` included: the settings are the member's own.
class NotificationsScreen extends ConsumerStatefulWidget {
  const NotificationsScreen({super.key});

  @override
  ConsumerState<NotificationsScreen> createState() => _NotificationsScreenState();
}

class _NotificationsScreenState extends ConsumerState<NotificationsScreen> {
  final _server = TextEditingController();
  final _topic = TextEditingController();
  final _token = TextEditingController();
  final _webhook = TextEditingController();

  DestinationKind _kind = DestinationKind.ntfy;
  bool _keepToken = true;
  bool _changing = false;
  String? _formProblem;

  // The alert choices as edited; null until the member touches one, so a re-read shows through.
  ({
    bool billsDue,
    bool debtPaymentsDue,
    bool bankSync,
    bool systemHealth,
    int leadDays,
    bool includeDetails,
  })?
  _alerts;

  bool _busy = false;
  AppError? _error;
  String? _notice;
  TestResult? _test;

  @override
  void dispose() {
    _server.dispose();
    _topic.dispose();
    _token.dispose();
    _webhook.dispose();
    super.dispose();
  }

  void _clearForm(DestinationKind kind) {
    _server.clear();
    _topic.clear();
    _token.clear();
    _webhook.clear();
    _kind = kind;
    _keepToken = true;
    _formProblem = null;
  }

  Future<void> _run(Future<void> Function() action, {String? notice}) async {
    setState(() {
      _busy = true;
      _error = null;
      _notice = null;
      _test = null;
    });
    try {
      await action();
      if (mounted) setState(() => _notice = notice);
    } on AppError catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _saveDestination(NotificationSettings current, AppLocalizations l) async {
    final ntfy = _kind == DestinationKind.ntfy;
    final missing = ntfy
        ? _server.text.trim().isEmpty || _topic.text.trim().isEmpty
        : _webhook.text.trim().isEmpty;
    if (missing) {
      setState(() => _formProblem = l.error_notification_destination_invalid);
      return;
    }
    final keepable =
        current.destination?.kind == DestinationKind.ntfy &&
        (current.destination?.tokenSaved ?? false);
    final body = <String, Object?>{
      if (ntfy) ...{
        'kind': 'NTFY',
        'serverUrl': _server.text.trim(),
        'topic': _topic.text.trim(),
        if (_token.text.isNotEmpty) 'token': _token.text,
        if (_token.text.isEmpty && keepable && _keepToken) 'keepToken': true,
      } else ...{
        'kind': 'WEBHOOK',
        'webhookUrl': _webhook.text.trim(),
      },
    };
    await _run(() async {
      await ref.read(notificationsWriterProvider).setDestination(body);
      if (mounted) {
        setState(() {
          _changing = false;
          _clearForm(_kind);
        });
      }
    }, notice: l.notifications_savedDestination);
  }

  Future<void> _saveAlerts(NotificationSettings current, AppLocalizations l) async {
    final a = _alertsOf(current);
    await _run(() async {
      await ref.read(notificationsWriterProvider).update({
        'billsDue': a.billsDue,
        'debtPaymentsDue': a.debtPaymentsDue,
        'bankSync': a.bankSync,
        if (current.systemHealthOffered) 'systemHealth': a.systemHealth,
        'leadDays': a.leadDays,
        'includeDetails': a.includeDetails,
        'version': current.version,
      });
      if (mounted) setState(() => _alerts = null);
    }, notice: l.notifications_savedAlerts);
  }

  Future<void> _sendTest() async {
    setState(() {
      _busy = true;
      _error = null;
      _notice = null;
      _test = null;
    });
    try {
      final result = await ref.read(notificationsWriterProvider).test();
      if (mounted) setState(() => _test = result);
    } on AppError catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  ({
    bool billsDue,
    bool debtPaymentsDue,
    bool bankSync,
    bool systemHealth,
    int leadDays,
    bool includeDetails,
  })
  _alertsOf(NotificationSettings current) =>
      _alerts ??
      (
        billsDue: current.billsDue,
        debtPaymentsDue: current.debtPaymentsDue,
        bankSync: current.bankSync,
        systemHealth: current.systemHealth,
        leadDays: current.leadDays,
        includeDetails: current.includeDetails,
      );

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final settings = ref.watch(notificationSettingsProvider);
    return Screen(
      title: l.notifications_heading,
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(l.notifications_lede),
          SnapshotView(
            snapshot: settings,
            onRetry: () => unawaited(ref.read(notificationSettingsProvider.notifier).refresh()),
            builder: (context, current, stale) => Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                if (stale != null) Gutter(child: stale),
                _destination(context, current),
                if (current.available && current.destination != null) _alertsCard(context, current),
              ],
            ),
          ),
        ],
      ),
    );
  }

  String _when(BuildContext context, DateTime at) =>
      DateFormat.yMMMd(context.localeName).add_jm().format(at.toLocal());

  String _failure(AppLocalizations l, String failure, int? status) => switch (failure) {
    'ADDRESS_REFUSED' => l.notifications_failure_ADDRESS_REFUSED,
    'REJECTED' => l.notifications_failure_REJECTED('${status ?? ''}'),
    'KEY_UNAVAILABLE' => l.notifications_failure_KEY_UNAVAILABLE,
    _ => l.notifications_failure_UNREACHABLE,
  };

  Widget _destination(BuildContext context, NotificationSettings current) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    final saved = current.destination;
    final editing = saved == null || _changing;
    final error = _error;
    final test = _test;
    const gap = SizedBox(height: SpaceTokens.s3);
    return SectionCard(
      title: l.notifications_kind,
      children: [
        if (!current.available) ...[
          NoticeBanner(
            text: current.instanceEnabled ? l.notifications_noKey : l.notifications_instanceOff,
          ),
          gap,
        ],
        if (error != null) ...[NoticeBanner(text: writeErrorText(context, ref, error)), gap],
        if (_notice != null) ...[NoticeBanner(text: _notice!, success: true), gap],
        if (saved != null) ...[
          Text(switch (saved.kind) {
            DestinationKind.webhook => l.notifications_sendingWebhook(saved.host),
            DestinationKind.ntfy when saved.tokenSaved => l.notifications_sendingNtfyToken(
              saved.host,
            ),
            DestinationKind.ntfy => l.notifications_sendingNtfy(saved.host),
          }),
          gap,
          if (current.failing && current.lastFailure != null) ...[
            NoticeBanner(
              icon: Icons.error_outline,
              text: [
                l.notifications_lastFailure(_when(context, current.lastFailureAt!)),
                _failure(l, current.lastFailure!, current.lastFailureStatus),
                if (current.retryAfter != null)
                  l.notifications_nextTry(_when(context, current.retryAfter!)),
              ].join(' '),
            ),
            gap,
          ] else if (current.lastSuccessAt != null) ...[
            Hint(l.notifications_lastDelivered(_when(context, current.lastSuccessAt!))),
            gap,
          ],
          if (test != null) ...[
            NoticeBanner(
              success: test.delivered,
              text: test.delivered
                  ? l.notifications_testDelivered
                  : _failure(l, test.failure ?? 'UNREACHABLE', test.status),
            ),
            gap,
          ],
          if (!editing)
            Wrap(
              spacing: SpaceTokens.s2,
              runSpacing: SpaceTokens.s2,
              children: [
                FilledButton(
                  onPressed: _busy || !online || !current.available ? null : _sendTest,
                  child: Text(l.notifications_sendTest),
                ),
                OutlinedButton(
                  onPressed: _busy || !online || !current.available
                      ? null
                      : () => setState(() {
                          _clearForm(saved.kind);
                          _changing = true;
                        }),
                  child: Text(l.notifications_change),
                ),
                OutlinedButton(
                  onPressed: _busy || !online
                      ? null
                      : () => _run(
                          () => ref.read(notificationsWriterProvider).removeDestination(),
                          notice: l.notifications_removed,
                        ),
                  child: Text(l.notifications_remove),
                ),
              ],
            ),
        ],
        if (current.available && editing) ..._form(context, current),
        const OfflineNote(),
      ],
    );
  }

  List<Widget> _form(BuildContext context, NotificationSettings current) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    final saved = current.destination;
    final keepable =
        saved != null &&
        saved.kind == DestinationKind.ntfy &&
        saved.tokenSaved &&
        _kind == DestinationKind.ntfy;
    const gap = SizedBox(height: SpaceTokens.s3);
    InputDecoration field(String label, String hint) =>
        InputDecoration(labelText: label, helperText: hint, helperMaxLines: 3);
    const plain = (autocorrect: false, enableSuggestions: false);
    return [
      Semantics(
        label: l.notifications_kind,
        child: SegmentedButton<DestinationKind>(
          segments: [
            ButtonSegment(value: DestinationKind.ntfy, label: Text(l.notifications_kindNtfy)),
            ButtonSegment(value: DestinationKind.webhook, label: Text(l.notifications_kindWebhook)),
          ],
          selected: {_kind},
          showSelectedIcon: false,
          onSelectionChanged: (chosen) => setState(() => _kind = chosen.first),
        ),
      ),
      gap,
      if (_kind == DestinationKind.ntfy) ...[
        TextField(
          controller: _server,
          enabled: !_busy,
          autocorrect: plain.autocorrect,
          enableSuggestions: plain.enableSuggestions,
          keyboardType: TextInputType.url,
          inputFormatters: [LengthLimitingTextInputFormatter(2048)],
          decoration: field(l.notifications_server, l.notifications_serverHint),
        ),
        Hint(l.notifications_serverWarning),
        gap,
        TextField(
          controller: _topic,
          enabled: !_busy,
          autocorrect: plain.autocorrect,
          enableSuggestions: plain.enableSuggestions,
          inputFormatters: [
            LengthLimitingTextInputFormatter(64),
            FilteringTextInputFormatter.allow(RegExp('[A-Za-z0-9_-]')),
          ],
          decoration: field(l.notifications_topic, l.notifications_topicHint),
        ),
        gap,
        TextField(
          controller: _token,
          enabled: !_busy,
          obscureText: true,
          autocorrect: plain.autocorrect,
          enableSuggestions: plain.enableSuggestions,
          enableIMEPersonalizedLearning: false,
          keyboardType: TextInputType.visiblePassword,
          inputFormatters: [
            LengthLimitingTextInputFormatter(256),
            FilteringTextInputFormatter.allow(RegExp('[!-~]')),
          ],
          decoration: field(l.notifications_token, l.notifications_tokenHint),
        ),
        if (keepable)
          CheckboxListTile(
            contentPadding: EdgeInsetsDirectional.zero,
            controlAffinity: ListTileControlAffinity.leading,
            value: _keepToken,
            title: Text(l.notifications_keepToken),
            onChanged: _busy ? null : (on) => setState(() => _keepToken = on ?? false),
          ),
      ] else
        TextField(
          controller: _webhook,
          enabled: !_busy,
          autocorrect: plain.autocorrect,
          enableSuggestions: plain.enableSuggestions,
          keyboardType: TextInputType.url,
          inputFormatters: [LengthLimitingTextInputFormatter(2048)],
          decoration: field(l.notifications_webhook, l.notifications_webhookHint),
        ),
      if (current.lanHosts.isNotEmpty) ...[
        gap,
        Hint(l.notifications_lanAllowed(current.lanHosts.join(', '))),
      ],
      if (_formProblem != null) ...[gap, NoticeBanner(text: _formProblem!)],
      gap,
      Wrap(
        spacing: SpaceTokens.s2,
        runSpacing: SpaceTokens.s2,
        children: [
          FilledButton(
            onPressed: _busy || !online ? null : () => _saveDestination(current, l),
            child: Text(_busy ? l.common_saving : l.notifications_saveDestination),
          ),
          if (saved != null)
            OutlinedButton(
              onPressed: _busy
                  ? null
                  : () => setState(() {
                      _clearForm(saved.kind);
                      _changing = false;
                    }),
              child: Text(l.common_cancel),
            ),
        ],
      ),
    ];
  }

  Widget _alertsCard(BuildContext context, NotificationSettings current) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    final a = _alertsOf(current);
    void edit({
      bool? billsDue,
      bool? debtPaymentsDue,
      bool? bankSync,
      bool? systemHealth,
      int? leadDays,
      bool? includeDetails,
    }) => setState(
      () => _alerts = (
        billsDue: billsDue ?? a.billsDue,
        debtPaymentsDue: debtPaymentsDue ?? a.debtPaymentsDue,
        bankSync: bankSync ?? a.bankSync,
        systemHealth: systemHealth ?? a.systemHealth,
        leadDays: leadDays ?? a.leadDays,
        includeDetails: includeDetails ?? a.includeDetails,
      ),
    );
    Widget toggle(String label, bool value, ValueChanged<bool> onChanged) => SwitchListTile(
      contentPadding: EdgeInsetsDirectional.zero,
      title: Text(label),
      value: value,
      onChanged: _busy ? null : onChanged,
    );
    const gap = SizedBox(height: SpaceTokens.s3);
    return SectionCard(
      title: l.notifications_alerts,
      children: [
        toggle(l.notifications_billsDue, a.billsDue, (on) => edit(billsDue: on)),
        toggle(
          l.notifications_debtPaymentsDue,
          a.debtPaymentsDue,
          (on) => edit(debtPaymentsDue: on),
        ),
        toggle(l.notifications_bankSync, a.bankSync, (on) => edit(bankSync: on)),
        if (current.systemHealthOffered)
          toggle(l.notifications_systemHealth, a.systemHealth, (on) => edit(systemHealth: on)),
        gap,
        ChoiceField(
          key: ValueKey('lead-${a.leadDays}'),
          value: '${a.leadDays}',
          label: l.notifications_leadDays,
          choices: [
            (value: '1', label: l.notifications_leadOne, ltr: false),
            (value: '3', label: l.notifications_leadThree, ltr: false),
          ],
          onChanged: _busy ? null : (value) => edit(leadDays: value == '3' ? 3 : 1),
        ),
        gap,
        SwitchListTile(
          contentPadding: EdgeInsetsDirectional.zero,
          title: Text(l.notifications_includeDetails),
          subtitle: Text(l.notifications_includeDetailsHint),
          value: a.includeDetails,
          onChanged: _busy ? null : (on) => edit(includeDetails: on),
        ),
        Hint(l.notifications_neverSent),
        gap,
        Align(
          alignment: AlignmentDirectional.centerStart,
          child: FilledButton(
            onPressed: _busy || !online ? null : () => _saveAlerts(current, l),
            child: Text(_busy ? l.common_saving : l.notifications_saveAlerts),
          ),
        ),
      ],
    );
  }
}
