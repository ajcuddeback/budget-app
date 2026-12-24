import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// The one write a bill or paycheck sheet sends: [busy] while it runs, closed with the notice on
/// success, and on a refusal kept open with it in [failure]. A `409` means the screens
/// behind are out of date, so every screen showing a figure asks again.
mixin SheetWrite<T extends ConsumerStatefulWidget> on ConsumerState<T> {
  bool busy = false;
  AppError? failure;

  /// Sends [send], whose answer is the notice the sheet pops with. [onRefused] sees the refusal
  /// first, for a sheet that has more to do about one.
  Future<void> write(
    Future<String> Function() send, {
    void Function(AppError error)? onRefused,
  }) async {
    setState(() {
      busy = true;
      failure = null;
    });
    try {
      final said = await send();
      if (mounted) Navigator.of(context).pop(said);
    } on AppError catch (error) {
      onRefused?.call(error);
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => failure = error);
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }
}
