import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/session/current_user.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/devices/data/devices.dart';
import 'package:budget_owl/features/household/presentation/section_card.dart';
import 'package:budget_owl/shared/widgets/bo_icon.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/status_chip.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';

/// Where the member is signed in, each revocable (authentication-and-households.md, Devices).
///
/// **This phone is marked**, and signing it out is the session's sign-out: `POST /api/auth/logout`
/// and then the wipe, whether or not the server answered. Another device is revoked with `DELETE`,
/// which ends it on its very next request.
///
/// **An owner also sees every other member's devices** and can sign any one out, without a
/// prompt: it is never this phone.
class DevicesScreen extends ConsumerStatefulWidget {
  const DevicesScreen({super.key});

  @override
  ConsumerState<DevicesScreen> createState() => _DevicesScreenState();
}

class _DevicesScreenState extends ConsumerState<DevicesScreen> {
  String? _busyId;
  AppError? _error;
  bool _revoked = false;
  AppError? _householdError;
  bool _householdRevoked = false;

  Future<void> _signOut(Device device) async {
    final l = context.l10n;
    if (device.current) {
      final confirmed = await confirmAction(
        context,
        heading: l.devices_confirmHeadingPhone,
        message: l.devices_confirmMessagePhone,
        action: l.devices_signOutHere,
        destructive: true,
      );
      if (confirmed) await ref.read(sessionProvider.notifier).signOut();
      return;
    }
    setState(() {
      _busyId = device.id;
      _error = null;
      _revoked = false;
    });
    try {
      await revokeDevice(ref, device);
      if (mounted) setState(() => _revoked = true);
    } on AppError catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busyId = null);
    }
  }

  Future<void> _signOutMember(Device device) async {
    setState(() {
      _busyId = device.id;
      _householdError = null;
      _householdRevoked = false;
    });
    try {
      await revokeMemberDevice(ref, device);
      if (mounted) setState(() => _householdRevoked = true);
    } on AppError catch (error) {
      if (mounted) setState(() => _householdError = error);
    } finally {
      if (mounted) setState(() => _busyId = null);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final snapshot = ref.watch(devicesProvider);
    final online = canWriteNow(ref);
    final error = _error;
    final membership = ref.watch(signedInProvider)?.membership;
    return Screen(
      title: l.devices_title,
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(l.devices_lede),
          if (_revoked) Gutter(child: NoticeBanner(text: l.devices_revoked, success: true)),
          if (error != null) Gutter(child: NoticeBanner(text: context.errorMessage(error))),
          SnapshotView(
            snapshot: snapshot,
            onRetry: () => ref.read(devicesProvider.notifier).refresh(),
            builder: (context, devices, stale) => Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                if (stale != null) Gutter(child: stale),
                SettingsCard(
                  title: l.devices_heading,
                  children: [
                    if (devices.isEmpty) Hint(l.devices_empty),
                    for (final (index, device) in devices.indexed) ...[
                      if (index > 0) Divider(height: 1, color: context.colors.line),
                      _DeviceRow(
                        device: device,
                        busy: _busyId == device.id,
                        online: online,
                        onSignOut: () => _signOut(device),
                      ),
                    ],
                  ],
                ),
                const Gutter(child: OfflineNote()),
              ],
            ),
          ),
          if (membership?.role == Role.owner)
            _household(context, myMembershipId: membership!.membershipId, online: online),
        ],
      ),
    );
  }

  /// Every other member's devices, for an owner. Their own are the list above, not repeated.
  Widget _household(BuildContext context, {required String myMembershipId, required bool online}) {
    final l = context.l10n;
    final error = _householdError;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Overline(l.devices_householdHeading),
        Lede(l.devices_householdLede),
        if (_householdRevoked) Gutter(child: NoticeBanner(text: l.devices_revoked, success: true)),
        if (error != null) Gutter(child: NoticeBanner(text: context.errorMessage(error))),
        SnapshotView(
          snapshot: ref.watch(householdDevicesProvider),
          onRetry: () => ref.read(householdDevicesProvider.notifier).refresh(),
          builder: (context, members, stale) {
            final others = [
              for (final member in members)
                if (member.memberId != myMembershipId) member,
            ];
            return Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                if (stale != null) Gutter(child: stale),
                if (others.isEmpty) Lede(l.devices_householdEmpty),
                for (final member in others)
                  SettingsCard(
                    title: member.displayName,
                    action: StatusChip(
                      tone: roleTone(member.role),
                      icon: member.role == Role.viewer ? BoIcons.eye : null,
                      label: roleLabel(l, member.role),
                    ),
                    children: [
                      if (member.devices.isEmpty) Hint(l.devices_empty),
                      for (final (index, device) in member.devices.indexed) ...[
                        if (index > 0) Divider(height: 1, color: context.colors.line),
                        _DeviceRow(
                          device: device,
                          busy: _busyId == device.id,
                          online: online,
                          onSignOut: () => _signOutMember(device),
                        ),
                      ],
                    ],
                  ),
              ],
            );
          },
        ),
      ],
    );
  }
}

class _DeviceRow extends StatelessWidget {
  const _DeviceRow({
    required this.device,
    required this.busy,
    required this.online,
    required this.onSignOut,
  });

  final Device device;
  final bool busy;
  final bool online;
  final VoidCallback onSignOut;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final dates = DateFormat.yMMMd(context.localeName);
    final lastUsed = device.lastUsedAt;
    return Padding(
      padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s3),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              BoIcon(device.isPhone ? BoIcons.phone : BoIcons.globe, size: 22, color: c.ink2),
              const SizedBox(width: SpaceTokens.s3),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(device.label, style: text.titleMedium),
                    Text(
                      [
                        if (device.isPhone) l.devices_kindApp else l.devices_kindSession,
                        l.devices_signedInAt(dates.format(device.createdAt.toLocal())),
                        if (lastUsed != null) l.devices_lastUsed(dates.format(lastUsed.toLocal())),
                      ].join(' · '),
                      style: text.bodySmall?.copyWith(color: c.ink3),
                    ),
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
            children: [
              if (device.current)
                StatusChip(
                  tone: ChipTone.positive,
                  label: device.isPhone ? l.devices_thisPhone : l.devices_thisDevice,
                ),
              OutlinedButton(
                // This phone can always sign itself out: the wipe needs no server.
                onPressed: busy || (!online && !device.current) ? null : onSignOut,
                child: Text(device.current ? l.devices_signOutHere : l.devices_signOut),
              ),
            ],
          ),
        ],
      ),
    );
  }
}
