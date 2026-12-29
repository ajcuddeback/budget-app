import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/routing/router.dart';

/// Back to the connect screen's choices — sign in, join, set up — from any one of them.
class BackToConnect extends StatelessWidget {
  const BackToConnect({super.key});

  @override
  Widget build(BuildContext context) => BackButton(onPressed: () => context.go(Routes.connect));
}
