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
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/bank/data/bank_pairs_repository.dart';
import 'package:budget_owl/features/bank/data/bank_repository.dart';
import 'package:budget_owl/features/bank/domain/bank.dart';
import 'package:budget_owl/features/bank/presentation/bank_check_text.dart';
import 'package:budget_owl/features/bank/presentation/bank_pair_inbox.dart';
import 'package:budget_owl/features/bank/presentation/bank_questions.dart';
import 'package:budget_owl/features/bank/presentation/kept_by_hand_section.dart';
import 'package:budget_owl/features/bank/presentation/link_accounts_screen.dart';
import 'package:budget_owl/features/bank/presentation/setup_token_sheet.dart';
import 'package:budget_owl/features/bills/presentation/bill_marks_section.dart';
import 'package:budget_owl/features/bills/presentation/bill_questions.dart';
import 'package:budget_owl/l10n/message_lookup.g.dart';
import 'package:budget_owl/shared/widgets/bo_icons.g.dart';
import 'package:budget_owl/shared/widgets/payee_avatar.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/status_chip.dart';
import 'package:budget_owl/shared/widgets/write_failure.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart' show DateFormat;
import 'package:material_ui/material_ui.dart';

/// The chip a connection's card carries: Working, Paused, or Can't reach the bank.
enum BankChip { working, paused, failing }

BankChip bankChip(BankConnection c) => switch (c.status) {
  BankState.ok => BankChip.working,
  BankState.suspended => BankChip.paused,
  _ => BankChip.failing,
};

/// The newest day the bank's own figures are from, across every linked account; null for none.
CalendarDate? bankDataDay(BankConnection c) {
  final days = [
    for (final link in c.links) ?link.balanceAsOf,
    for (final link in c.investments) ?link.valueAsOf,
    for (final link in c.loans) ?link.balanceAsOf,
  ];
  if (days.isEmpty) return null;
  return CalendarDate.of(days.reduce((a, b) => a.isAfter(b) ? a : b).toLocal());
}

/// Settings → Banks (bank-connections.md, UI): "Bank links are optional. Everything works by
/// hand too." One card per connection, then the accounts kept by hand.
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

  /// Redraws when the next connection's Check now becomes allowed again.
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
    ref.read(accountsProvider.notifier).refresh(),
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
                KeptByHandSection(
                  canWrite: (role?.canWrite ?? false) && online,
                  onSaid: (said) => setState(() => _notice = said),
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
        if (none)
          Gutter(
            child: NoticeBanner(text: l.bank_noneForYou, icon: Icons.info_outline),
          ),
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
      Gutter(
        child: Align(
          alignment: AlignmentDirectional.centerStart,
          child: FilledButton.icon(
            onPressed: online && !_busy ? _connect : null,
            icon: const Icon(Icons.add),
            label: Text(none ? l.bank_connectHeading : l.bank_linkAnother),
          ),
        ),
      ),
    ];
  }

  Widget _card(BuildContext context, BankConnection c, BankStatus status, Role? role, bool online) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final muted = text.bodySmall?.copyWith(color: context.colors.muted);
    final owner = role == Role.owner;
    final writer = role?.canWrite ?? false;
    final enabled = online && !_busy;
    final detail = _detail(context, c);
    final blocked = _syncBlocked(context, c);
    final now = ref.watch(clockProvider)();
    final chip = bankChip(c);
    final next = nextCheckFact(context, sent: c.scheduleSent, at: c.nextScheduledAt, now: now);
    final dataDay = bankDataDay(c);
    final empty = c.links.isEmpty && c.investments.isEmpty && c.loans.isEmpty;

    Widget fact(String label, String value, {String? note}) => Padding(
      padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
      child: MergeSemantics(
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Expanded(child: Text(label, style: muted)),
            const SizedBox(width: SpaceTokens.s3),
            Flexible(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.end,
                children: [
                  Text(value, style: text.bodyMedium, textAlign: TextAlign.end),
                  if (note != null) Text(note, style: muted, textAlign: TextAlign.end),
                ],
              ),
            ),
          ],
        ),
      ),
    );

    Widget linked({
      required BoIcons icon,
      required String name,
      required String said,
      String? flag,
      List<String> notes = const [],
      Widget? action,
    }) => Padding(
      padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s3),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          PayeeAvatar(name: name, icon: icon, size: AvatarSize.sm),
          const SizedBox(width: SpaceTokens.s3),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(name, style: text.bodyLarge),
                Text(said, style: muted),
                for (final note in notes) Text(note, style: muted),
                const SizedBox(height: SpaceTokens.s1),
                Wrap(
                  spacing: SpaceTokens.s2,
                  runSpacing: SpaceTokens.s1,
                  children: [
                    if (flag != null) StatusChip(tone: ChipTone.warning, label: flag),
                    StatusChip(tone: ChipTone.bank, label: l.bank_linked_chip),
                  ],
                ),
                ?action,
              ],
            ),
          ),
        ],
      ),
    );

    return PlanCard(
      title: l.bank_provider,
      action: StatusChip(
        key: ValueKey('bank-status-${chip.name}'),
        tone: switch (chip) {
          BankChip.working => ChipTone.positive,
          BankChip.paused => ChipTone.warning,
          BankChip.failing => ChipTone.negative,
        },
        label: switch (chip) {
          BankChip.working => l.bank_chip_working,
          BankChip.paused => l.bank_chip_paused,
          BankChip.failing => l.bank_chip_failing,
        },
      ),
      children: [
        Sentence(l.bank_providerNote, style: muted),
        if (detail != null) ...[const SizedBox(height: SpaceTokens.s2), Sentence(detail)],
        if (c.lastFailure case final failure?) CardNote(_lastFailure(context, failure)),
        fact(l.bank_fact_lastChecked, lastCheckedFact(context, c.lastSyncAt, now)),
        if (next != null) fact(l.bank_fact_nextCheck, next),
        if (dataDay != null)
          fact(
            l.bank_fact_bankData,
            l.bank_fact_asOf(context.date(dataDay)),
            note: l.bank_fact_lag,
          ),
        if (c.messages.isNotEmpty) ...[
          const SizedBox(height: SpaceTokens.s3),
          Text(l.bank_messages, style: text.titleSmall),
          // The provider's own words, as plain text.
          for (final message in c.messages) CardNote(message),
        ],
        const SizedBox(height: SpaceTokens.s3),
        Wrap(
          spacing: SpaceTokens.s2,
          runSpacing: SpaceTokens.s2,
          children: [
            if (status.usable && writer)
              OutlinedButton(
                onPressed: enabled && blocked == null ? () => _sync(c) : null,
                child: Text(_syncing == c.id ? l.bank_checking : l.bank_checkNow),
              ),
            if (owner && status.usable && c.suspendReason == 'RESTORED')
              OutlinedButton(
                onPressed: enabled ? () => _resume(c) : null,
                child: Text(l.bank_resume),
              ),
            if (owner && status.usable)
              TextButton(
                onPressed: enabled && status.acknowledged ? () => _reconnect(c) : null,
                child: Text(l.bank_reconnect),
              ),
            if (owner)
              OutlinedButton(
                style: OutlinedButton.styleFrom(
                  foregroundColor: context.colors.negative,
                  side: BorderSide(color: context.colors.negative),
                ),
                onPressed: enabled ? () => _disconnect(c) : null,
                child: Text(l.bank_disconnect),
              ),
          ],
        ),
        if (status.usable && writer && blocked != null) CardNote(blocked),
        const SizedBox(height: SpaceTokens.s4),
        Semantics(header: true, child: Text(l.bank_fromThisBank, style: text.titleSmall)),
        if (empty) CardNote(l.bank_noLinks),
        // 0.8.2 (redesign-a.md, "0.8.2 additions" 1): BankStatusLine takes `said`'s place, one calm
        // line per account, and the stale-bank notice is its expanded line (not more CardNotes).
        for (final link in c.links)
          linked(
            icon: BoIcons.bank,
            name: link.accountName,
            said: l.bank_linked_transactions,
            flag: link.flag == null ? null : context.message('bank.flag.${link.flag}'),
            notes: [
              if (link.unreadableRows == 1) l.bank_unreadableOne('1'),
              if (link.unreadableRows > 1) l.bank_unreadable('${link.unreadableRows}'),
            ],
            action: link.unreadableRows > 0 && writer && status.usable
                ? TextButton(
                    onPressed: enabled
                        ? () => _run(() => ref.read(bankWriterProvider).dismissUnreadable(link.id))
                        : null,
                    child: Semantics(
                      label: '${l.common_dismiss} ${link.accountName}',
                      excludeSemantics: true,
                      child: Text(l.common_dismiss),
                    ),
                  )
                : null,
          ),
        // Brokerages tracked as investments (#99): a value each check, never a row (rule 32a).
        for (final link in c.investments)
          linked(
            icon: BoIcons.chart,
            name: link.assetName,
            said: l.bank_linked_value,
            flag: link.flag == null ? null : context.message('bank.investment.flag.${link.flag}'),
            notes: [
              if (link.holdingsSkipped > 0) l.bank_investment_skipped('${link.holdingsSkipped}'),
            ],
            action: owner && status.usable
                ? TextButton(
                    onPressed: enabled
                        ? () => _run(() => ref.read(bankWriterProvider).untrackInvestment(link.id))
                        : null,
                    child: Semantics(
                      label: '${l.bank_investment_untrack} ${link.assetName}',
                      excludeSemantics: true,
                      child: Text(l.bank_investment_untrack),
                    ),
                  )
                : null,
          ),
        // Loans tracked as debts (#165): the debt's balance each check, never a row (rule 32b).
        for (final link in c.loans)
          linked(
            icon: BoIcons.receipt,
            name: link.debtName,
            said: l.bank_linked_balance,
            flag: link.flag == null ? null : context.message('bank.loan.flag.${link.flag}'),
          ),
        // 0.8.2 (redesign-a.md, "0.8.2 additions" 2): a muted "Pending at the bank" group goes
        // here, under the accounts and above Link more accounts, its rows plainly not counted.
        if (owner && status.usable && c.status != BankState.suspended) ...[
          const SizedBox(height: SpaceTokens.s3),
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: OutlinedButton(
              onPressed: enabled ? () => _link(c.id) : null,
              child: Text(l.bank_linkMore),
            ),
          ),
        ],
      ],
    );
  }

  /// Why Check now is held, or null. The server's own answer comes first, so nothing is sent to be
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
