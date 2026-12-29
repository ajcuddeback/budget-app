import 'package:budget_owl/core/config/app_version.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/admin/data/admin_repository.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// This app's version, and the server's for its administrator.
///
/// The server's version comes from the administrator-only `GET /api/admin/instance`, never from
/// the public `/api/meta`, which names no build (ADR-0042). Anybody else sees this app's alone.
class AboutScreen extends ConsumerWidget {
  const AboutScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final admin = ref.watch(signedInProvider)?.user.instanceAdmin ?? false;
    return Screen(
      title: l.more_about,
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          ListTile(
            leading: const Icon(Icons.phone_iphone_outlined),
            title: Text(l.more_appVersion),
            subtitle: Text(ref.watch(appVersionProvider)),
          ),
          if (admin) const _ServerVersion(),
        ],
      ),
    );
  }
}

/// The server's version, as its administrator's console reads it. Nothing until it has answered.
class _ServerVersion extends ConsumerWidget {
  const _ServerVersion();

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final version = ref.watch(instanceProvider.select((s) => s.data?.version));
    if (version == null) return const SizedBox.shrink();
    return ListTile(
      leading: const Icon(Icons.dns_outlined),
      title: Text(context.l10n.more_serverVersion),
      subtitle: Text(version),
    );
  }
}
