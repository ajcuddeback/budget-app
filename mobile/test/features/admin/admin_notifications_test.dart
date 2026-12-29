import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/harness.dart';
import '../household/helpers.dart';

/// Admin → Notifications on the phone (ADR-0074): the switch, and the list of hosts on the home
/// network, sent whole each time it changes.
void main() {
  testWidgets('adds a host on the home network by sending the whole new list', (tester) async {
    final (server, _) = await openFromMore(tester, 'Admin');
    await openOptionalFeatures(tester);
    final sent = <Object?>[];
    server.intercept = (method, uri, body) {
      if (method == 'PATCH' && uri.path == '/api/admin/settings') {
        sent.add(body);
        return (status: 409, body: {'code': 'stale-version'});
      }
      return null;
    };

    await revealIn(
      tester,
      find.text('Only these addresses on your own network can receive notifications.'),
    );
    expect(find.text('None listed.'), findsOneWidget);
    await tester.enterText(find.widgetWithText(TextField, 'Address on your network'), ' ntfy.lan ');
    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Add'));

    expect(sent, hasLength(1));
    expect((sent.single! as Map<String, Object?>)['notificationsLanHosts'], ['ntfy.lan']);
  });
}
