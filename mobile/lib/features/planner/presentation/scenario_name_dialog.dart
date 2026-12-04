import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter/services.dart' show LengthLimitingTextInputFormatter;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// Asks for a scenario's name: *New scenario*, *Rename scenario* or *Duplicate scenario*.
///
/// [submit] makes the write and returns what went wrong, or null; the dialog stays open on a refusal
/// and says it in words from the problem's code (a name already taken, the 10-scenario limit), and
/// closes with true on success. A name is 1 to 80 characters, trimmed (the server's rule).
class ScenarioNameDialog extends ConsumerStatefulWidget {
  const ScenarioNameDialog({
    required this.title,
    required this.initial,
    required this.confirm,
    required this.submit,
    super.key,
  });

  final String title;
  final String initial;
  final String confirm;
  final Future<AppError?> Function(String name) submit;

  @override
  ConsumerState<ScenarioNameDialog> createState() => _ScenarioNameDialogState();
}

class _ScenarioNameDialogState extends ConsumerState<ScenarioNameDialog> {
  final _form = GlobalKey<FormState>();
  late final _name = TextEditingController(text: widget.initial);
  AppError? _error;
  bool _busy = false;

  @override
  void dispose() {
    _name.dispose();
    super.dispose();
  }

  Future<void> _go() async {
    if (_busy || !(_form.currentState?.validate() ?? false)) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    final failure = await widget.submit(_name.text.trim());
    if (!mounted) return;
    if (failure == null) {
      Navigator.of(context).pop(true);
    } else {
      setState(() {
        _error = failure;
        _busy = false;
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final error = _error;
    return AlertDialog(
      title: Text(widget.title),
      content: SingleChildScrollView(
        child: Form(
          key: _form,
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              if (error != null) ...[
                NoticeBanner(
                  icon: Icons.error_outline,
                  text: writeErrorText(context, ref.watch(reachabilityProvider), error),
                ),
                const SizedBox(height: 12),
              ],
              TextFormField(
                controller: _name,
                autofocus: true,
                inputFormatters: [LengthLimitingTextInputFormatter(80)],
                textCapitalization: TextCapitalization.sentences,
                decoration: InputDecoration(labelText: l.planner_name),
                validator: (value) {
                  final text = (value ?? '').trim();
                  return text.isEmpty || text.length > 80 ? l.validation_required : null;
                },
                onFieldSubmitted: (_) => _go(),
              ),
            ],
          ),
        ),
      ),
      actions: [
        TextButton(
          onPressed: _busy ? null : () => Navigator.of(context).pop(false),
          child: Text(l.common_cancel),
        ),
        FilledButton(onPressed: _busy ? null : _go, child: Text(widget.confirm)),
      ],
    );
  }
}
