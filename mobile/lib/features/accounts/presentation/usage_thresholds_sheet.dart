import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/data/credit_usage.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// **Usage notes** (#31 part 2): when the app says a card is getting full, for everyone in the
/// household. Three whole percentages, each above the last, and a switch — the web's dialog. The
/// server checks the order again and names the field it refuses.
class UsageThresholdsSheet extends ConsumerStatefulWidget {
  const UsageThresholdsSheet({required this.thresholds, super.key});

  final UsageThresholds thresholds;

  @override
  ConsumerState<UsageThresholdsSheet> createState() => _UsageThresholdsSheetState();
}

class _UsageThresholdsSheetState extends ConsumerState<UsageThresholdsSheet> {
  static final RegExp _whole = RegExp(r'^[0-9]{1,3}$');

  final _form = GlobalKey<FormState>();
  late bool _on = widget.thresholds.warningsOn;
  late final _note = TextEditingController(text: '${widget.thresholds.notePercent}');
  late final _warning = TextEditingController(text: '${widget.thresholds.warningPercent}');
  late final _high = TextEditingController(text: '${widget.thresholds.highPercent}');
  AppError? _error;
  bool _busy = false;

  @override
  void dispose() {
    _note.dispose();
    _warning.dispose();
    _high.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    if (!(_form.currentState?.validate() ?? false)) return;
    final l = context.l10n;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref
          .read(cardUsageWriterProvider)
          .setThresholds(
            UsageThresholds(
              warningsOn: _on,
              notePercent: int.parse(_note.text.trim()),
              warningPercent: int.parse(_warning.text.trim()),
              highPercent: int.parse(_high.text.trim()),
            ),
          );
      if (mounted) Navigator.of(context).pop(l.creditUsage_levelsSaved);
    } on AppError catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  String? _problem(String? typed) {
    final value = typed?.trim() ?? '';
    final whole = _whole.hasMatch(value) ? int.parse(value) : 0;
    return whole >= 1 && whole <= 100 ? null : context.l10n.creditUsage_levelsHint;
  }

  Widget _field(TextEditingController controller, String label) => Padding(
    padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s4),
    child: TextFormField(
      controller: controller,
      keyboardType: TextInputType.number,
      inputFormatters: [FilteringTextInputFormatter.digitsOnly],
      autocorrect: false,
      decoration: InputDecoration(labelText: label),
      validator: _problem,
    ),
  );

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    return SheetFrame(
      title: l.creditUsage_levelsTitle,
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        Text(l.creditUsage_levelsLede),
        CheckboxListTile(
          value: _on,
          contentPadding: EdgeInsetsDirectional.zero,
          controlAffinity: ListTileControlAffinity.leading,
          title: Text(l.creditUsage_levelsOn),
          onChanged: _busy ? null : (value) => setState(() => _on = value ?? true),
        ),
        _field(_note, l.creditUsage_notePercent),
        _field(_warning, l.creditUsage_warningPercent),
        _field(_high, l.creditUsage_highPercent),
        Text(l.creditUsage_levelsHint, style: Theme.of(context).textTheme.bodySmall),
        fieldGap,
        FilledButton(
          onPressed: _busy || !online ? null : _save,
          child: Text(_busy ? l.common_saving : l.common_save),
        ),
        const OfflineNote(),
      ],
    );
  }
}
