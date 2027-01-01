import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart' show DateFormat;
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/session/current_user.dart';
import 'package:nightjar/core/session/session.dart';
import 'package:nightjar/core/theme/app_theme.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/household/data/household_repository.dart';
import 'package:nightjar/features/household/domain/currencies.dart';
import 'package:nightjar/features/household/domain/household.dart';
import 'package:nightjar/features/household/presentation/invite_sheet.dart';
import 'package:nightjar/features/household/presentation/section_card.dart';
import 'package:nightjar/features/preferences/domain/locales.dart';
import 'package:nightjar/features/rules/presentation/rules_screen.dart';
import 'package:nightjar/l10n/gen/app_localizations.dart';
import 'package:nightjar/shared/widgets/bo_icon.dart';
import 'package:nightjar/shared/widgets/field_counter.dart';
import 'package:nightjar/shared/widgets/payee_avatar.dart';
import 'package:nightjar/shared/widgets/screen.dart';
import 'package:nightjar/shared/widgets/status.dart';
import 'package:nightjar/shared/widgets/status_chip.dart';

/// The household: its name and base currency, who is in it, and how to add someone
/// (authentication-and-households.md, "What the web client does").
///
/// - **An owner** renames it, sets its base currency, invites, changes anyone's role but their
///   own, and removes anyone but themselves. **A member or a viewer** reads the same screen with
///   none of those controls, and may leave.
/// - **The only owner** is told why they cannot leave rather than offered a button that fails.
/// - Removing, leaving and changing someone's role are confirmed first, in the web's words.
/// - **None of this is the control.** Every write is refused by the server for a role that may not
///   make it, and a refusal is shown here, translated, beside the thing that failed.
/// - There is no household switcher, because an instance holds exactly one household (ADR-0026).
class HouseholdScreen extends ConsumerStatefulWidget {
  const HouseholdScreen({super.key});

  @override
  ConsumerState<HouseholdScreen> createState() => _HouseholdScreenState();
}

class _HouseholdScreenState extends ConsumerState<HouseholdScreen> {
  bool _saving = false;
  bool _saved = false;
  AppError? _saveError;

  bool _membersBusy = false;
  AppError? _membersError;

  Future<void> _refresh() => Future.wait([
    ref.read(householdProvider.notifier).refresh(),
    ref.read(membersProvider.notifier).refresh(),
  ]);

  /// `PUT /api/households/current` with both fields, as before: the one that did not change is
  /// sent as the server last said it.
  Future<void> _save({required String name, required String baseCurrency}) async {
    setState(() {
      _saving = true;
      _saved = false;
      _saveError = null;
    });
    try {
      await ref.read(householdWriterProvider).rename(name: name, baseCurrency: baseCurrency);
      if (mounted) setState(() => _saved = true);
    } on AppError catch (error) {
      if (mounted) setState(() => _saveError = error);
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  /// Runs one member write, showing a refusal above the list and leaving the list as it was.
  Future<void> _memberWrite(Future<void> Function(HouseholdWriter writer) write) async {
    setState(() {
      _membersBusy = true;
      _membersError = null;
    });
    try {
      await write(ref.read(householdWriterProvider));
    } on AppError catch (error) {
      if (mounted) setState(() => _membersError = error);
    } finally {
      if (mounted) setState(() => _membersBusy = false);
    }
  }

  /// Asks first, in the web's words (the owner's decision, 2026-12-27): *Make Sam a viewer?* and
  /// what that role may do. Cancelling sends nothing, and the chip still shows the role they have.
  Future<void> _changeRole(Member member, Role role) async {
    if (role == member.role) return;
    final l = context.l10n;
    final confirmed = await confirmAction(
      context,
      heading: roleChangeHeading(l, role, member.displayName),
      message: roleChangeMessage(l, role),
      action: roleChangeAction(l, role),
    );
    if (!confirmed || !mounted) return;
    await _memberWrite((writer) => writer.changeRole(member, role));
  }

  Future<void> _remove(Member member) async {
    final l = context.l10n;
    final confirmed = await confirmAction(
      context,
      heading: l.members_removeHeading(member.displayName),
      message: l.members_removeMessage(member.displayName),
      action: l.members_remove,
      destructive: true,
    );
    if (!confirmed || !mounted) return;
    await _memberWrite((writer) => writer.remove(member));
  }

  Future<void> _leave(Member me) async {
    final l = context.l10n;
    final confirmed = await confirmAction(
      context,
      heading: l.members_leaveHeading,
      message: l.members_leaveMessage,
      action: l.members_leave,
      destructive: true,
    );
    if (!confirmed || !mounted) return;
    await _memberWrite((writer) => writer.leave(me.id));
  }

  /// Rename and Change open the same form, name and main currency together, as on the web.
  Future<void> _edit(Household household) async {
    final edited = await showDialog<({String name, String baseCurrency})>(
      context: context,
      builder: (_) => _EditDialog(household: household),
    );
    if (edited == null || !mounted) return;
    if (edited.name == household.name && edited.baseCurrency == household.baseCurrency) return;
    await _save(name: edited.name, baseCurrency: edited.baseCurrency);
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final household = ref.watch(householdProvider);
    final members = ref.watch(membersProvider);
    final myMembershipId = ref.watch(signedInProvider)?.membership?.membershipId ?? '';
    final online = canWriteNow(ref);
    final isOwner = household.data?.role == Role.owner;
    return Screen(
      title: l.nav_household,
      onRefresh: _refresh,
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          SnapshotView(
            snapshot: household,
            onRetry: () => unawaited(ref.read(householdProvider.notifier).refresh()),
            builder: (context, data, stale) => Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                if (stale != null) Gutter(child: stale),
                _header(context, data, online: online),
              ],
            ),
          ),
          // With nothing to show there is nothing to disable: the error says offline already.
          if (household.data case final data?) ...[
            _members(
              context,
              members,
              household: data,
              myMembershipId: myMembershipId,
              isOwner: isOwner,
              online: online,
              // One stale label per screen: the members' only when the household's is not shown.
              showStale: !household.isStale,
            ),
            const _RolesCard(),
            _details(context, data, online: online),
            const Gutter(child: OfflineNote()),
          ],
        ],
      ),
    );
  }

  /// "Rivera Household · USD", and **Invite someone** for an owner.
  Widget _header(BuildContext context, Household household, {required bool online}) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    return Gutter(
      child: Wrap(
        alignment: WrapAlignment.spaceBetween,
        crossAxisAlignment: WrapCrossAlignment.center,
        spacing: SpaceTokens.s3,
        runSpacing: SpaceTokens.s2,
        children: [
          Text('${household.name} · ${household.baseCurrency}', style: text.titleLarge),
          if (household.role == Role.owner)
            FilledButton(
              onPressed: online && !_membersBusy ? () => showInviteSheet(context) : null,
              child: Text(l.members_invite),
            ),
        ],
      ),
    );
  }

  /// Name · **Rename** and Main currency · **Change**, for an owner; the same rows without the
  /// buttons for anyone else, who is told only an owner changes them.
  Widget _details(BuildContext context, Household household, {required bool online}) {
    final l = context.l10n;
    final saveError = _saveError;
    final owner = household.role == Role.owner;
    final enabled = online && !_saving;
    return SettingsCard(
      title: l.household_detailsHeading,
      children: [
        if (saveError != null) NoticeBanner(text: writeErrorText(context, ref, saveError)),
        if (_saved) NoticeBanner(text: l.household_saved, success: true),
        SettingsRow(
          label: l.household_name,
          hint: household.name,
          control: owner
              ? OutlinedButton(
                  onPressed: enabled ? () => unawaited(_edit(household)) : null,
                  child: Text(l.household_rename),
                )
              : null,
        ),
        SettingsRow(
          label: l.household_baseCurrency,
          hint: l.household_baseCurrencyHint(
            currencyLabel(household.baseCurrency, context.localeName),
          ),
          control: owner
              ? OutlinedButton(
                  onPressed: enabled ? () => unawaited(_edit(household)) : null,
                  child: Text(l.household_change),
                )
              : null,
        ),
        if (!owner) Hint(l.household_ownerOnlyEdit),
        SettingsRow(
          label: l.nav_categories,
          control: _OpenButton(
            label: l.nav_categories,
            onPressed: () => context.go('/more/categories'),
          ),
        ),
        SettingsRow(
          label: l.household_rulesLink,
          control: _OpenButton(
            label: l.household_rulesLink,
            onPressed: () => showRulesScreen(context),
          ),
        ),
      ],
    );
  }

  Widget _members(
    BuildContext context,
    Snapshot<List<Member>> snapshot, {
    required Household household,
    required String myMembershipId,
    required bool isOwner,
    required bool online,
    required bool showStale,
  }) {
    final l = context.l10n;
    final error = _membersError;
    final count = snapshot.data?.length;
    return SettingsCard(
      title: l.members_heading,
      action: count == null
          ? null
          : Text(
              count == 1 ? l.members_count_one : l.members_count_many('$count'),
              style: Theme.of(context).textTheme.bodySmall?.copyWith(color: context.colors.ink3),
            ),
      children: [
        if (error != null) ...[
          NoticeBanner(text: writeErrorText(context, ref, error)),
          const SizedBox(height: SpaceTokens.s2),
        ],
        SnapshotView(
          snapshot: snapshot,
          onRetry: () => unawaited(ref.read(membersProvider.notifier).refresh()),
          builder: (context, members, stale) => Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              if (showStale) ?stale,
              for (final (index, member) in members.indexed) ...[
                if (index > 0) Divider(height: 1, color: context.colors.line),
                _MemberRow(
                  member: member,
                  householdCurrency: household.baseCurrency,
                  mine: member.id == myMembershipId,
                  controls: controlsFor(
                    member,
                    myMembershipId: myMembershipId,
                    iAmOwner: isOwner,
                    all: members,
                  ),
                  enabled: online && !_membersBusy,
                  onRole: (role) => _changeRole(member, role),
                  onRemove: () => _remove(member),
                  onLeave: () => _leave(member),
                ),
              ],
            ],
          ),
        ),
      ],
    );
  }
}

/// The three roles, one fact each, in the web's words.
class _RolesCard extends StatelessWidget {
  const _RolesCard();

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    return SettingsCard(
      title: l.household_roles_heading,
      children: [
        for (final role in Role.values)
          SettingsRow(label: roleLabel(l, role), hint: roleFact(l, role)),
      ],
    );
  }
}

/// The role-change confirm's heading (`members.roleHeading.VIEWER` …): *Make Sam a viewer?*
String roleChangeHeading(AppLocalizations l, Role role, String name) => switch (role) {
  Role.owner => l.members_roleHeading_OWNER(name),
  Role.member => l.members_roleHeading_MEMBER(name),
  Role.viewer => l.members_roleHeading_VIEWER(name),
};

/// What the new role may do, in one line: *Viewers can see everything but can't change anything.*
String roleChangeMessage(AppLocalizations l, Role role) => switch (role) {
  Role.owner => l.members_roleMessage_OWNER,
  Role.member => l.members_roleMessage_MEMBER,
  Role.viewer => l.members_roleMessage_VIEWER,
};

/// The confirm button: *Make viewer*.
String roleChangeAction(AppLocalizations l, Role role) => switch (role) {
  Role.owner => l.members_roleConfirm_OWNER,
  Role.member => l.members_roleConfirm_MEMBER,
  Role.viewer => l.members_roleConfirm_VIEWER,
};

/// A role's one-line fact (`role.OWNER.fact` …): *Everything, plus people.*
String roleFact(AppLocalizations l, Role role) => switch (role) {
  Role.owner => l.role_OWNER_fact,
  Role.member => l.role_MEMBER_fact,
  Role.viewer => l.role_VIEWER_fact,
};

/// The household's name and main currency, in one form: Save sends both (`PUT
/// /api/households/current`), Cancel sends nothing.
class _EditDialog extends StatefulWidget {
  const _EditDialog({required this.household});

  final Household household;

  @override
  State<_EditDialog> createState() => _EditDialogState();
}

class _EditDialogState extends State<_EditDialog> {
  final _form = GlobalKey<FormState>();
  late final _name = TextEditingController(text: widget.household.name);
  late String _currency = widget.household.baseCurrency;

  @override
  void dispose() {
    _name.dispose();
    super.dispose();
  }

  void _done() {
    if (!(_form.currentState?.validate() ?? false)) return;
    Navigator.of(context).pop((name: _name.text, baseCurrency: _currency));
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    return AlertDialog(
      title: Text(l.household_detailsHeading),
      scrollable: true,
      content: Form(
        key: _form,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            TextFormField(
              controller: _name,
              maxLength: 100,
              buildCounter: nearLimitCounter,
              autocorrect: false,
              decoration: InputDecoration(labelText: l.household_name),
              validator: (value) => (value ?? '').trim().isEmpty ? l.validation_required : null,
            ),
            const SizedBox(height: SpaceTokens.s3),
            ChoiceField(
              value: _currency,
              label: l.household_baseCurrency,
              hint: l.household_baseCurrencyFieldHint,
              choices: [
                for (final code in currencyChoices(_currency))
                  (value: code, label: currencyLabel(code, context.localeName), ltr: true),
              ],
              onChanged: (value) => setState(() => _currency = value ?? _currency),
            ),
          ],
        ),
      ),
      actions: [
        TextButton(onPressed: () => Navigator.of(context).pop(), child: Text(l.common_cancel)),
        FilledButton(onPressed: _done, child: Text(l.common_save)),
      ],
    );
  }
}

class _MemberRow extends StatelessWidget {
  const _MemberRow({
    required this.member,
    required this.householdCurrency,
    required this.mine,
    required this.controls,
    required this.enabled,
    required this.onRole,
    required this.onRemove,
    required this.onLeave,
  });

  final Member member;
  final String householdCurrency;
  final bool mine;
  final MemberControls controls;
  final bool enabled;
  final ValueChanged<Role> onRole;
  final VoidCallback onRemove;
  final VoidCallback onLeave;

  /// "Sees EUR · €, in Deutsch (Deutschland)", only where the member's own choice differs from
  /// the household's currency or names a language.
  String? _sees(BuildContext context) {
    final l = context.l10n;
    final currency = member.displayCurrency;
    final locale = member.locale;
    final ownCurrency = currency != null && currency != householdCurrency
        ? currencyLabel(currency, context.localeName)
        : null;
    final language = locale == null ? null : (localeEndonyms[locale] ?? locale);
    return switch ((ownCurrency, language)) {
      (final String c, final String lang) => l.members_seesBoth(c, lang),
      (final String c, null) => l.members_seesCurrency(c),
      (null, final String lang) => l.members_seesLanguage(lang),
      (null, null) => null,
    };
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final joined = DateFormat.yMMMd(context.localeName).format(member.joinedAt.toLocal());
    final sees = _sees(context);
    final destructive = OutlinedButton.styleFrom(
      foregroundColor: c.negative,
      side: BorderSide(color: c.negative),
    );
    final chip = _RoleChip(role: member.role);
    return Padding(
      padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s3),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              PayeeAvatar(name: member.displayName),
              const SizedBox(width: SpaceTokens.s3),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      mine ? '${member.displayName} ${l.members_you}' : member.displayName,
                      style: text.titleMedium,
                    ),
                    Text(
                      '${member.email} · ${l.members_joined(joined)}',
                      style: text.bodySmall?.copyWith(color: c.ink3),
                    ),
                    if (sees != null) Text(sees, style: text.bodySmall?.copyWith(color: c.ink3)),
                  ],
                ),
              ),
            ],
          ),
          const SizedBox(height: SpaceTokens.s2),
          Wrap(
            spacing: SpaceTokens.s2,
            runSpacing: SpaceTokens.s2,
            crossAxisAlignment: WrapCrossAlignment.center,
            children: switch (controls) {
              MemberControls.manage => [
                // The chip opens the role menu: an owner changes somebody else's role from it.
                PopupMenuButton<Role>(
                  tooltip: l.members_roleFor(member.displayName),
                  enabled: enabled,
                  initialValue: member.role,
                  onSelected: onRole,
                  itemBuilder: (_) => [
                    for (final role in Role.values)
                      PopupMenuItem(value: role, child: Text(roleLabel(l, role))),
                  ],
                  child: ConstrainedBox(
                    constraints: const BoxConstraints(minHeight: SizeTokens.touch),
                    child: Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        chip,
                        const SizedBox(width: SpaceTokens.s1),
                        BoIcon(BoIcons.chevD, size: SizeTokens.chipIcon, color: c.ink2),
                      ],
                    ),
                  ),
                ),
                OutlinedButton(
                  style: destructive,
                  onPressed: enabled ? onRemove : null,
                  child: Text(l.members_remove),
                ),
              ],
              MemberControls.leave => [
                chip,
                OutlinedButton(
                  style: destructive,
                  onPressed: enabled ? onLeave : null,
                  child: Text(l.members_leave),
                ),
              ],
              MemberControls.soleOwner => [chip, Hint(l.members_soleOwner)],
              MemberControls.none => [chip],
            },
          ),
        ],
      ),
    );
  }
}

/// A role as a chip: brand for an owner, the neutral info tone otherwise.
class _RoleChip extends StatelessWidget {
  const _RoleChip({required this.role});

  final Role role;

  @override
  Widget build(BuildContext context) => StatusChip(
    tone: roleTone(role),
    icon: role == Role.viewer ? BoIcons.eye : null,
    label: roleLabel(context.l10n, role),
  );
}

/// A row's way into another page: the design's chevron, turned for a right-to-left layout.
class _OpenButton extends StatelessWidget {
  const _OpenButton({required this.label, required this.onPressed});

  final String label;
  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) => IconButton(
    tooltip: label,
    onPressed: onPressed,
    icon: Transform.flip(
      flipX: Directionality.of(context) == TextDirection.rtl,
      child: const BoIcon(BoIcons.chevR, size: 20),
    ),
  );
}
