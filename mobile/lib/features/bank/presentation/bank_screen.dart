import 'dart:async';

import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/session/current_user.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/bank/data/bank_pairs_repository.dart';
import 'package:budget_owl/features/bank/data/bank_repository.dart';
import 'package:budget_owl/features/bank/domain/bank.dart';
import 'package:budget_owl/features/bank/presentation/bank_check_text.dart';
import 'package:budget_owl/features/bank/presentation/bank_pair_inbox.dart';
import 'package:budget_owl/features/bank/presentation/bank_questions.dart';
import 'package:budget_owl/features/bank/presentation/link_accounts_screen.dart';
import 'package:budget_owl/features/bank/presentation/setup_token_sheet.dart';
import 'package:budget_owl/features/bills/presentation/bill_marks_section.dart';
import 'package:budget_owl/features/bills/presentation/bill_questions.dart';
import 'package:budget_owl/l10n/message_lookup.g.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/write_failure.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart' show DateFormat;
import 'package:material_ui/material_ui.dart';

/// Settings → Bank connections (bank-connections.md, UI).
///
/// The role decides what is offered, never what is allowed (ADR-0017): an owner connects, links,
/// reconnects, resumes and disconnects; an owner or member syncs and answers; a viewer reads.
/// Offline, every control is off and nothing is queued.
class BankScreen extends ConsumerStatefulWidget {
  const BankScreen({super.key});

  @override
  ConsumerState<BankScreen> createState() => _BankScreenState();
}

class _BankScreenState extends ConsumerState<BankScreen> {
  String? _notice;
  String? _error;

  /// The connection a sync is running on.
  String? _syncing;
  bool _busy = false;

  /// Redraws when the next connection's Sync now becomes allowed again.
  Timer? _allowed;

  @override
  void dispose() {
    _allowed?.cancel();
    super.dispose();
  }

  void _wakeAt(List<BankConnection> list) {
    _allowed?.cancel();
    final now = ref.read(clockProvider)();
    Duration? next;
    for (final c in list) {
      final wait = c.syncNowAllowedAt?.difference(now);
      if (wait != null && wait > Duration.zero && (next == null || wait < next)) next = wait;
    }
    if (next != null) _allowed = Timer(next, () => mounted ? setState(() {}) : null);
  }

  Future<void> _refresh() => Future.wait([
    ref.read(bankStatusProvider.notifier).refresh(),
    ref.read(bankConnectionsProvider.notifier).refresh(),
    ref.read(bankQuestionsProvider.notifier).refresh(),
    ref.read(bankPairsProvider.notifier).refresh(),
  ]);

  Future<void> _run(Future<void> Function() action, {String? done}) async {
    if (_busy) return;
    setState(() {
      _busy = true;
      _notice = null;
      _error = null;
    });
    try {
      await action();
      if (mounted) setState(() => _notice = done);
    } on AppError catch (error) {
      if (mounted) setState(() => _error = writeFailureText(context, ref, error));
    } finally {
      if (mounted) {
        setState(() {
          _busy = false;
          _syncing = null;
        });
      }
    }
  }

  void _clear() => setState(() {
    _notice = null;
    _error = null;
  });

  Future<void> _connect() async {
    _clear();
    final id = await openSheet(context, const SetupTokenSheet());
    if (id == null || !mounted) return;
    setState(() => _notice = context.l10n.bank_connected);
    await _link(id, keepNotice: true);
  }

  Future<void> _reconnect(BankConnection connection) async {
    final l = context.l10n;
    _clear();
    // Somebody else's connection becomes this owner's: said before a token is asked for.
    if (!connection.mine) {
      final confirmed = await confirmAction(
        context,
        heading: l.bank_reconnect,
        message: l.bank_takeoverMessage,
        action: l.bank_reconnect,
      );
      if (!confirmed || !mounted) return;
    }
    final id = await openSheet(
      context,
      SetupTokenSheet(reconnect: connection.id, replacesOther: !connection.mine),
    );
    if (id != null && mounted) setState(() => _notice = context.l10n.bank_reconnected);
  }

  Future<void> _link(String connectionId, {bool keepNotice = false}) async {
    if (!keepNotice) _clear();
    final said = await openSheet(context, LinkAccountsScreen(connectionId: connectionId));
    if (said != null && mounted) setState(() => _notice = said);
  }

  Future<void> _resume(BankConnection connection) async {
    final l = context.l10n;
    final confirmed = await confirmAction(
      context,
      heading: l.bank_resumeHeading,
      message: l.bank_resumeMessage,
      action: l.bank_resume,
    );
    if (!confirmed || !mounted) return;
    await _run(() => ref.read(bankWriterProvider).resume(connection.id), done: l.bank_resumed);
  }

  Future<void> _disconnect(BankConnection connection) async {
    final l = context.l10n;
    final confirmed = await confirmAction(
      context,
      heading: l.bank_disconnectHeading,
      message: l.bank_disconnectMessage,
      action: l.bank_disconnect,
      destructive: true,
    );
    if (!confirmed || !mounted) return;
    await _run(
      () => ref.read(bankWriterProvider).disconnect(connection.id),
      done: l.bank_disconnected,
    );
  }

  Future<void> _sync(BankConnection connection) async {
    final done = context.l10n.bank_synced_done;
    setState(() => _syncing = connection.id);
    await _run(() => ref.read(bankWriterProvider).sync(connection.id), done: done);
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final session = ref.watch(signedInProvider);
    final role = session?.membership?.role;
    // Only the administrator can turn the feature on, so only they are told where (ADR-0077).
    final isAdmin = session?.user.instanceAdmin ?? false;
    final online = canWriteNow(ref);
    final status = ref.watch(bankStatusProvider);
    final connections = ref.watch(bankConnectionsProvider);
    _wakeAt(connections.data ?? const []);
    return Screen(
      title: l.bank_title,
      onRefresh: _refresh,
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(l.bank_lede),
          if (_notice != null) Gutter(child: NoticeBanner(text: _notice!, success: true)),
          if (_error != null)
            Gutter(
              child: NoticeBanner(text: _error!, icon: Icons.error_outline),
            ),
          SnapshotView<BankStatus>(
            snapshot: status,
            onRetry: _refresh,
            builder: (context, status, stale) => Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                if (stale != null) Gutter(child: stale),
                ..._setup(context, status, role, online, connections, isAdmin: isAdmin),
                const BankPairInboxSection(review: true),
                // Bills marked paid on their own (#163), with the bank's matches above.
                const BillMarksSection(),
                const BankQuestionsSection(),
                const BankPairInboxSection(),
                // Bill questions (#163) in the same Needs you list.
                const BillQuestionsSection(),
                SnapshotView<List<BankConnection>>(
                  snapshot: connections,
                  onRetry: _refresh,
                  builder: (context, list, stale) => Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [for (final c in list) _card(context, c, status, role, online)],
                  ),
                ),
                if (role != Role.viewer) const Gutter(child: OfflineNote()),
              ],
            ),
          ),
        ],
      ),
    );
  }

  List<Widget> _setup(
    BuildContext context,
    BankStatus status,
    Role? role,
    bool online,
    Snapshot<List<BankConnection>> connections, {
    required bool isAdmin,
  }) {
    final l = context.l10n;
    final none = connections.data?.isEmpty ?? false;
    // Off, or no key: one sentence, and only the administrator can change it (ADR-0077).
    if (!status.configured) {
      return [
        Gutter(
          child: NoticeBanner(
            text: isAdmin ? l.bank_off_noKey : l.bank_off_ask,
            icon: Icons.info_outline,
          ),
        ),
      ];
    }
    if (!status.enabled) {
      return [
        Gutter(
          child: NoticeBanner(
            text: isAdmin ? l.bank_off_admin : l.bank_off_ask,
            icon: Icons.info_outline,
          ),
        ),
      ];
    }
    if (role != Role.owner) {
      return [
        if (none) ...[Lede(l.bank_empty), Lede(l.bank_noneForYou)],
      ];
    }
    if (!status.acknowledged) {
      return [
        PlanCard(
          title: l.bank_notice_heading,
          children: [
            for (final line in [
              l.bank_notice_own,
              l.bank_notice_secure,
              l.bank_notice_readOnly,
              l.bank_notice_makers,
              l.bank_notice_everyone,
            ])
              Padding(
                padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s2),
                child: Sentence(line),
              ),
            Align(
              alignment: AlignmentDirectional.centerStart,
              child: FilledButton(
                onPressed: online && !_busy
                    ? () => _run(
                        () =>
                            ref.read(bankWriterProvider).acknowledge(status.acknowledgementVersion),
                      )
                    : null,
                child: Text(l.bank_notice_accept),
              ),
            ),
          ],
        ),
      ];
    }
    return [
      if (none) Lede(l.bank_empty),
      Gutter(
        child: Align(
          alignment: AlignmentDirectional.centerStart,
          child: FilledButton.icon(
            onPressed: online && !_busy ? _connect : null,
            icon: const Icon(Icons.add),
            label: Text(l.bank_connectHeading),
          ),
        ),
      ),
    ];
  }

  Widget _card(BuildContext context, BankConnection c, BankStatus status, Role? role, bool online) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final owner = role == Role.owner;
    final writer = role?.canWrite ?? false;
    final enabled = online && !_busy;
    final banks = {
      for (final link in c.links) ?link.bankName,
      for (final link in c.investments) ?link.bankName,
      for (final link in c.loans) link.bankName,
    };
    final title = banks.isEmpty ? l.bank_unnamed : banks.join(', ');
    final detail = _detail(context, c);
    final blocked = _syncBlocked(context, c);
    final linkable =
        status.usable && c.status != BankState.suspended && c.status != BankState.keyUnavailable;
    final lastSuccess = c.lastSuccessAt;
    final now = ref.watch(clockProvider)();
    return PlanCard(
      title: title,
      action: Tag(context.message('bank.state.${c.status.wire}'), strong: c.status != BankState.ok),
      children: [
        if (detail != null) Sentence(detail),
        if (c.lastFailure case final failure?) CardNote(_lastFailure(context, failure)),
        CardNote(checkedText(context, lastSuccess, now) ?? l.bank_neverSynced),
        if (nextCheckText(context, c.nextCheckAt, now) case final next?) CardNote(next),
        if (c.messages.isNotEmpty) ...[
          const SizedBox(height: SpaceTokens.s3),
          Text(l.bank_messages, style: text.titleSmall),
          // The provider's own words, as plain text.
          for (final message in c.messages) CardNote(message),
        ],
        if (c.links.isEmpty && c.investments.isEmpty && c.loans.isEmpty) CardNote(l.bank_noLinks),
        for (final link in c.links) ...[
          const Divider(height: SpaceTokens.s6),
          Text(link.accountName, style: text.titleSmall),
          CardNote([?link.bankName, link.bankAccountName].join(' · ')),
          if (link.bankBalance case final balance?)
            CardNote(
              l.bank_note_balance(
                context.money(balance),
                context.date(CalendarDate.of((link.balanceAsOf ?? DateTime.now()).toLocal())),
              ),
            ),
          // The bank has gone quiet (rule 33f): the account's own words, per link. Not a failure.
          if (link.quietSince case final since?) ...[
            CardNote(
              l.bank_status_quiet(switch (link.bankName?.trim()) {
                final String name when name.isNotEmpty => name,
                _ => l.bank_status_yourBank,
              }, context.date(CalendarDate.of(since.toLocal()))),
            ),
            CardNote(l.bank_status_quietSignIn),
          ],
          if (link.flag case final flag?)
            Padding(
              padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
              child: Sentence(
                context.message('bank.flag.$flag'),
                style: text.bodySmall?.copyWith(color: context.colors.accentText),
              ),
            ),
          if (link.unreadableRows > 0) ...[
            CardNote(
              link.unreadableRows == 1
                  ? l.bank_unreadableOne('1')
                  : l.bank_unreadable('${link.unreadableRows}'),
            ),
            if (writer)
              Align(
                alignment: AlignmentDirectional.centerStart,
                child: TextButton(
                  onPressed: enabled
                      ? () => _run(() => ref.read(bankWriterProvider).dismissUnreadable(link.id))
                      : null,
                  child: Text(l.common_dismiss),
                ),
              ),
          ],
        ],
        // Brokerages tracked as investments (#99): a value each sync, never a row (rule 32a).
        for (final link in c.investments) ...[
          const Divider(height: SpaceTokens.s6),
          Text(link.assetName, style: text.titleSmall),
          CardNote([?link.bankName, link.bankAccountName].join(' · ')),
          CardNote(l.bank_investment_valued),
          if (link.bankValue case final value?)
            CardNote(
              l.bank_note_balance(
                context.money(value),
                context.date(CalendarDate.of((link.valueAsOf ?? DateTime.now()).toLocal())),
              ),
            ),
          if (link.flag case final flag?)
            Padding(
              padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
              child: Sentence(
                context.message('bank.investment.flag.$flag'),
                style: text.bodySmall?.copyWith(color: context.colors.accentText),
              ),
            ),
          if (link.holdingsSkipped > 0)
            CardNote(l.bank_investment_skipped('${link.holdingsSkipped}')),
          if (owner && status.configured)
            Align(
              alignment: AlignmentDirectional.centerStart,
              child: TextButton(
                onPressed: enabled
                    ? () => _run(() => ref.read(bankWriterProvider).untrackInvestment(link.id))
                    : null,
                child: Semantics(
                  label: '${l.bank_investment_untrack} ${link.assetName}',
                  excludeSemantics: true,
                  child: Text(l.bank_investment_untrack),
                ),
              ),
            ),
        ],
        if (c.investments.isNotEmpty) CardNote(l.bank_investment_note),
        // Loans tracked as debts (#165): the debt's balance each sync, never a row (rule 32b).
        for (final link in c.loans) ...[
          const Divider(height: SpaceTokens.s6),
          Text(link.debtName, style: text.titleSmall),
          CardNote([link.bankName, link.bankAccountName].join(' · ')),
          if (link.bankBalance case final owed?)
            CardNote(
              '${context.money(owed)} '
              '${l.bank_owedAtBank(context.date(CalendarDate.of((link.balanceAsOf ?? DateTime.now()).toLocal())))}',
            ),
          if (link.flag case final flag?)
            Padding(
              padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
              child: Sentence(
                context.message('bank.loan.flag.$flag'),
                style: text.bodySmall?.copyWith(color: context.colors.accentText),
              ),
            ),
        ],
        if (writer) ...[
          const SizedBox(height: SpaceTokens.s3),
          Wrap(
            spacing: SpaceTokens.s2,
            runSpacing: SpaceTokens.s2,
            children: [
              if (status.usable)
                FilledButton(
                  onPressed: enabled && blocked == null ? () => _sync(c) : null,
                  child: Text(_syncing == c.id ? l.bank_syncing : l.bank_syncNow),
                ),
              if (owner &&
                  status.usable &&
                  c.status == BankState.suspended &&
                  c.suspendReason == 'RESTORED')
                FilledButton(
                  onPressed: enabled ? () => _resume(c) : null,
                  child: Text(l.bank_resume),
                ),
              if (owner && linkable)
                OutlinedButton(
                  onPressed: enabled ? () => _link(c.id) : null,
                  child: Text(l.bank_linkAccounts),
                ),
              if (owner && status.usable && status.acknowledged)
                OutlinedButton(
                  onPressed: enabled ? () => _reconnect(c) : null,
                  child: Text(l.bank_reconnect),
                ),
              if (owner)
                OutlinedButton(
                  style: OutlinedButton.styleFrom(foregroundColor: context.colors.accentText),
                  onPressed: enabled ? () => _disconnect(c) : null,
                  child: Text(l.bank_disconnect),
                ),
            ],
          ),
          if (status.usable) CardNote(blocked ?? l.bank_syncNow_limit),
        ],
      ],
    );
  }

  /// Why Sync now is held, or null. The server's own answer comes first, so nothing is sent to be
  /// refused; then the connection's state, as the web's.
  String? _syncBlocked(BuildContext context, BankConnection c) {
    final l = context.l10n;
    final until = c.syncNowAllowedAt;
    switch (c.syncNowBlockedReason) {
      case 'connections-not-configured':
        return l.bank_syncBlocked_key;
      case 'bank-connections-off':
        return l.bank_syncBlocked_off;
      case 'connection-suspended':
        return l.bank_syncBlocked_suspended;
      case 'sync-in-progress':
        return l.bank_syncBlocked_inProgress;
      case 'rate-limited':
        if (until == null) return l.bank_syncBlocked_limited;
        // A cached copy whose time has passed holds nothing.
        if (until.isAfter(ref.watch(clockProvider)())) {
          final local = until.toLocal();
          final when = DateFormat.MMMd(context.localeName).add_jm().format(local);
          return l.bank_syncBlocked_until(when);
        }
    }
    return switch (c.status) {
      BankState.suspended => l.bank_syncBlocked_suspended,
      BankState.keyUnavailable => l.bank_syncBlocked_key,
      BankState.needsReconnect => l.bank_syncBlocked_reconnect,
      _ =>
        c.links.isEmpty && c.investments.isEmpty && c.loans.isEmpty
            ? l.bank_syncBlocked_noLinks
            : null,
    };
  }

  /// Why the last call to SimpleFIN failed (rule 33a); a reason this app does not know still
  /// says that it failed.
  String _lastFailure(BuildContext context, LastFailure failure) =>
      lookupMessage(context.l10n, 'bank.lastFailure.${failure.reason}', {
        'status': '${failure.httpStatus ?? ''}',
      }) ??
      context.l10n.bank_lastFailure_unknown;

  String? _detail(BuildContext context, BankConnection c) => switch (c.status) {
    BankState.ok || BankState.unknown => null,
    BankState.suspended => context.message(
      'bank.detail.${c.suspendReason == 'RESTORED' ? 'RESTORED' : 'OWNER_LOST_ROLE'}',
    ),
    _ => context.message('bank.detail.${c.status.wire}'),
  };
}
