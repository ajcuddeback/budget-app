import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:url_launcher/url_launcher.dart';

/// Opens a pay address in the phone's **own browser**, never an in-app web view
/// (bills-and-income.md, "Where to pay"). A provider so a test can watch what would be opened.
final payLinkOpenerProvider = Provider<Future<void> Function(Uri)>(
  (_) =>
      (uri) => launchUrl(uri, mode: LaunchMode.externalApplication),
);

/// The address as a [Uri], or null for anything but `https` or `http` with a host. The server
/// already refuses the rest; this is the second look before the address leaves the app.
Uri? payLinkUri(String? url) {
  if (url == null) return null;
  final uri = Uri.tryParse(url);
  if (uri == null || !(uri.isScheme('https') || uri.isScheme('http')) || uri.host.isEmpty) {
    return null;
  }
  return uri;
}

/// "Where to pay" on a bill or debt sheet. The server decides what it accepts; this only saves a
/// round trip for an address that is plainly not one.
class PayUrlField extends StatelessWidget {
  const PayUrlField({required this.controller, super.key});

  final TextEditingController controller;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    return TextFormField(
      controller: controller,
      keyboardType: TextInputType.url,
      autocorrect: false,
      enableSuggestions: false,
      maxLength: 2048,
      decoration: InputDecoration(
        labelText: l.bills_payUrl,
        helperText: l.bills_payUrlHint,
        helperMaxLines: 3,
        counterText: '',
      ),
      validator: (value) {
        final text = (value ?? '').trim();
        return text.isEmpty || payLinkUri(text) != null ? null : l.bills_payUrlInvalid;
      },
    );
  }
}

/// "Pay at tesla.com ↗". The visible text is the host the server reports, never the address.
class PayLink extends ConsumerWidget {
  const PayLink({required this.url, required this.host, super.key});

  final String? url;
  final String? host;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final uri = payLinkUri(url);
    final shown = host;
    if (uri == null || shown == null || shown.isEmpty) return const SizedBox.shrink();
    return Align(
      alignment: AlignmentDirectional.centerStart,
      child: TextButton(
        style: TextButton.styleFrom(padding: EdgeInsetsDirectional.zero),
        onPressed: () => ref.read(payLinkOpenerProvider)(uri),
        child: Text(context.l10n.bills_payAt(shown)),
      ),
    );
  }
}
