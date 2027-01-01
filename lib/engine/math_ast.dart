import 'dart:math' as math;

class _Tok {
  final String t; // num | id | op
  final String raw;
  final double numVal;
  const _Tok(this.t, this.raw, [this.numVal = 0]);
}

abstract class MathNode {
  double eval(Map<String, double> vars);
}

class _NumNode extends MathNode {
  final double v;
  _NumNode(this.v);
  @override
  double eval(Map<String, double> vars) => v;
}

class _VarNode extends MathNode {
  final String name;
  _VarNode(this.name);
  @override
  double eval(Map<String, double> vars) {
    final v = vars[name];
    if (v != null && v.isFinite) return v;
    if (name == 'pi' || name == 'PI') return math.pi;
    if (name == 'e' || name == 'E') return math.e;
    return 1.0;
  }
}

class _NegNode extends MathNode {
  final MathNode a;
  _NegNode(this.a);
  @override
  double eval(Map<String, double> vars) => -a.eval(vars);
}

class _BinNode extends MathNode {
  final String op;
  final MathNode l;
  final MathNode r;
  _BinNode(this.op, this.l, this.r);
  @override
  double eval(Map<String, double> vars) {
    final lv = l.eval(vars);
    final rv = r.eval(vars);
    switch (op) {
      case '+': return lv + rv;
      case '-': return lv - rv;
      case '*': return lv * rv;
      case '/': return rv.abs() < 1e-9 ? double.nan : lv / rv;
      case '^': return math.pow(lv, rv).toDouble();
      default: return double.nan;
    }
  }
}

class _CallNode extends MathNode {
  final String fn;
  final List<MathNode> args;
  _CallNode(this.fn, this.args);
  @override
  double eval(Map<String, double> vars) {
    if (args.isEmpty) return double.nan;
    final a0 = args[0].eval(vars);
    switch (fn) {
      case 'log':
      case 'ln': return a0 > 0 ? math.log(a0) : double.nan;
      case 'log2': return a0 > 0 ? math.log(a0) / math.ln2 : double.nan;
      case 'log10': return a0 > 0 ? math.log(a0) / math.ln10 : double.nan;
      case 'exp': return math.exp(a0);
      case 'sqrt': return a0 >= 0 ? math.sqrt(a0) : double.nan;
      case 'abs': return a0.abs();
      case 'sin': return math.sin(a0);
      case 'cos': return math.cos(a0);
      case 'tan': return math.tan(a0);
      case 'floor': return a0.floorToDouble();
      case 'ceil': return a0.ceilToDouble();
      case 'round': return a0.roundToDouble();
      case 'min': return args.length >= 2 ? math.min(a0, args[1].eval(vars)) : a0;
      case 'max': return args.length >= 2 ? math.max(a0, args[1].eval(vars)) : a0;
      case 'pow': return args.length >= 2 ? math.pow(a0, args[1].eval(vars)).toDouble() : a0;
      default: return double.nan;
    }
  }
}

class MathExprEngine {
  static final Map<String, MathNode> _cache = {};

  static MathNode compile(String expr) {
    final key = expr.trim();
    final hit = _cache[key];
    if (hit != null) return hit;
    if (_cache.length >= 128) _cache.remove(_cache.keys.first);
    final node = _parse(_tokenize(key));
    _cache[key] = node;
    return node;
  }

  static double evaluate(String expr, Map<String, double> vars) {
    final v = compile(expr).eval(vars);
    return v.isFinite ? v : double.nan;
  }

  static List<_Tok> _tokenize(String s) {
    final out = <_Tok>[];
    int i = 0;
    while (i < s.length) {
      final c = s.codeUnitAt(i);
      if (c <= 32) { i++; continue; }
      if ((c >= 48 && c <= 57) || (c == 46 && i + 1 < s.length && s.codeUnitAt(i + 1) >= 48 && s.codeUnitAt(i + 1) <= 57)) {
        final start = i;
        bool dot = c == 46;
        i++;
        while (i < s.length) {
          final ch = s.codeUnitAt(i);
          if (ch >= 48 && ch <= 57) { i++; }
          else if (ch == 46 && !dot) { dot = true; i++; }
          else { break; }
        }
        out.add(_Tok('num', s.substring(start, i), double.tryParse(s.substring(start, i)) ?? 0));
        continue;
      }
      if ((c >= 65 && c <= 90) || (c >= 97 && c <= 122) || c == 95) {
        final start = i;
        i++;
        while (i < s.length) {
          final ch = s.codeUnitAt(i);
          if ((ch >= 65 && ch <= 90) || (ch >= 97 && ch <= 122) || (ch >= 48 && ch <= 57) || ch == 95) { i++; }
          else { break; }
        }
        out.add(_Tok('id', s.substring(start, i)));
        continue;
      }
      final chStr = s[i];
      if ('+-*/^(),'.contains(chStr)) out.add(_Tok('op', chStr));
      i++;
    }
    return out;
  }

  static MathNode _parse(List<_Tok> toks) {
    int pos = 0;
    _Tok? peek() => pos < toks.length ? toks[pos] : null;
    _Tok next() => toks[pos++];

    late MathNode Function() parseAddSub;
    late MathNode Function() parseMulDiv;
    late MathNode Function() parseUnary;
    late MathNode Function() parsePower;
    late MathNode Function() parsePrimary;

    parseAddSub = () {
      var left = parseMulDiv();
      while (true) {
        final tk = peek();
        if (tk != null && tk.t == 'op' && (tk.raw == '+' || tk.raw == '-')) {
          next();
          left = _BinNode(tk.raw, left, parseMulDiv());
        } else {
          break;
        }
      }
      return left;
    };

    parseMulDiv = () {
      var left = parseUnary();
      while (true) {
        final tk = peek();
        if (tk != null && tk.t == 'op' && (tk.raw == '*' || tk.raw == '/')) {
          next();
          left = _BinNode(tk.raw, left, parseUnary());
        } else if (tk != null && (tk.t == 'id' || (tk.t == 'op' && tk.raw == '('))) {
          left = _BinNode('*', left, parseUnary());
        } else {
          break;
        }
      }
      return left;
    };

    parseUnary = () {
      final tk = peek();
      if (tk != null && tk.t == 'op' && tk.raw == '-') { next(); return _NegNode(parseUnary()); }
      if (tk != null && tk.t == 'op' && tk.raw == '+') { next(); return parseUnary(); }
      return parsePower();
    };

    parsePower = () {
      var base = parsePrimary();
      final tk = peek();
      if (tk != null && tk.t == 'op' && tk.raw == '^') {
        next();
        base = _BinNode('^', base, parseUnary());
      }
      return base;
    };

    parsePrimary = () {
      final tk = peek();
      if (tk == null) return _NumNode(0);
      if (tk.t == 'num') { next(); return _NumNode(tk.numVal); }
      if (tk.t == 'id') {
        next();
        final after = peek();
        if (after != null && after.t == 'op' && after.raw == '(') {
          next();
          final args = <MathNode>[];
          if (!(peek()?.t == 'op' && peek()?.raw == ')')) {
            args.add(parseAddSub());
            while (peek()?.t == 'op' && peek()?.raw == ',') { next(); args.add(parseAddSub()); }
          }
          if (peek()?.t == 'op' && peek()?.raw == ')') next();
          return _CallNode(tk.raw, args);
        }
        return _VarNode(tk.raw);
      }
      if (tk.t == 'op' && tk.raw == '(') {
        next();
        final inner = parseAddSub();
        if (peek()?.t == 'op' && peek()?.raw == ')') next();
        return inner;
      }
      next();
      return _NumNode(0);
    };

    return parseAddSub();
  }
}
