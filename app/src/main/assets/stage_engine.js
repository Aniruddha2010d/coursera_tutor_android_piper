(function (global) {
  'use strict';

  var WIDTH = 960;
  var HEIGHT = 540;
  var themes = {
    '3b1b_slate': {
      background: '#0B1020',
      grid: 'rgba(142, 166, 210, 0.10)',
      axis: '#94A3B8',
      text: '#F8FAFC',
      muted: '#A8B4CC',
      blue: '#58C4DD',
      gold: '#F4B942',
      green: '#7EE081',
      coral: '#FF6B6B',
      violet: '#C084FC'
    },
    academic_white: {
      background: '#FFFFFF',
      grid: 'rgba(29, 78, 216, 0.07)',
      axis: '#64748B',
      text: '#0F172A',
      muted: '#64748B',
      blue: '#1D4ED8',
      gold: '#D97706',
      green: '#059669',
      coral: '#DC2626',
      violet: '#7C3AED'
    }
  };
  var expressions = new Map();
  var images = new Map();
  var staticCanvas = null;
  var staticKey = '';

  function clamp(value, low, high) {
    return Math.max(low, Math.min(high, value));
  }

  function number(value, fallback) {
    var result = Number(value);
    return Number.isFinite(result) ? result : fallback;
  }

  function safeColor(value, fallback) {
    return typeof value === 'string' && value.length <= 64 ? value : fallback;
  }

  function makeStaticLayer(themeName, title, bullet) {
    var theme = themes[themeName] || themes.academic_white;
    var key = themeName + ':' + WIDTH + ':' + HEIGHT + ':' + String(title || '') + ':' + String(bullet || '');
    if (staticCanvas && staticKey === key) return staticCanvas;
    staticCanvas = document.createElement('canvas');
    staticCanvas.width = WIDTH;
    staticCanvas.height = HEIGHT;
    staticKey = key;
    var ctx = staticCanvas.getContext('2d');
    ctx.fillStyle = theme.background;
    ctx.fillRect(0, 0, WIDTH, HEIGHT);
    ctx.strokeStyle = theme.grid;
    ctx.lineWidth = 1;
    for (var x = 0; x <= WIDTH; x += 32) {
      ctx.beginPath();
      ctx.moveTo(x + 0.5, 0);
      ctx.lineTo(x + 0.5, HEIGHT);
      ctx.stroke();
    }
    for (var y = 0; y <= HEIGHT; y += 32) {
      ctx.beginPath();
      ctx.moveTo(0, y + 0.5);
      ctx.lineTo(WIDTH, y + 0.5);
      ctx.stroke();
    }
    if (title) {
      ctx.fillStyle = theme.muted;
      ctx.font = '16px sans-serif';
      ctx.fillText(String(title).slice(0, 120), 30, 34);
    }
    if (bullet) {
      ctx.fillStyle = theme.text;
      ctx.font = '17px Georgia, serif';
      ctx.fillText(String(bullet).slice(0, 180), 30, HEIGHT - 24, WIDTH - 60);
    }
    return staticCanvas;
  }

  function tokenize(expression) {
    var tokens = [];
    var re = /\s*([0-9]*\.?[0-9]+(?:[eE][+-]?[0-9]+)?|[A-Za-z_][A-Za-z_0-9]*|[()+\-*/^,])/gy;
    var cursor = 0;
    while (cursor < expression.length) {
      re.lastIndex = cursor;
      var match = re.exec(expression);
      if (!match) return null;
      tokens.push(match[1]);
      cursor = re.lastIndex;
    }
    return tokens;
  }

  function compileExpression(source) {
    if (expressions.has(source)) return expressions.get(source);
    if (typeof source !== 'string' || source.length > 160) return null;
    var tokens = tokenize(source);
    if (!tokens) return null;
    var index = 0;
    function peek() { return tokens[index]; }
    function eat(expected) {
      if (tokens[index] !== expected) return false;
      index++;
      return true;
    }
    function primary(depth) {
      if (depth > 24) return null;
      var token = peek();
      if (eat('(')) {
        var inside = sum(depth + 1);
        return eat(')') ? inside : null;
      }
      if (token === '+' || token === '-') {
        index++;
        var operand = primary(depth + 1);
        return operand && { op: token === '+' ? 'pos' : 'neg', value: operand };
      }
      if (!token) return null;
      index++;
      if (/^(?:\d|\.)/.test(token)) return { op: 'number', value: Number(token) };
      if (eat('(')) {
        if (!/^[a-z]+$/i.test(token)) return null;
        var arg = sum(depth + 1);
        if (!arg || !eat(')') || ['sin', 'cos', 'tan', 'sqrt', 'abs', 'exp', 'log'].indexOf(token) < 0) return null;
        return { op: 'call', name: token, value: arg };
      }
      return { op: 'variable', value: token };
    }
    function power(depth) {
      var left = primary(depth + 1);
      if (eat('^')) {
        var right = power(depth + 1);
        return left && right ? { op: '^', left: left, right: right } : null;
      }
      return left;
    }
    function product(depth) {
      var node = power(depth + 1);
      while (peek() === '*' || peek() === '/') {
        var op = tokens[index++];
        var rhs = power(depth + 1);
        if (!node || !rhs) return null;
        node = { op: op, left: node, right: rhs };
      }
      return node;
    }
    function sum(depth) {
      var node = product(depth + 1);
      while (peek() === '+' || peek() === '-') {
        var op = tokens[index++];
        var rhs = product(depth + 1);
        if (!node || !rhs) return null;
        node = { op: op, left: node, right: rhs };
      }
      return node;
    }
    var tree = sum(0);
    if (index !== tokens.length) tree = null;
    expressions.set(source, tree);
    return tree;
  }

  function evaluate(node, vars) {
    if (!node) return NaN;
    if (node.op === 'number') return node.value;
    if (node.op === 'variable') {
      if (node.value === 'pi') return Math.PI;
      if (node.value === 'e') return Math.E;
      return vars && Object.prototype.hasOwnProperty.call(vars, node.value) ? Number(vars[node.value]) : NaN;
    }
    if (node.op === 'pos') return evaluate(node.value, vars);
    if (node.op === 'neg') return -evaluate(node.value, vars);
    if (node.op === 'call') {
      var value = evaluate(node.value, vars);
      return Math[node.name](value);
    }
    var left = evaluate(node.left, vars);
    var right = evaluate(node.right, vars);
    if (node.op === '+') return left + right;
    if (node.op === '-') return left - right;
    if (node.op === '*') return left * right;
    if (node.op === '/') return left / right;
    if (node.op === '^') return Math.pow(left, right);
    return NaN;
  }

  function easing(name, value) {
    var t = clamp(value, 0, 1);
    if (name === 'easeInOutCubic') return t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2;
    if (name === 'easeOutCubic') return 1 - Math.pow(1 - t, 3);
    if (name === 'easeOutBack') {
      var c = 1.70158;
      return 1 + (c + 1) * Math.pow(t - 1, 3) + c * Math.pow(t - 1, 2);
    }
    if (name === 'spring') return 1 - Math.exp(-7 * t) * Math.cos(10 * t);
    return t;
  }

  function trackProgress(track, segmentIndex, segmentFraction) {
    var start = number(track.startSeg, 0) + number(track.startFrac, 0);
    var end = number(track.endSeg, start) + number(track.endFrac, 1);
    var at = segmentIndex + clamp(segmentFraction, 0, 1);
    if (end <= start) return at >= end ? 1 : 0;
    return easing(track.easing, (at - start) / (end - start));
  }

  function lerp(from, to, progress) {
    if (typeof from === 'number' && typeof to === 'number') return from + (to - from) * progress;
    if (Array.isArray(from) && Array.isArray(to)) {
      return to.map(function (value, index) { return lerp(from[index], value, progress); });
    }
    return progress >= 1 ? to : from;
  }

  function interpolatedPrimitive(track, progress) {
    var primitive = Object.assign({}, track.primitive || track);
    delete primitive.from;
    delete primitive.to;
    if (track.from && track.to && typeof track.to === 'object' && !Array.isArray(track.to)) {
      Object.keys(track.to).forEach(function (key) {
        primitive[key] = lerp(track.from[key], track.to[key], progress);
      });
    }
    primitive._progress = progress;
    return primitive;
  }

  function formulaText(ctx, value, x, y, fill, fontSize) {
    var source = String(value || '').slice(0, 240);
    var parts = source.split(/(\^\([^)]*\)|_[^( ]+|\^\w+|_\([^)]*\))/g).filter(Boolean);
    var cursor = x;
    parts.forEach(function (part) {
      var small = part[0] === '^' || part[0] === '_';
      var text = small ? part.slice(1).replace(/^\(|\)$/g, '') : part;
      ctx.font = (small ? Math.max(12, fontSize * 0.62) : fontSize) + 'px Georgia, "Times New Roman", serif';
      ctx.fillStyle = fill;
      ctx.fillText(text, cursor, y - (part[0] === '^' ? fontSize * 0.34 : 0));
      cursor += ctx.measureText(text).width;
    });
    return cursor - x;
  }

  function renderAxes(ctx, primitive, theme, progress) {
    var x = number(primitive.x, 480);
    var y = number(primitive.y, 270);
    var width = number(primitive.width, 420);
    var height = number(primitive.height, 280);
    var color = safeColor(primitive.color, theme.axis);
    var alpha = ctx.globalAlpha;
    ctx.globalAlpha = alpha * clamp(progress, 0.03, 1);
    ctx.strokeStyle = color;
    ctx.lineWidth = 1.5;
    ctx.beginPath();
    ctx.moveTo(x - width / 2, y);
    ctx.lineTo(x - width / 2 + width * clamp(progress, 0, 1), y);
    ctx.moveTo(x, y + height / 2);
    ctx.lineTo(x, y + height / 2 - height * clamp(progress, 0, 1));
    ctx.stroke();
    var ticks = clamp(number(primitive.ticks, 8), 2, 24);
    for (var i = 1; i < ticks * clamp(progress, 0, 1); i++) {
      var tx = x - width / 2 + width * i / ticks;
      var ty = y - height / 2 + height * i / ticks;
      ctx.beginPath();
      ctx.moveTo(tx, y - 4); ctx.lineTo(tx, y + 4);
      ctx.moveTo(x - 4, ty); ctx.lineTo(x + 4, ty);
      ctx.stroke();
    }
    if (primitive.type === 'polar_grid') {
      var rings = clamp(number(primitive.rings, 5), 1, 12);
      for (var ring = 1; ring <= rings; ring++) {
        ctx.beginPath();
        ctx.arc(x, y, Math.min(width, height) * 0.5 * ring / rings, 0, Math.PI * 2);
        ctx.stroke();
      }
      var spokes = clamp(number(primitive.spokes, 12), 4, 36);
      for (var spoke = 0; spoke < spokes; spoke++) {
        var theta = Math.PI * 2 * spoke / spokes;
        ctx.beginPath();
        ctx.moveTo(x, y);
        ctx.lineTo(x + Math.cos(theta) * width / 2, y + Math.sin(theta) * height / 2);
        ctx.stroke();
      }
    }
    ctx.fillStyle = color;
    ctx.font = '14px Georgia, serif';
    ctx.fillText(String(primitive.xLabel || 'x'), x + width / 2 - 8, y - 12);
    ctx.fillText(String(primitive.yLabel || 'y'), x + 12, y - height / 2 + 12);
    ctx.globalAlpha = alpha;
  }

  function renderCurve(ctx, primitive, theme, progress, time, labParams) {
    var tree = compileExpression(String(primitive.expr || primitive.y || primitive.yExpr || ''));
    if (!tree) return;
    var morphTree = primitive.morphTo ? compileExpression(String(primitive.morphTo)) : null;
    var xTree = primitive.xExpr ? compileExpression(String(primitive.xExpr)) : null;
    var yTree = primitive.yExpr ? compileExpression(String(primitive.yExpr)) : null;
    var xMin = number(primitive.xMin, -5);
    var xMax = number(primitive.xMax, 5);
    var yMin = number(primitive.yMin, -3);
    var yMax = number(primitive.yMax, 3);
    var rect = primitive.plot || { x: 170, y: 90, width: 620, height: 360 };
    if (xMax <= xMin || yMax <= yMin) return;
    var samples = clamp(number(primitive.samples, 220), 16, 500);
    var shown = Math.ceil(samples * clamp(progress, 0, 1));
    ctx.save();
    ctx.beginPath();
    ctx.rect(rect.x, rect.y, rect.width, rect.height);
    ctx.clip();
    ctx.strokeStyle = safeColor(primitive.color, theme.blue);
    ctx.lineWidth = clamp(number(primitive.lineWidth, 3), 1, 8);
    ctx.lineJoin = 'round';
    ctx.lineCap = 'round';
    ctx.beginPath();
    var started = false;
    for (var i = 0; i <= shown; i++) {
      var parameter = xMin + (xMax - xMin) * i / samples;
      var x = xTree && yTree
        ? evaluate(xTree, Object.assign({}, labParams || {}, { x: parameter, t: time }))
        : parameter;
      var vars = Object.assign({}, labParams || {}, { x: parameter, t: time });
      var y = yTree ? evaluate(yTree, vars) : evaluate(tree, Object.assign({}, labParams || {}, { x: x, t: time }));
      if (morphTree) y = lerp(y, evaluate(morphTree, Object.assign({}, labParams || {}, { x: x, t: time })), clamp(number(primitive.morphProgress, progress), 0, 1));
      if (!Number.isFinite(y) || y < yMin - 20 || y > yMax + 20) { started = false; continue; }
      var parametric = !!(primitive.parametric || (xTree && yTree));
      var pxMin = number(parametric ? primitive.xMin : xMin, xMin);
      var pxMax = number(parametric ? primitive.xMax : xMax, xMax);
      var px = rect.x + (x - pxMin) / (pxMax - pxMin) * rect.width;
      var py = rect.y + rect.height - (y - yMin) / (yMax - yMin) * rect.height;
      if (started) ctx.lineTo(px, py); else ctx.moveTo(px, py);
      started = true;
    }
    if (primitive.area || primitive.riemann) {
      var area = primitive.area || primitive.riemann;
      var count = clamp(number(area.rectangles, 24), 2, 120);
      var width = rect.width / count;
      ctx.fillStyle = safeColor(area.color, theme.blue);
      ctx.globalAlpha = 0.22;
      for (var r = 0; r < Math.ceil(count * clamp(progress, 0, 1)); r++) {
        var sampleX = xMin + (xMax - xMin) * (r + 0.5) / count;
        var sampleY = evaluate(tree, Object.assign({}, labParams || {}, { x: sampleX, t: time }));
        if (!Number.isFinite(sampleY)) continue;
        var px = rect.x + r * width;
        var py = rect.y + rect.height - (sampleY - yMin) / (yMax - yMin) * rect.height;
        var baseY = rect.y + rect.height - (number(area.baseline, 0) - yMin) / (yMax - yMin) * rect.height;
        ctx.fillRect(px, Math.min(py, baseY), width - 1, Math.abs(baseY - py));
      }
      ctx.globalAlpha = 1;
    }
    ctx.stroke();
    ctx.restore();
    if (primitive.tangent) {
      var atX = number(primitive.tangent.x, 0);
      var atY = evaluate(tree, Object.assign({}, labParams || {}, { x: atX, t: time }));
      var slope = (
        evaluate(tree, Object.assign({}, labParams || {}, { x: atX + 0.001, t: time })) -
        evaluate(tree, Object.assign({}, labParams || {}, { x: atX - 0.001, t: time }))
      ) / 0.002;
      var tx = rect.x + (atX - xMin) / (xMax - xMin) * rect.width;
      var ty = rect.y + rect.height - (atY - yMin) / (yMax - yMin) * rect.height;
      renderVector(ctx, { x: tx, y: ty, dx: 50, dy: -slope * 18, color: primitive.tangent.color || theme.gold }, theme, progress);
    }
  }

  function renderVector(ctx, primitive, theme, progress) {
    var x1 = number(primitive.x, 0);
    var y1 = number(primitive.y, 0);
    var dx = number(primitive.dx, 0) * progress;
    var dy = number(primitive.dy, 0) * progress;
    var x2 = x1 + dx;
    var y2 = y1 + dy;
    var color = safeColor(primitive.color, theme.gold);
    var angle = Math.atan2(y2 - y1, x2 - x1);
    var tip = clamp(number(primitive.tipSize, 12), 5, 24);
    ctx.strokeStyle = color;
    ctx.fillStyle = color;
    ctx.lineWidth = clamp(number(primitive.lineWidth, 3), 1, 8);
    ctx.beginPath();
    ctx.moveTo(x1, y1);
    ctx.lineTo(x2, y2);
    ctx.stroke();
    ctx.beginPath();
    ctx.moveTo(x2, y2);
    ctx.lineTo(x2 - tip * Math.cos(angle - 0.48), y2 - tip * Math.sin(angle - 0.48));
    ctx.lineTo(x2 - tip * Math.cos(angle + 0.48), y2 - tip * Math.sin(angle + 0.48));
    ctx.closePath();
    ctx.fill();
    if (primitive.label) {
      ctx.font = '18px Georgia, serif';
      ctx.fillText(String(primitive.label), x2 + 8, y2 - 8);
    }
  }

  function renderVectorField(ctx, primitive, theme, progress, time, labParams) {
    var u = compileExpression(String(primitive.u || '0'));
    var v = compileExpression(String(primitive.v || '0'));
    if (!u || !v) return;
    var cols = clamp(number(primitive.cols, 9), 2, 20);
    var rows = clamp(number(primitive.rows, 6), 2, 14);
    var rect = primitive.plot || { x: 190, y: 90, width: 580, height: 340 };
    function fieldAt(x, y) {
      var variables = Object.assign({}, labParams || {}, { x: x, y: y, t: time });
      return [
        evaluate(u, variables),
        evaluate(v, variables)
      ];
    }
    for (var row = 0; row < rows; row++) {
      for (var col = 0; col < cols; col++) {
        var x = rect.x + rect.width * (col + 0.5) / cols;
        var y = rect.y + rect.height * (row + 0.5) / rows;
        var vector = fieldAt((col / Math.max(1, cols - 1)) * 2 - 1, (row / Math.max(1, rows - 1)) * 2 - 1);
        var dx = vector[0];
        var dy = vector[1];
        if (!Number.isFinite(dx) || !Number.isFinite(dy)) continue;
        var length = Math.hypot(dx, dy) || 1;
        var scale = number(primitive.scale, 20) / length;
        renderVector(ctx, {
          x: x, y: y, dx: dx * scale, dy: -dy * scale,
          color: safeColor(primitive.color, theme.violet),
          tipSize: 7,
          lineWidth: 1.5
        }, theme, progress);
      }
    }
    if (primitive.streamlines !== false) {
      var seedCount = clamp(number(primitive.streamlineCount, 7), 2, 12);
      var stepCount = clamp(number(primitive.streamlineSteps, 44), 8, 100);
      var visibleSteps = Math.ceil(stepCount * clamp(progress, 0, 1));
      var flowPhase = ((number(time, 0) * 0.35) % 1 + 1) % 1;
      ctx.strokeStyle = safeColor(primitive.streamlineColor, theme.blue);
      ctx.fillStyle = safeColor(primitive.streamlineColor, theme.blue);
      ctx.lineWidth = 1.5;
      ctx.globalAlpha = 0.48;
      for (var seed = 0; seed < seedCount; seed++) {
        var sx = -0.85 + 1.7 * seed / Math.max(1, seedCount - 1);
        var sy = 0;
        var fx = sx;
        var fy = sy;
        var points = [];
        ctx.beginPath();
        ctx.moveTo(rect.x + (fx + 1) * rect.width / 2, rect.y + (1 - fy) * rect.height / 2);
        for (var step = 0; step < visibleSteps; step++) {
          var direction = fieldAt(fx, fy);
          var magnitude = Math.hypot(direction[0], direction[1]);
          if (!Number.isFinite(magnitude) || magnitude < 0.0001) break;
          fx += direction[0] / magnitude * 0.035;
          fy += direction[1] / magnitude * 0.035;
          if (fx < -1 || fx > 1 || fy < -1 || fy > 1) break;
          var px = rect.x + (fx + 1) * rect.width / 2;
          var py = rect.y + (1 - fy) * rect.height / 2;
          ctx.lineTo(px, py);
          points.push([px, py]);
        }
        ctx.stroke();
        if (points.length > 1) {
          var flow = points[Math.floor(flowPhase * (points.length - 1))];
          ctx.beginPath();
          ctx.arc(flow[0], flow[1], 3, 0, Math.PI * 2);
          ctx.fill();
        }
      }
      ctx.globalAlpha = 1;
    }
  }

  function renderGeometry(ctx, primitive, theme, progress) {
    var type = primitive.shape || primitive.geometry || primitive.type;
    var x = number(primitive.x, 480);
    var y = number(primitive.y, 270);
    var w = number(primitive.width, number(primitive.radius, 60) * 2);
    var h = number(primitive.height, number(primitive.radius, 60) * 2);
    var stroke = safeColor(primitive.color, theme.violet);
    ctx.strokeStyle = stroke;
    ctx.fillStyle = safeColor(primitive.fill, type === 'dot' ? stroke : 'transparent');
    ctx.lineWidth = clamp(number(primitive.lineWidth, 2.5), 1, 8);
    ctx.beginPath();
    if (type === 'circle' || type === 'dot') {
      ctx.arc(x, y, Math.max(1, number(primitive.radius, 30) * progress), 0, Math.PI * 2);
    } else if (type === 'ellipse') {
      ctx.ellipse(x, y, w / 2 * progress, h / 2 * progress, number(primitive.rotation, 0), 0, Math.PI * 2);
    } else if (type === 'rect') {
      ctx.rect(x - w / 2, y - h / 2, w * progress, h);
    } else if (type === 'line') {
      var startX = number(primitive.x1, x);
      var startY = number(primitive.y1, y);
      ctx.moveTo(startX, startY);
      ctx.lineTo(number(primitive.x2, startX) * progress + startX * (1 - progress), number(primitive.y2, startY) * progress + startY * (1 - progress));
    } else if (type === 'polygon' && Array.isArray(primitive.points)) {
      var points = primitive.points.slice(0, 64);
      var edgeCount = Math.max(1, points.length);
      var edgeProgress = clamp(progress, 0, 1) * edgeCount;
      points.slice(0, Math.ceil(edgeProgress)).forEach(function (point, index) {
        var px = number(Array.isArray(point) ? point[0] : point.x, 0);
        var py = number(Array.isArray(point) ? point[1] : point.y, 0);
        if (index === 0) ctx.moveTo(px, py); else ctx.lineTo(px, py);
      });
      if (progress >= 1) ctx.closePath();
    } else if (type === 'arc' || type === 'angle_mark') {
      var startA = number(primitive.startAngle, 0);
      var endA = number(primitive.endAngle, type === 'arc' ? Math.PI : Math.PI / 3);
      ctx.arc(x, y, number(primitive.radius, type === 'arc' ? 60 : 40), startA, startA + (endA - startA) * progress);
    } else if (type === 'brace') {
      var braceWidth = number(primitive.width, 100);
      var braceHeight = number(primitive.height, 22);
      ctx.moveTo(x - braceWidth / 2, y);
      ctx.quadraticCurveTo(x - braceWidth / 4, y, x - braceWidth / 4, y + braceHeight / 2);
      ctx.quadraticCurveTo(x - braceWidth / 4, y + braceHeight, x, y + braceHeight);
      ctx.quadraticCurveTo(x + braceWidth / 4, y + braceHeight, x + braceWidth / 4, y + braceHeight / 2);
      ctx.quadraticCurveTo(x + braceWidth / 4, y, x + braceWidth / 2, y);
    } else {
      return;
    }
    if ((primitive.fill && primitive.fill !== 'transparent') || (type === 'dot' && primitive.fill !== 'transparent')) ctx.fill();
    ctx.stroke();
    if (primitive.glow) {
      ctx.globalAlpha = 0.13;
      ctx.fillStyle = stroke;
      ctx.beginPath();
      ctx.arc(x, y, number(primitive.radius, 12) + 12, 0, Math.PI * 2);
      ctx.fill();
      ctx.globalAlpha = 1;
    }
    if (primitive.label) {
      ctx.fillStyle = theme.text;
      ctx.font = '16px Georgia, serif';
      ctx.fillText(String(primitive.label), x + 10, y - 10);
    }
  }

  function renderChemistry(ctx, primitive, theme, progress, time) {
    if (primitive.type === 'atom_node') {
      renderGeometry(ctx, Object.assign({}, primitive, { type: 'dot', radius: number(primitive.radius, 18) * progress }), theme, 1);
      ctx.fillStyle = theme.text;
      ctx.font = 'bold 16px sans-serif';
      ctx.textAlign = 'center';
      ctx.textBaseline = 'middle';
      ctx.fillText(String(primitive.label || primitive.element || 'C'), number(primitive.x, 480), number(primitive.y, 270));
      ctx.textAlign = 'left';
      ctx.textBaseline = 'alphabetic';
      return;
    }
    if (primitive.type === 'ring') {
      var cx = number(primitive.x, 480);
      var cy = number(primitive.y, 270);
      var r = number(primitive.radius, 70) * progress;
      var count = clamp(number(primitive.vertices, 6), 3, 12);
      ctx.strokeStyle = safeColor(primitive.color, theme.green);
      ctx.lineWidth = 2.5;
      ctx.beginPath();
      for (var i = 0; i <= count; i++) {
        var angle = Math.PI * 2 * i / count - Math.PI / 2;
        var px = cx + Math.cos(angle) * r;
        var py = cy + Math.sin(angle) * r;
        if (i === 0) ctx.moveTo(px, py); else ctx.lineTo(px, py);
      }
      ctx.stroke();
      ctx.fillStyle = theme.gold;
      for (var e = 0; e < 3; e++) {
        var a = time * 0.8 + e * Math.PI * 2 / 3;
        ctx.beginPath();
        ctx.arc(cx + Math.cos(a) * (r * 0.55), cy + Math.sin(a) * (r * 0.55), 4, 0, Math.PI * 2);
        ctx.fill();
      }
      return;
    }
    if (primitive.type === 'electron_arrow') {
      var ex = number(primitive.x, 400);
      var ey = number(primitive.y, 260);
      var span = number(primitive.span, 100);
      var phase = (time % 1.8) / 1.8;
      ctx.strokeStyle = safeColor(primitive.color, theme.violet);
      ctx.globalAlpha = clamp(progress, 0, 1);
      ctx.beginPath();
      ctx.moveTo(ex, ey);
      ctx.bezierCurveTo(ex + span * 0.3, ey - 45, ex + span * 0.7, ey + 45, ex + span, ey);
      ctx.stroke();
      ctx.fillStyle = theme.gold;
      ctx.beginPath();
      ctx.arc(ex + span * phase, ey + Math.sin(phase * Math.PI * 2) * 18, 5, 0, Math.PI * 2);
      ctx.fill();
      ctx.globalAlpha = 1;
      return;
    }
    if (primitive.type === 'bond') {
      var x1 = number(primitive.x1, number(primitive.x, 0));
      var y1 = number(primitive.y1, number(primitive.y, 0));
      var x2 = number(primitive.x2, x1 + 80);
      var y2 = number(primitive.y2, y1);
      var dx = x2 - x1;
      var dy = y2 - y1;
      var length = Math.hypot(dx, dy) || 1;
      var nx = -dy / length * 4;
      var ny = dx / length * 4;
      var kind = primitive.bond || primitive.order || 'single';
      var lines = kind === 'triple' || kind === 3 ? [-1, 0, 1] :
        (kind === 'double' || kind === 2 ? [-0.7, 0.7] : [0]);
      ctx.strokeStyle = safeColor(primitive.color, theme.text);
      ctx.lineWidth = 2.5;
      if (kind === 'dash') ctx.setLineDash([6, 5]);
      ctx.beginPath();
      lines.forEach(function (offset) {
        ctx.moveTo(x1 + nx * offset, y1 + ny * offset);
        ctx.lineTo(x1 + (x2 - x1) * progress + nx * offset, y1 + (y2 - y1) * progress + ny * offset);
      });
      ctx.stroke();
      ctx.setLineDash([]);
      if (kind === 'wedge') {
        ctx.fillStyle = safeColor(primitive.color, theme.text);
        ctx.beginPath();
        ctx.moveTo(x1, y1);
        ctx.lineTo(x2, y2 - 7);
        ctx.lineTo(x2, y2 + 7);
        ctx.closePath();
        ctx.fill();
      }
      return;
    }
    renderGeometry(ctx, Object.assign({}, primitive, { type: 'line' }), theme, progress);
  }

  function renderEquation(ctx, primitive, theme, progress) {
    var parts = Array.isArray(primitive.parts) ? primitive.parts : [{ text: primitive.text || '' }];
    var x = number(primitive.x, 100);
    var y = number(primitive.y, 270);
    var size = clamp(number(primitive.fontSize, 32), 14, 56);
    var rowWidth = 0;
    parts.slice(0, 40).forEach(function (part, index) {
      if (index / Math.max(1, parts.length) > progress) return;
      var partWidth = formulaText(ctx, part.text, x + rowWidth, y, safeColor(part.color, theme.text), size);
      if (part.kind === 'fraction' && part.numerator != null) {
        var width = Math.max(30, partWidth);
        ctx.strokeStyle = safeColor(part.color, theme.text);
        ctx.beginPath();
        ctx.moveTo(x + rowWidth, y + 5);
        ctx.lineTo(x + rowWidth + width, y + 5);
        ctx.stroke();
        formulaText(ctx, part.numerator, x + rowWidth, y - 10, safeColor(part.color, theme.text), size * 0.72);
        formulaText(ctx, part.denominator, x + rowWidth, y + 26, safeColor(part.color, theme.text), size * 0.72);
        partWidth = width;
      }
      rowWidth += partWidth + number(part.gap, 8);
    });
    if (primitive.box && progress > 0.8) {
      ctx.strokeStyle = safeColor(primitive.boxColor, theme.gold);
      ctx.lineWidth = 2;
      ctx.strokeRect(x - 12, y - size, rowWidth + 16, size + 20);
    }
  }

  function renderCallout(ctx, primitive, theme, progress) {
    var x = number(primitive.x, 680);
    var y = number(primitive.y, 120);
    var text = String(primitive.text || '').slice(0, 100);
    ctx.font = '16px sans-serif';
    var width = clamp(number(primitive.width, ctx.measureText(text).width + 32), 80, 420);
    var height = clamp(number(primitive.height, 42), 28, 100);
    ctx.globalAlpha = clamp(progress, 0, 1);
    var defaultFill = theme.background === '#FFFFFF' ? 'rgba(248, 250, 252, 0.96)' : 'rgba(30, 41, 59, 0.92)';
    ctx.fillStyle = safeColor(primitive.fill, defaultFill);
    ctx.strokeStyle = safeColor(primitive.color, theme.gold);
    ctx.lineWidth = 2;
    ctx.beginPath();
    if (ctx.roundRect) ctx.roundRect(x, y, width, height, 10);
    else {
      ctx.moveTo(x + 10, y);
      ctx.arcTo(x + width, y, x + width, y + height, 10);
      ctx.arcTo(x + width, y + height, x, y + height, 10);
      ctx.arcTo(x, y + height, x, y, 10);
      ctx.arcTo(x, y, x + width, y, 10);
      ctx.closePath();
    }
    ctx.fill();
    ctx.stroke();
    var targetX = number(primitive.targetX, x - 25);
    var targetY = number(primitive.targetY, y + height + 35);
    ctx.beginPath();
    ctx.moveTo(x + 22, y + height);
    ctx.lineTo(targetX, targetY);
    ctx.stroke();
    ctx.fillStyle = theme.text;
    ctx.font = '16px sans-serif';
    ctx.fillText(text, x + 16, y + height / 2 + 5);
    ctx.globalAlpha = 1;
  }

  function renderImage(ctx, primitive, progress, assetBase, onAssetLoaded) {
    var path = String(primitive.src || primitive.path || '');
    if (!/^assets\/[A-Za-z0-9_./-]{1,180}$/.test(path) || path.split('/').indexOf('..') >= 0) return;
    var url = assetBase + path;
    var image = images.get(url);
    if (!image) {
      image = new Image();
      image.onload = function () {
        image.ready = true;
        if (typeof onAssetLoaded === 'function') onAssetLoaded();
      };
      image.onerror = function () { images.delete(url); };
      image.src = url;
      images.set(url, image);
    }
    if (!image.ready) return;
    var x = number(primitive.x, 480);
    var y = number(primitive.y, 270);
    var width = number(primitive.width, image.naturalWidth);
    var height = number(primitive.height, image.naturalHeight);
    ctx.globalAlpha = clamp(progress, 0, 1);
    ctx.drawImage(image, x - width / 2, y - height / 2, width, height);
    ctx.globalAlpha = 1;
  }

  function renderPrimitive(ctx, primitive, theme, progress, time, assetBase, labParams, onAssetLoaded) {
    if (!primitive || typeof primitive !== 'object' || progress <= 0.001) return;
    if (primitive.type === 'axes' || primitive.type === 'polar_grid') return renderAxes(ctx, primitive, theme, progress);
    if (primitive.type === 'curve') return renderCurve(ctx, primitive, theme, progress, time, labParams);
    if (primitive.type === 'vector') return renderVector(ctx, primitive, theme, progress);
    if (primitive.type === 'vector_field') return renderVectorField(ctx, primitive, theme, progress, time, labParams);
    if (primitive.type === 'equation') return renderEquation(ctx, primitive, theme, progress);
    if (primitive.type === 'callout') return renderCallout(ctx, primitive, theme, progress);
    if (primitive.type === 'asset_image') return renderImage(ctx, primitive, progress, assetBase, onAssetLoaded);
    if (['ring', 'bond', 'atom_node', 'electron_arrow'].indexOf(primitive.type) >= 0) {
      return renderChemistry(ctx, primitive, theme, progress, time);
    }
    if (primitive.type === 'geometry') return renderGeometry(ctx, primitive, theme, progress);
    if (['circle', 'ellipse', 'rect', 'polygon', 'line', 'arc', 'dot', 'brace', 'angle_mark'].indexOf(primitive.type) >= 0) {
      return renderGeometry(ctx, primitive, theme, progress);
    }
  }

  function render(canvas, scene, segmentIndex, segmentFraction, time, options) {
    if (!canvas || !scene || !Array.isArray(scene.timeline)) return false;
    options = options || {};
    var themeName = themes[options.theme] ? options.theme : 'academic_white';
    var theme = themes[themeName];
    var budget = options.powerProfile === 'saver' ? 1.5 : (options.powerProfile === 'studio' ? 2 : 1.75);
    var dpr = Math.min(global.devicePixelRatio || 1, budget);
    var rect = canvas.getBoundingClientRect();
    if (rect.width < 2 || rect.height < 2) return true;
    var targetWidth = Math.max(1, Math.round(rect.width * dpr));
    var targetHeight = Math.max(1, Math.round(rect.height * dpr));
    if (canvas.width !== targetWidth || canvas.height !== targetHeight) {
      canvas.width = targetWidth;
      canvas.height = targetHeight;
    }
    var ctx = canvas.getContext('2d');
    ctx.setTransform(targetWidth / WIDTH, 0, 0, targetHeight / HEIGHT, 0, 0);
    ctx.drawImage(makeStaticLayer(themeName, scene.title, options.activeBullet), 0, 0);

    var camera = { x: 0, y: 0, zoom: 1 };
    var active = [];
    scene.timeline.slice(0, 300).forEach(function (track) {
      var progress = trackProgress(track, segmentIndex, segmentFraction);
      if (track.camera) {
        var from = track.camera.from || track.camera;
        var to = track.camera.to || from;
        camera.x = lerp(number(from.x, 0), number(to.x, number(from.x, 0)), progress);
        camera.y = lerp(number(from.y, 0), number(to.y, number(from.y, 0)), progress);
        camera.zoom = lerp(number(from.zoom, 1), number(to.zoom, number(from.zoom, 1)), progress);
      }
      if (track.primitive || track.type) {
        active.push({ primitive: interpolatedPrimitive(track, progress), progress: progress });
      }
      if (Array.isArray(track.objects)) {
        track.objects.slice(0, 80).forEach(function (primitive) {
          active.push({ primitive: primitive, progress: progress });
        });
      }
    });
    ctx.save();
    ctx.translate(WIDTH / 2, HEIGHT / 2);
    ctx.scale(clamp(camera.zoom, 0.25, 4), clamp(camera.zoom, 0.25, 4));
    ctx.translate(-WIDTH / 2 - camera.x, -HEIGHT / 2 - camera.y);
    var assetBase = options.assetBase || '';
    active.forEach(function (item) {
      renderPrimitive(
        ctx,
        item.primitive,
        theme,
        item.progress,
        time || 0,
        assetBase,
        options.labParams,
        options.onAssetLoaded
      );
    });
    ctx.restore();
    return true;
  }

  global.ManimLiteEngine = {
    render: render,
    invalidate: function () { staticCanvas = null; staticKey = ''; },
    themes: Object.keys(themes)
  };
})(window);
