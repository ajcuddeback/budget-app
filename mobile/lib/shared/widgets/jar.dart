import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/shared/figures.dart';
import 'package:budget_owl/shared/widgets/bo_icon.dart';
import 'package:material_ui/material_ui.dart';

/// Home's envelope strip, or a Budget envelope card.
enum JarSize {
  sm(SizeTokens.jarSmW, SizeTokens.jarSmH),
  lg(SizeTokens.jarLgW, SizeTokens.jarLgH);

  JarSize(this.width, this.height);

  final double width;
  final double height;
}

/// `full` down to `low` by what is left; `over` past the plan; `unset` with no amount.
enum JarState { full, part, low, empty, over, unset }

/// Under a fifth left is low: the liquid turns `jarLow`, a second cue beside the figure.
const double _low = 0.2;

/// What the jar draws for an envelope's `remaining` of its `amount`: the web's `jarLevel`.
({JarState state, double fill}) jarLevel(String remaining, String amount) {
  final fraction = amountFraction(remaining, amount);
  if (fraction == null) return (state: JarState.unset, fill: 0);
  if (fraction < 0) return (state: JarState.over, fill: 0);
  final fill = fraction > 1 ? 1.0 : fraction;
  final state = fill == 0
      ? JarState.empty
      : fill >= 1
      ? JarState.full
      : fill < _low
      ? JarState.low
      : JarState.part;
  return (state: state, fill: fill);
}

/// An envelope as a jar (envelopes.md, *The jar*): full means untouched, empty means spent. Over
/// the plan it holds no liquid and shows an outline and the alert icon; with no amount it is an
/// empty glass with a dashed edge. The liquid rises once, when the jar is first built, and not at
/// all when the platform asks for no animations. Decorative: the figure beside it carries the
/// meaning, so it is excluded from semantics. It grows with the text scale, as on the web.
class Jar extends StatefulWidget {
  const Jar({required this.remaining, required this.amount, this.size = JarSize.lg, super.key});

  /// The envelope's `remaining`, a wire amount.
  final String remaining;

  /// The envelope's `amount`, a wire amount.
  final String amount;
  final JarSize size;

  @override
  State<Jar> createState() => _JarState();
}

class _JarState extends State<Jar> with SingleTickerProviderStateMixin {
  late final AnimationController _rise = AnimationController(
    vsync: this,
    duration: MotionTokens.slow,
  );
  late final Animation<double> _risen = CurvedAnimation(
    parent: _rise,
    curve: MotionTokens.easeGentle,
  );
  bool _started = false;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (_started) return;
    _started = true;
    if (MediaQuery.disableAnimationsOf(context)) {
      _rise.value = 1;
    } else {
      _rise.forward();
    }
  }

  @override
  void dispose() {
    _rise.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final level = jarLevel(widget.remaining, widget.amount);
    final scale = MediaQuery.textScalerOf(context);
    final size = Size(scale.scale(widget.size.width), scale.scale(widget.size.height));
    // Keeps its own size where a parent would stretch it (a list, a stretched column).
    return Align(
      alignment: AlignmentDirectional.centerStart,
      widthFactor: 1,
      heightFactor: 1,
      child: ExcludeSemantics(
        child: CustomPaint(
          size: size,
          painter: _JarPainter(level: level, colors: c, risen: _risen),
          child: SizedBox.fromSize(
            size: size,
            child: level.state == JarState.over
                ? Center(
                    child: BoIcon(BoIcons.alert, size: size.width / 2.5, color: c.jarOver),
                  )
                : null,
          ),
        ),
      ),
    );
  }
}

class _JarPainter extends CustomPainter {
  _JarPainter({required this.level, required this.colors, required this.risen})
    : super(repaint: risen);

  final ({JarState state, double fill}) level;
  final ColorTokens colors;
  final Animation<double> risen;

  @override
  void paint(Canvas canvas, Size size) {
    final glass = RRect.fromRectAndRadius(
      Offset.zero & size,
      const Radius.circular(RadiusTokens.md),
    );
    switch (level.state) {
      case JarState.over:
        canvas
          ..drawRRect(glass, Paint()..color = colors.negativeSoft)
          ..drawRRect(
            glass.deflate(SizeTokens.jarEdge / 2),
            Paint()
              ..color = colors.jarOver
              ..style = PaintingStyle.stroke
              ..strokeWidth = SizeTokens.jarEdge,
          );
      case JarState.unset:
        _dashed(canvas, glass.deflate(SizeTokens.jarEdge / 2));
      case JarState.full || JarState.part || JarState.low || JarState.empty:
        canvas.drawRRect(glass, Paint()..color = colors.jarTrack);
        if (level.fill == 0) return;
        final low = level.state == JarState.low;
        final height = (size.height * level.fill * risen.value).clamp(0.0, size.height);
        final top = size.height - height;
        canvas
          ..save()
          ..clipRRect(glass)
          ..drawRect(
            Rect.fromLTRB(0, top, size.width, size.height),
            Paint()..color = low ? colors.jarLow : colors.jarFill,
          )
          ..drawRect(
            Rect.fromLTRB(0, top, size.width, top + SpaceTokens.s1),
            Paint()..color = low ? colors.jarLow : colors.jarFillTop,
          )
          ..restore();
    }
  }

  void _dashed(Canvas canvas, RRect edge) {
    final paint = Paint()
      ..color = colors.lineStrong
      ..style = PaintingStyle.stroke
      ..strokeWidth = SizeTokens.jarEdge;
    const dash = SpaceTokens.s1 + SpaceTokens.s1 / 2;
    for (final metric in (Path()..addRRect(edge)).computeMetrics()) {
      for (var at = 0.0; at < metric.length; at += dash * 2) {
        canvas.drawPath(metric.extractPath(at, at + dash), paint);
      }
    }
  }

  @override
  bool shouldRepaint(_JarPainter old) => old.level != level || old.colors != colors;
}
