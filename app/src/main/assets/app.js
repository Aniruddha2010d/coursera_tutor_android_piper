(function() {
  'use strict';

  // =========================================================================
  // 1. Native Event Bus (MainActivity.kt -> window.TutorNative.dispatch)
  // =========================================================================
  var eventListeners = Object.create(null);

  window.TutorNative = {
    on: function(eventName, handler) {
      if (!eventListeners[eventName]) eventListeners[eventName] = [];
      eventListeners[eventName].push(handler);
    },
    dispatch: function(eventName, jsonPayload) {
      var data = {};
      if (typeof jsonPayload === 'string' && jsonPayload.length) {
        try { data = JSON.parse(jsonPayload); } catch (e) { data = { raw: jsonPayload }; }
      } else if (jsonPayload && typeof jsonPayload === 'object') {
        data = jsonPayload;
      }
      var list = eventListeners[eventName];
      if (!list || !list.length) return;
      for (var i = 0; i < list.length; i++) {
        try { list[i](data); } catch (err) {
          if (window.console && console.error) console.error('TutorNative handler error:', eventName, err);
        }
      }
    }
  };

  // =========================================================================
  // 2. Lightweight Browser Mock Fallback (ONLY when AndroidBridge undefined)
  // =========================================================================
  if (typeof window.AndroidBridge === 'undefined') {
    if (typeof window.AndroidTutor !== 'undefined') {
      window.AndroidBridge = window.AndroidTutor;
    } else {
      var DEMO_COURSE = {
        schema_version: 1,
        course_id: 'demo_gravitation_preview',
        title: 'Gravitation & Orbital Mechanics (Browser Preview)',
        subtitle: '2 interactive lessons · Crisp Blue-and-White Whiteboard',
        author: 'Offline Tutor Preview',
        subject: 'physics',
        total_hours: 1,
        sessions: [
          {
            id: 'S01',
            hour: 1,
            hourTitle: 'Universal Gravitation',
            title: 'Inverse-Square Law & Superposition',
            section: '1.1',
            pages: 'Preview p.1',
            duration: '04:00',
            visual: 'grav_force',
            formula: 'F = G m_(1) m_(2) / r^(2),  G = 6.67 × 10^(-11) N·m^(2)/kg^(2)',
            trap: 'Gravitational force is strictly attractive, central, and completely independent of the intervening medium.',
            notes: [
              'Action-reaction pair: F_(12) = -F_(21) regardless of mass ratio.',
              'For extended rigid spheres, treat uniform shells and solid spheres as point masses outside r >= R.',
              'Superposition principle adds individual gravitational force vectors linearly.'
            ],
            scenes: [
              {
                stamp: '00:00',
                label: 'Concept',
                heading: 'Newton Law of Universal Gravitation',
                sub: 'Central inverse-square attraction between every pair of masses',
                bullets: [
                  'Every point mass attracts every other point mass along the joining line.',
                  'Magnitude scales directly with m1·m2 and inversely with r^2.',
                  'Universal constant G is independent of temperature, pressure, or medium.'
                ],
                quizIdx: null,
                segments: [
                  { bullet: -1, stage: 0, text: 'Let us inspect Newton law of universal gravitation and its inverse-square scaling.' },
                  { bullet: 0, stage: 1, text: 'Every two masses pull each other along the line joining their centers with equal and opposite forces.' },
                  { bullet: 1, stage: 1, text: 'Doubling the separation cuts the gravitational pull down to one fourth of its original value.' },
                  { bullet: 99, stage: 2, text: 'Exam trap: immersing two masses in water or oil never changes the gravitational force between them.' }
                ]
              },
              {
                stamp: '02:00',
                label: 'Orbits',
                heading: 'Kepler Laws & Elliptical Motion',
                sub: 'Angular momentum conservation governs areal velocity',
                bullets: [
                  'Planets sweep equal areas in equal intervals because dA/dt = L/(2m).',
                  'Speed peaks at perihelion and drops to a minimum at aphelion.',
                  'Time period squared scales with the cube of the semi-major axis: T^2 proportional to a^3.'
                ],
                quizIdx: 0,
                segments: [
                  { bullet: -1, stage: 0, text: 'Because gravity is a central force, torque about the Sun is zero and angular momentum stays constant.' },
                  { bullet: 0, stage: 1, text: 'Therefore a planet sweeps equal areas in equal time intervals throughout its orbit.' },
                  { bullet: 1, stage: 2, text: 'At perihelion the radius is smallest, so orbital speed reaches its maximum.' },
                  { bullet: 2, stage: 3, text: 'Finally, Kepler third law links period squared directly to semi-major axis cubed.' }
                ]
              }
            ],
            quizzes: [
              {
                q: 'Two masses are moved from vacuum into water of dielectric constant 80 at the same separation. How does the gravitational force change?',
                opts: [
                  'Drops by a factor of 80',
                  'Increases by a factor of 80',
                  'Remains completely unchanged',
                  'Drops by a factor of sqrt(80)'
                ],
                ans: 2,
                exp: 'Unlike electrostatic force, universal gravitation is independent of the intervening medium.'
              }
            ]
          },
          {
            id: 'S02',
            hour: 1,
            hourTitle: 'Universal Gravitation',
            title: 'Escape Speed & Satellite Energy',
            section: '1.2',
            pages: 'Preview p.2',
            duration: '04:00',
            visual: 'grav_satellite_energy',
            formula: 'v_(e) = sqrt(2GM/R) = sqrt(2) v_(o),   E = -GMm / (2r)',
            trap: 'Escape velocity does not depend on launch angle or projectile mass (ignoring air drag).',
            notes: [
              'Total mechanical energy of a bound circular satellite is negative: E = -K = U/2.',
              'Increasing circular orbit speed by 41.4% enables complete escape to infinity.'
            ],
            scenes: [
              {
                stamp: '00:00',
                label: 'Energy',
                heading: 'Bound Orbits & Virial Ratio',
                sub: 'Comparing kinetic, potential, and total mechanical energy',
                bullets: [
                  'Kinetic energy K = +GMm/(2r) while potential energy U = -GMm/r.',
                  'Total energy E = K + U = -GMm/(2r) stays negative for bound orbits.',
                  'Escape requires adding binding energy +GMm/(2r), raising speed by factor sqrt(2).'
                ],
                quizIdx: 0,
                segments: [
                  { bullet: -1, stage: 0, text: 'For any circular satellite orbit, potential energy is minus twice the kinetic energy.' },
                  { bullet: 0, stage: 1, text: 'That gives a negative total energy equal in magnitude to the kinetic energy.' },
                  { bullet: 2, stage: 1, text: 'Boosting speed by forty one point four percent brings total energy to zero for escape.' }
                ]
              }
            ],
            quizzes: [
              {
                q: 'What is the ratio K : U : E for a satellite in a stable circular orbit?',
                opts: ['1 : -2 : -1', '1 : -1 : 0', '2 : -1 : 1', '1 : 2 : 3'],
                ans: 0,
                exp: 'By the virial theorem for a 1/r potential, U = -2K and E = K + U = -K.'
              }
            ]
          }
        ]
      };

      var mockState = {
        backend: 'piper',
        threads: 2,
        pauseMs: 280,
        volume: 1.0,
        sid: 0,
        steps: 5,
        precacheTimer: null,
        activeUtterance: null,
        timer: null,
        asrActive: false,
        asrReqId: ''
      };

      function mockEmit(name, payload) {
        setTimeout(function() {
          window.TutorNative.dispatch(name, JSON.stringify(payload));
        }, 25);
      }

      window.AndroidBridge = {
        onUiReady: function() {
          return JSON.stringify({
            ok: true,
            nativeLoaded: false,
            nativeError: null,
            piper: {
              ready: true,
              modelName: 'Browser Preview Speech',
              engineName: 'Piper VITS',
              backend: mockState.backend,
              statusMessage: 'Browser preview mode (Web Speech fallback)',
              sampleRate: 22050,
              threads: mockState.threads,
              pauseMs: mockState.pauseMs,
              cacheFiles: 0,
              cacheMb: 0,
              speakerCount: 1,
              activeSid: mockState.sid,
              numSteps: mockState.steps
            },
            asr: {
              ready: true,
              modelName: 'Browser Mock ASR',
              permissionGranted: true
            }
          });
        },
        listCoursesAsync: function(requestId) {
          mockEmit('courseCatalog', {
            requestId: requestId,
            ok: true,
            courses: [{
              filename: 'demo_gravitation_preview.course.json',
              course_id: DEMO_COURSE.course_id,
              title: DEMO_COURSE.title,
              subtitle: DEMO_COURSE.subtitle,
              subject: DEMO_COURSE.subject,
              total_hours: DEMO_COURSE.total_hours,
              session_count: DEMO_COURSE.sessions.length,
              size_bytes: 4096
            }],
            error: null
          });
        },
        loadCourseManifestAsync: function(requestId, filename) {
          var metaSessions = DEMO_COURSE.sessions.map(function(s, idx) {
            return {
              index: idx,
              id: s.id,
              hour: s.hour,
              hourTitle: s.hourTitle,
              title: s.title,
              section: s.section,
              pages: s.pages,
              duration: s.duration,
              formula: s.formula,
              trap: s.trap,
              sceneCount: s.scenes.length,
              quizCount: s.quizzes.length
            };
          });
          mockEmit('courseManifest', {
            requestId: requestId,
            ok: true,
            filename: filename,
            manifest: {
              course_id: DEMO_COURSE.course_id,
              schema_version: 1,
              title: DEMO_COURSE.title,
              subtitle: DEMO_COURSE.subtitle,
              author: DEMO_COURSE.author,
              subject: DEMO_COURSE.subject,
              total_hours: DEMO_COURSE.total_hours,
              sessions: metaSessions
            },
            error: null
          });
        },
        loadSessionAsync: function(requestId, filename, sessionIndex) {
          var s = DEMO_COURSE.sessions[sessionIndex] || DEMO_COURSE.sessions[0];
          mockEmit('sessionLoaded', {
            requestId: requestId,
            ok: true,
            filename: filename,
            sessionIndex: sessionIndex,
            session: s,
            error: null
          });
        },
        openCoursePicker: function(requestId) {
          mockEmit('appToast', { level: 'info', message: 'Course picker requires Android host (preview mode active).' });
          mockEmit('courseImported', { requestId: requestId, ok: false, filename: null, summary: null, error: 'Preview mode' });
        },
        fetchCourseFromUrl: function(requestId, url) {
          mockEmit('appToast', { level: 'info', message: 'Remote Rust fetch requires Android host (' + url + ').' });
          mockEmit('courseImported', { requestId: requestId, ok: false, filename: null, summary: null, error: 'Preview mode' });
        },
        speak: function(utteranceId, courseId, sessionId, sceneIdx, segIdx, text, speed) {
          window.AndroidBridge.stopSpeak();
          mockState.activeUtterance = utteranceId;
          var words = String(text || '').trim().split(/\s+/).filter(Boolean).length;
          var estMs = Math.max(1500, Math.round((words / (2.55 * (speed || 1))) * 1000));
          mockEmit('ttsState', { utteranceId: utteranceId, state: 'playing', backend: mockState.backend, error: null });
          mockEmit('ttsProgress', {
            utteranceId: utteranceId,
            sentenceIndex: 0,
            sentenceCount: 1,
            charStart: 0,
            charEnd: String(text || '').length,
            elapsedMs: 0,
            durationMs: estMs,
            fraction: 0.05
          });
          if ('speechSynthesis' in window && 'SpeechSynthesisUtterance' in window) {
            try {
              var u = new SpeechSynthesisUtterance(text);
              u.rate = speed || 1.0;
              u.volume = mockState.volume;
              u.onend = function() {
                if (mockState.activeUtterance !== utteranceId) return;
                mockEmit('ttsProgress', {
                  utteranceId: utteranceId, sentenceIndex: 0, sentenceCount: 1,
                  charStart: 0, charEnd: String(text || '').length,
                  elapsedMs: estMs, durationMs: estMs, fraction: 1.0
                });
                mockEmit('ttsState', { utteranceId: utteranceId, state: 'completed', backend: mockState.backend, error: null });
              };
              window.speechSynthesis.speak(u);
              return;
            } catch (e) {}
          }
          mockState.timer = setTimeout(function() {
            if (mockState.activeUtterance !== utteranceId) return;
            mockEmit('ttsProgress', {
              utteranceId: utteranceId, sentenceIndex: 0, sentenceCount: 1,
              charStart: 0, charEnd: String(text || '').length,
              elapsedMs: estMs, durationMs: estMs, fraction: 1.0
            });
            mockEmit('ttsState', { utteranceId: utteranceId, state: 'completed', backend: mockState.backend, error: null });
          }, estMs);
        },
        prefetchNext: function() {},
        pauseSpeak: function() {
          if (mockState.timer) { clearTimeout(mockState.timer); mockState.timer = null; }
          if ('speechSynthesis' in window) { try { window.speechSynthesis.pause(); } catch (e) {} }
          if (mockState.activeUtterance) {
            mockEmit('ttsState', { utteranceId: mockState.activeUtterance, state: 'paused', backend: mockState.backend, error: null });
          }
        },
        resumeSpeak: function() {
          if ('speechSynthesis' in window) { try { window.speechSynthesis.resume(); } catch (e) {} }
          if (mockState.activeUtterance) {
            mockEmit('ttsState', { utteranceId: mockState.activeUtterance, state: 'playing', backend: mockState.backend, error: null });
          }
        },
        setPlaybackSpeed: function() {},
        setPlaybackVolume: function(v) { mockState.volume = Math.max(0, Math.min(1, Number(v))); },
        stopSpeak: function() {
          if (mockState.timer) { clearTimeout(mockState.timer); mockState.timer = null; }
          if ('speechSynthesis' in window) { try { window.speechSynthesis.cancel(); } catch (e) {} }
          if (mockState.activeUtterance) {
            var prev = mockState.activeUtterance;
            mockState.activeUtterance = null;
            mockEmit('ttsState', { utteranceId: prev, state: 'stopped', backend: mockState.backend, error: null });
          }
        },
        setVoiceBackend: function(mode) {
          mockState.backend = mode === 'system' ? 'system' : 'piper';
          mockEmit('piperStatus', {
            ready: true, modelName: 'Browser Preview Speech', backend: mockState.backend,
            statusMessage: 'Switched preview backend to ' + mockState.backend,
            sampleRate: 22050, threads: mockState.threads, pauseMs: mockState.pauseMs,
            cacheFiles: 0, cacheMb: 0
          });
        },
        setPiperTuning: function(threads, pauseMs) {
          mockState.threads = threads;
          mockState.pauseMs = pauseMs;
          mockEmit('piperStatus', {
            ready: true, modelName: 'Browser Preview Speech', backend: mockState.backend,
            statusMessage: 'Updated tuning: ' + threads + ' threads, ' + pauseMs + ' ms pause',
            sampleRate: 22050, threads: mockState.threads, pauseMs: mockState.pauseMs,
            cacheFiles: 0, cacheMb: 0
          });
        },
        setSpeakerSid: function(sid) { mockState.sid = Math.max(0, Number(sid) || 0); },
        setSupertonicSteps: function(steps) { mockState.steps = Math.max(1, Math.min(12, Number(steps) || 5)); },
        setPowerProfile: function(profile) {
          mockEmit('ttsPowerProfile', { profile: profile });
        },
        precacheLessonAsync: function(requestId, courseId, sessionId, textsJson) {
          var texts;
          try { texts = JSON.parse(textsJson); } catch (e) { texts = []; }
          var total = Array.isArray(texts) ? texts.length : 0;
          var done = 0;
          if (mockState.precacheTimer) clearInterval(mockState.precacheTimer);
          mockState.precacheRequestId = requestId;
          mockEmit('ttsPrecacheProgress', {
            requestId: requestId, done: 0, total: total, percent: 0, cachedMb: 0, status: 'running'
          });
          mockState.precacheTimer = setInterval(function() {
            done++;
            mockEmit('ttsPrecacheProgress', {
              requestId: requestId,
              done: done,
              total: total,
              percent: total ? Math.round(done * 100 / total) : 100,
              cachedMb: 0,
              status: done >= total ? 'completed' : 'running'
            });
            if (done >= total) {
              clearInterval(mockState.precacheTimer);
              mockState.precacheTimer = null;
              mockState.precacheRequestId = '';
            }
          }, 50);
        },
        cancelPrecache: function() {
          if (mockState.precacheTimer) clearInterval(mockState.precacheTimer);
          mockState.precacheTimer = null;
          if (mockState.precacheRequestId) {
            mockEmit('ttsPrecacheProgress', {
              requestId: mockState.precacheRequestId,
              done: 0,
              total: 0,
              percent: 0,
              cachedMb: 0,
              status: 'cancelled'
            });
          }
          mockState.precacheRequestId = '';
        },
        clearPiperCacheAsync: function() {
          mockEmit('appToast', { level: 'success', message: 'Preview audio cache cleared.' });
        },
        openPiperVoicePicker: function() {
          mockEmit('appToast', { level: 'info', message: 'Custom Piper .tar.bz2 import requires Android host.' });
        },
        startAsrListening: function(requestId, mode) {
          mockState.asrActive = true;
          mockState.asrReqId = requestId;
          mockEmit('asrState', { requestId: requestId, state: 'listening', mode: mode, modelName: 'Browser Mock ASR', rmsLevel: 0.42, error: null });
        },
        stopAsrListening: function(requestId) {
          mockState.asrActive = false;
          mockEmit('asrTranscript', { requestId: requestId, partial: '', finalText: 'next scene', isFinal: true, confidence: 0.91, matchedCommand: 'next_scene' });
          mockEmit('asrState', { requestId: requestId, state: 'stopped', mode: 'command', modelName: 'Browser Mock ASR', rmsLevel: 0.0, error: null });
        },
        exportProgressAsync: function(requestId, courseId, payloadJson) {
          try {
            var blob = new Blob([payloadJson], { type: 'application/json' });
            var url = URL.createObjectURL(blob);
            var a = document.createElement('a');
            a.href = url;
            a.download = 'coursera_tutor_progress_' + courseId + '.json';
            document.body.appendChild(a);
            a.click();
            a.remove();
            setTimeout(function() { URL.revokeObjectURL(url); }, 1000);
            mockEmit('progressExported', { requestId: requestId, ok: true, displayName: a.download, error: null });
          } catch (e) {
            mockEmit('progressExported', { requestId: requestId, ok: false, displayName: null, error: String(e) });
          }
        },
        importProgressAsync: function(requestId) {
          mockEmit('appToast', { level: 'info', message: 'Progress SAF import runs natively on Android.' });
          mockEmit('progressImported', { requestId: requestId, ok: false, payload: null, error: 'Preview mode' });
        }
      };
    }
  }

  // =========================================================================
  // 3. Blue-and-White Academic Canvas Whiteboard Engine
  // =========================================================================
  var C = {
    bg: '#FFFFFF',
    headerBg: '#F8FAFF',
    grid: 'rgba(29, 78, 216, 0.06)',
    cyan: '#1D4ED8',
    teal: '#0284C7',
    emerald: '#059669',
    coral: '#DC2626',
    amber: '#D97706',
    violet: '#7C3AED',
    text: '#0F172A',
    muted: '#475569',
    panel: '#F8FBFF',
    panelBorder: '#BFDBFE'
  };

  function roundRect(ctx, x, y, w, h, r) {
    ctx.beginPath();
    ctx.moveTo(x + r, y);
    ctx.arcTo(x + w, y, x + w, y + h, r);
    ctx.arcTo(x + w, y + h, x, y + h, r);
    ctx.arcTo(x, y + h, x, y, r);
    ctx.arcTo(x, y, x + w, y, r);
    ctx.closePath();
  }

  function wrapText(ctx, text, x, y, maxW, lineH) {
    var words = String(text || '').split(' ');
    var line = '';
    var cy = y;
    for (var i = 0; i < words.length; i++) {
      var test = line ? line + ' ' + words[i] : words[i];
      if (ctx.measureText(test).width > maxW && line) {
        ctx.fillText(line, x, cy);
        line = words[i];
        cy += lineH;
      } else {
        line = test;
      }
    }
    if (line) ctx.fillText(line, x, cy);
    return cy + lineH;
  }

  function wrappedLineCount(ctx, text, maxW) {
    var words = String(text || '').split(' ');
    var line = '';
    var lines = 0;
    for (var i = 0; i < words.length; i++) {
      var test = line ? line + ' ' + words[i] : words[i];
      if (ctx.measureText(test).width > maxW && line) {
        lines++;
        line = words[i];
      } else {
        line = test;
      }
    }
    return lines + (line ? 1 : 0);
  }

  function drawNodeCircle(ctx, x, y, r, color) {
    ctx.save();
    ctx.fillStyle = 'rgba(29, 78, 216, 0.10)';
    ctx.beginPath();
    ctx.arc(x, y, r + 5, 0, Math.PI * 2);
    ctx.fill();
    ctx.fillStyle = color;
    ctx.beginPath();
    ctx.arc(x, y, r, 0, Math.PI * 2);
    ctx.fill();
    ctx.restore();
  }

  function drawArrow(ctx, x1, y1, x2, y2, color, lw) {
    var width = lw || 2.4;
    var ang = Math.atan2(y2 - y1, x2 - x1);
    ctx.save();
    ctx.strokeStyle = color;
    ctx.fillStyle = color;
    ctx.lineWidth = width;
    ctx.beginPath();
    ctx.moveTo(x1, y1);
    ctx.lineTo(x2, y2);
    ctx.stroke();
    ctx.beginPath();
    ctx.moveTo(x2, y2);
    ctx.lineTo(x2 - 10 * Math.cos(ang - 0.42), y2 - 10 * Math.sin(ang - 0.42));
    ctx.lineTo(x2 - 10 * Math.cos(ang + 0.42), y2 - 10 * Math.sin(ang + 0.42));
    ctx.closePath();
    ctx.fill();
    ctx.restore();
  }

  function drawCurvedElectronArrow(ctx, x1, y1, cx, cy, x2, y2, t, color) {
    ctx.save();
    ctx.strokeStyle = color;
    ctx.lineWidth = 2.2;
    ctx.beginPath();
    ctx.moveTo(x1, y1);
    ctx.quadraticCurveTo(cx, cy, x2, y2);
    ctx.stroke();
    var u = (t * 0.55) % 1;
    var px = (1 - u) * (1 - u) * x1 + 2 * (1 - u) * u * cx + u * u * x2;
    var py = (1 - u) * (1 - u) * y1 + 2 * (1 - u) * u * cy + u * u * y2;
    drawNodeCircle(ctx, px, py, 4.2, C.amber);
    ctx.restore();
  }

  var DIAGRAM_MATH_FUNCTIONS = {
    sin: Math.sin, cos: Math.cos, tan: Math.tan, sqrt: Math.sqrt, abs: Math.abs,
    min: Math.min, max: Math.max, exp: Math.exp, log: Math.log
  };

  function tokenizeDiagramExpression(source) {
    if (typeof source !== 'string' || source.length > 256) return null;
    var tokens = [];
    for (var i = 0; i < source.length;) {
      if (/\s/.test(source[i])) { i++; continue; }
      var rest = source.slice(i);
      var number = rest.match(/^(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?/);
      if (number) {
        tokens.push({ type: 'number', value: Number(number[0]) });
        i += number[0].length;
      } else {
        var name = rest.match(/^[A-Za-z]+/);
        if (name) {
          tokens.push({ type: 'name', value: name[0] });
          i += name[0].length;
        } else if ('+-*/^(),'.indexOf(source[i]) >= 0) {
          tokens.push({ type: source[i], value: source[i] });
          i++;
        } else {
          return null;
        }
      }
      if (tokens.length > 256) return null;
    }
    return tokens;
  }

  function parseDiagramExpression(source) {
    var tokens = tokenizeDiagramExpression(source);
    if (!tokens || !tokens.length) return null;
    var cursor = 0;
    function peek() { return tokens[cursor]; }
    function take(type) {
      if (!peek() || peek().type !== type) return false;
      cursor++;
      return true;
    }
    function parsePrimary(depth) {
      if (depth > 24) throw new Error('Nesting too deep');
      var token = peek();
      if (!token) throw new Error('Unexpected end');
      if (token.type === 'number') {
        cursor++;
        return ['number', token.value];
      }
      if (take('(')) {
        var node = parseSum(depth + 1);
        if (!take(')')) throw new Error('Missing )');
        return node;
      }
      if (token.type !== 'name') throw new Error('Expected identifier');
      cursor++;
      if (take('(')) {
        if (!Object.prototype.hasOwnProperty.call(DIAGRAM_MATH_FUNCTIONS, token.value)) {
          throw new Error('Unsupported function');
        }
        var args = [];
        if (!take(')')) {
          do { args.push(parseSum(depth + 1)); } while (take(','));
          if (!take(')')) throw new Error('Missing function )');
        }
        if ((token.value === 'min' || token.value === 'max') ? args.length < 1 : args.length !== 1) {
          throw new Error('Wrong arg count');
        }
        return ['call', token.value, args];
      }
      if (token.value === 'PI') return ['number', Math.PI];
      if (token.value === 'r' || token.value === 'x' || token.value === 't') {
        return ['variable', token.value];
      }
      throw new Error('Unsupported variable');
    }
    function parsePower(depth) {
      var node = parsePrimary(depth);
      if (take('^')) node = ['operator', '^', node, parseUnary(depth + 1)];
      return node;
    }
    function parseUnary(depth) {
      if (take('+')) return ['operator', '+u', parseUnary(depth + 1)];
      if (take('-')) return ['operator', '-u', parseUnary(depth + 1)];
      return parsePower(depth + 1);
    }
    function parseProduct(depth) {
      var node = parseUnary(depth + 1);
      while (peek() && (peek().type === '*' || peek().type === '/')) {
        var op = tokens[cursor++].type;
        node = ['operator', op, node, parseUnary(depth + 1)];
      }
      return node;
    }
    function parseSum(depth) {
      var node = parseProduct(depth + 1);
      while (peek() && (peek().type === '+' || peek().type === '-')) {
        var op = tokens[cursor++].type;
        node = ['operator', op, node, parseProduct(depth + 1)];
      }
      return node;
    }
    try {
      var ast = parseSum(0);
      return cursor === tokens.length ? ast : null;
    } catch (e) {
      return null;
    }
  }

  function calculateDiagramExpression(node, vars, depth) {
    var d = depth || 0;
    if (!node || d > 32) return NaN;
    if (node[0] === 'number') return node[1];
    if (node[0] === 'variable') return vars[node[1]];
    if (node[0] === 'call') {
      var args = node[2].map(function(arg) { return calculateDiagramExpression(arg, vars, d + 1); });
      return DIAGRAM_MATH_FUNCTIONS[node[1]].apply(null, args);
    }
    if (node[0] === 'operator') {
      if (node[1] === '+u') return calculateDiagramExpression(node[2], vars, d + 1);
      if (node[1] === '-u') return -calculateDiagramExpression(node[2], vars, d + 1);
      var left = calculateDiagramExpression(node[2], vars, d + 1);
      var right = calculateDiagramExpression(node[3], vars, d + 1);
      if (node[1] === '+') return left + right;
      if (node[1] === '-') return left - right;
      if (node[1] === '*') return left * right;
      if (node[1] === '/') return left / right;
      if (node[1] === '^') return Math.pow(left, right);
    }
    return NaN;
  }

  function drawDiagramSpec(ctx, spec, t, activeStage, frame) {
    var primitives = Array.isArray(spec) ? spec : (spec && Array.isArray(spec.primitives) ? spec.primitives : null);
    if (!primitives) return false;
    var safePrimitives = primitives.slice(0, 100).filter(function(item) { return item && typeof item === 'object'; });
    var axesSpec = safePrimitives.find(function(item) { return item.type === 'axes'; }) || {};
    var xMin = Number.isFinite(Number(axesSpec.xMin)) ? Number(axesSpec.xMin) : -1;
    var xMax = Number.isFinite(Number(axesSpec.xMax)) ? Number(axesSpec.xMax) : 1;
    var yMin = Number.isFinite(Number(axesSpec.yMin)) ? Number(axesSpec.yMin) : -1;
    var yMax = Number.isFinite(Number(axesSpec.yMax)) ? Number(axesSpec.yMax) : 1;
    if (xMax <= xMin || yMax <= yMin) return false;
    var plot = { left: frame.rx + 34, right: frame.rx + frame.rw - 20, top: frame.ry + 57, bottom: frame.ry + frame.rh - 36 };
    var plotW = plot.right - plot.left;
    var plotH = plot.bottom - plot.top;
    function mapX(x) { return plot.left + (x - xMin) / (xMax - xMin) * plotW; }
    function mapY(y) { return plot.bottom - (y - yMin) / (yMax - yMin) * plotH; }
    function coordinate(value, axis) {
      var n = Number(value);
      if (!Number.isFinite(n)) return NaN;
      var origin = axis === 'x' ? frame.rx : frame.ry;
      var size = axis === 'x' ? frame.rw : frame.rh;
      return n >= 0 && n <= 1 ? origin + n * size : n;
    }
    function radius(value) {
      var n = Number(value);
      if (!Number.isFinite(n) || n < 0) return NaN;
      return n <= 1 ? n * Math.min(frame.rw, frame.rh) : n;
    }
    function visible(primitive) {
      return activeStage <= 0 || !Number.isFinite(Number(primitive.stage)) || Number(primitive.stage) <= activeStage;
    }
    function colorOf(primitive, fallback) {
      return typeof primitive.color === 'string' && primitive.color.length <= 64 ? primitive.color : (fallback || C.cyan);
    }

    safePrimitives.filter(function(item) { return item.type === 'axes'; }).forEach(function(item) {
      var zeroY = yMin <= 0 && yMax >= 0 ? mapY(0) : plot.bottom;
      var zeroX = xMin <= 0 && xMax >= 0 ? mapX(0) : plot.left;
      frame.axis(plot.left, zeroY, plot.right, zeroY);
      frame.axis(zeroX, plot.top, zeroX, plot.bottom);
      frame.label(item.xLabel || 'x', plot.right, zeroY - 5, colorOf(item, C.muted), 9, 'right');
      frame.label(item.yLabel || 'y', zeroX + 6, plot.top + 10, colorOf(item, C.muted), 9);
    });

    safePrimitives.forEach(function(item) {
      if (item.type === 'axes' || !visible(item)) return;
      if (item.type === 'curve') {
        var tree = parseDiagramExpression(String(item.expr || item.y || ''));
        if (!tree) return;
        var from = Number.isFinite(Number(item.xMin)) ? Number(item.xMin) : xMin;
        var to = Number.isFinite(Number(item.xMax)) ? Number(item.xMax) : xMax;
        if (to <= from) return;
        var samples = Math.max(16, Math.min(400, Math.round(Number(item.samples) || 180)));
        ctx.save();
        ctx.beginPath();
        ctx.rect(plot.left, plot.top, plotW, plotH);
        ctx.clip();
        ctx.strokeStyle = colorOf(item, C.cyan);
        ctx.lineWidth = Math.max(1, Math.min(5, Number(item.width) || 2.2));
        ctx.beginPath();
        var started = false;
        for (var i = 0; i <= samples; i++) {
          var x = from + (to - from) * i / samples;
          var y = calculateDiagramExpression(tree, { x: x, r: x, t: t });
          if (!Number.isFinite(y)) { started = false; continue; }
          var px = mapX(x);
          var py = mapY(y);
          if (!started) { ctx.moveTo(px, py); started = true; }
          else ctx.lineTo(px, py);
        }
        ctx.stroke();
        ctx.restore();
      } else if (item.type === 'circle' || item.type === 'ellipse') {
        var cxp = coordinate(item.x !== undefined ? item.x : item.cx, 'x');
        var cyp = coordinate(item.y !== undefined ? item.y : item.cy, 'y');
        var rxp = radius(item.rx !== undefined ? item.rx : item.radius !== undefined ? item.radius : item.r);
        var ryp = item.type === 'circle' ? rxp : radius(item.ry !== undefined ? item.ry : item.radiusY);
        if (![cxp, cyp, rxp, ryp].every(Number.isFinite)) return;
        ctx.beginPath();
        ctx.ellipse(cxp, cyp, Math.max(0.5, rxp), Math.max(0.5, ryp), Number(item.rotation) || 0, 0, Math.PI * 2);
        ctx.lineWidth = Math.max(1, Math.min(5, Number(item.width) || 2));
        ctx.strokeStyle = colorOf(item, C.cyan);
        if (item.fill) { ctx.fillStyle = typeof item.fill === 'string' ? item.fill : colorOf(item, C.cyan); ctx.fill(); }
        ctx.stroke();
      } else if (item.type === 'bars') {
        var entries = Array.isArray(item.items) ? item.items : Array.isArray(item.bars) ? item.bars : [];
        var data = entries.slice(0, 20).map(function(entry) {
          return {
            label: String(entry.label || ''),
            value: Number(entry.value),
            color: typeof entry.color === 'string' ? entry.color : colorOf(item, C.cyan)
          };
        }).filter(function(entry) { return Number.isFinite(entry.value); });
        if (!data.length) return;
        var horizontal = item.orientation === 'horizontal';
        var maxValue = 1e-9;
        for (var j = 0; j < data.length; j++) {
          if (Math.abs(data[j].value) > maxValue) maxValue = Math.abs(data[j].value);
        }
        var gap = 5;
        if (horizontal) {
          var rowH = Math.min(24, (plotH - gap * (data.length - 1)) / data.length);
          data.forEach(function(entry, idx) {
            var y = plot.top + idx * (rowH + gap);
            var w = Math.max(1, Math.abs(entry.value) / maxValue * plotW * 0.68);
            frame.label(entry.label, plot.left, y + rowH - 2, C.text, 8);
            ctx.fillStyle = entry.color;
            ctx.fillRect(plot.left + 72, y, Math.max(1, w - 72), rowH - 3);
            frame.label(String(entry.value), Math.min(plot.right, plot.left + 76 + w), y + rowH - 2, C.muted, 8);
          });
        } else {
          var colW = Math.min(46, (plotW - gap * (data.length - 1)) / data.length);
          var base = plot.bottom - 20;
          data.forEach(function(entry, idx) {
            var x = plot.left + idx * (colW + gap);
            var h = Math.abs(entry.value) / maxValue * (plotH - 42);
            ctx.fillStyle = entry.color;
            ctx.fillRect(x, base - h, colW - 2, h);
            frame.label(entry.label, x + colW / 2, plot.bottom - 5, C.text, 8, 'center');
            frame.label(String(entry.value), x + colW / 2, base - h - 4, C.muted, 8, 'center');
          });
        }
      } else if (item.type === 'label' || item.type === 'labels') {
        var lbls = item.type === 'labels' && Array.isArray(item.items) ? item.items : [item];
        lbls.slice(0, 50).forEach(function(entry) {
          if (!entry || typeof entry !== 'object') return;
          var x = coordinate(entry.x, 'x');
          var y = coordinate(entry.y, 'y');
          if (!Number.isFinite(x) || !Number.isFinite(y)) return;
          var size = Math.max(7, Math.min(24, Number(entry.size) || 10));
          var family = typeof entry.font === 'string' && /^[a-zA-Z0-9 ,'-]{1,48}$/.test(entry.font) ? entry.font : 'sans-serif';
          ctx.fillStyle = colorOf(entry, colorOf(item, C.text));
          ctx.font = (entry.bold ? 'bold ' : '') + size + 'px ' + family;
          ctx.textAlign = ['left', 'center', 'right'].indexOf(entry.align) >= 0 ? entry.align : 'left';
          ctx.fillText(String(entry.text || '').slice(0, 180), x, y);
        });
      }
    });
    return true;
  }

  function drawDiagram(ctx, type, t, sceneIdx, session, activeStage, labParams, labTouched) {
    var lp = labParams || {};
    var userLab = !!labTouched;
    var rx = 565, ry = 95, rw = 368, rh = 345;
    var cx = rx + rw / 2, cy = ry + rh / 2;
    var stageNum = activeStage || 0;
    function stageVisible(st) { return stageNum <= 0 || stageNum >= st; }
    var sceneData = (session.scenes || [])[sceneIdx] || {};
    var spec = sceneData.diagramSpec || session.diagramSpec;
    var visualType = typeof type === 'string' ? type : '';

    ctx.save();
    roundRect(ctx, rx, ry, rw, rh, 14);
    ctx.fillStyle = C.panel;
    ctx.fill();
    ctx.strokeStyle = C.panelBorder;
    ctx.lineWidth = 1.6;
    ctx.stroke();

    ctx.fillStyle = C.cyan;
    ctx.font = 'bold 11.5px ui-monospace, monospace';
    ctx.textAlign = 'left';
    var title = visualType
      ? visualType.toUpperCase().replace(/_/g, ' ')
      : (spec && typeof spec.title === 'string' ? spec.title.toUpperCase() : 'INTERACTIVE VISUAL');
    ctx.fillText('VISUAL DIAGRAM · ' + title, rx + 14, ry + 22);

    ctx.beginPath();
    ctx.rect(rx + 4, ry + 28, rw - 8, rh - 34);
    ctx.clip();

    function label(value, x, y, color, size, align) {
      ctx.fillStyle = color || C.text;
      ctx.font = (size || 10) + 'px ui-monospace, monospace';
      ctx.textAlign = align || 'left';
      ctx.fillText(value, x, y);
    }
    function axis(x1, y1, x2, y2) {
      ctx.strokeStyle = '#94A3B8';
      ctx.lineWidth = 1.2;
      ctx.beginPath();
      ctx.moveTo(x1, y1);
      ctx.lineTo(x2, y2);
      ctx.stroke();
    }

    if (type === 'grav_force') {
      var y = ry + 115;
      var distRatio = userLab && Number.isFinite(lp.r) ? lp.r : (1.0 + 0.18 * Math.sin(t * 1.15));
      var massRatio = userLab && Number.isFinite(lp.m2) ? lp.m2 : 1.5;
      var forceRel = massRatio / (distRatio * distRatio);
      var halfSep = Math.max(46, Math.min(118, 42 + distRatio * 34));
      var x1 = cx - halfSep, x2 = cx + halfSep;
      var r2Size = Math.max(18, Math.min(34, 18 + massRatio * 4.5));
      drawNodeCircle(ctx, x1, y, 22, C.cyan);
      drawNodeCircle(ctx, x2, y, r2Size, C.amber);
      label('m₁', x1, y + 4, '#FFFFFF', 12, 'center');
      label('m₂', x2, y + 4, '#FFFFFF', 12, 'center');
      var arrLen = Math.max(18, Math.min(halfSep - 26, 20 + forceRel * 18));
      drawArrow(ctx, x1 + 24, y, x1 + 24 + arrLen, y, C.emerald);
      drawArrow(ctx, x2 - r2Size - 2, y + 14, x2 - r2Size - 2 - arrLen, y + 14, C.emerald);
      label('F₁₂ = –F₂₁  (' + forceRel.toFixed(2) + ' F₀)', cx, ry + 163, C.text, 11.5, 'center');
      label('1/r²', rx + 24, ry + 207, C.amber, 12);
      roundRect(ctx, rx + 69, ry + 193, 265, 13, 5); ctx.fillStyle = '#DBEAFE'; ctx.fill();
      roundRect(ctx, rx + 69, ry + 193, Math.max(12, Math.min(265, 265 * (forceRel / 4.0))), 13, 5); ctx.fillStyle = C.cyan; ctx.fill();
      label('G = 6.67×10⁻¹¹ N·m²/kg² | [M⁻¹ L³ T⁻²]', cx, ry + 244, C.text, 9.5, 'center');
      label('Medium independent · central · conservative', cx, ry + 278, C.emerald, 9.5, 'center');
    } else if (type === 'grav_superposition') {
      var top = ry + 90;
      var pts = [[cx, top], [rx + 83, top + 92], [rx + 285, top + 92]];
      ctx.strokeStyle = C.cyan; ctx.lineWidth = 2; ctx.beginPath();
      pts.forEach(function(p, i) { if (i) ctx.lineTo(p[0], p[1]); else ctx.moveTo(p[0], p[1]); });
      ctx.closePath(); ctx.stroke();
      pts.forEach(function(p, i) { drawNodeCircle(ctx, p[0], p[1], 8, [C.amber, C.cyan, C.emerald][i]); });
      drawArrow(ctx, cx, top + 15, cx, top + 66, C.violet);
      label('√3 Gm²/a²', cx, top + 120, C.amber, 10, 'center');
      axis(rx + 26, ry + 241, rx + 340, ry + 241);
      drawNodeCircle(ctx, rx + 86, ry + 241, 8, C.cyan);
      drawNodeCircle(ctx, rx + 281, ry + 241, 12, C.coral);
      drawNodeCircle(ctx, rx + 151, ry + 241, 5 + 2 * Math.sin(t * 4), C.amber);
      label('M', rx + 86, ry + 261, C.text, 10, 'center');
      label('4M', rx + 281, ry + 261, C.text, 10, 'center');
      label('Null point x = d/3', cx, ry + 287, C.emerald, 10, 'center');
      label('Rod + point mass: GMm/[a(a+L)]', cx, ry + 321, C.text, 10, 'center');
    } else if (type === 'grav_field_lines') {
      var mx = cx, my = ry + 196;
      for (var k = 0; k < 16; k++) {
        var ang = k * Math.PI / 8;
        drawArrow(ctx, mx + 120 * Math.cos(ang), my + 120 * Math.sin(ang), mx + 34 * Math.cos(ang), my + 34 * Math.sin(ang), k % 2 ? C.cyan : C.emerald, 1.5);
        var q = (t * 35 + k * 17) % 80;
        drawNodeCircle(ctx, mx + (120 - q) * Math.cos(ang), my + (120 - q) * Math.sin(ang), 3, C.amber);
      }
      drawNodeCircle(ctx, mx, my, 28, C.coral);
      label('M', mx, my + 5, '#FFFFFF', 14, 'center');
      label('E = –(GM/r²) r̂ ≡ g', cx, ry + 329, C.text, 12, 'center');
    } else if (type === 'grav_ring_sheet') {
      var ax = cx, ay = ry + 125;
      ctx.strokeStyle = C.cyan; ctx.lineWidth = 2;
      ctx.beginPath(); ctx.ellipse(ax, ay, 116, 28, 0, 0, Math.PI * 2); ctx.stroke();
      ctx.beginPath(); ctx.ellipse(ax, ay, 116, 10, 0, 0, Math.PI * 2); ctx.stroke();
      drawArrow(ctx, ax, ay - 96, ax, ay - 16, C.amber);
      label('x', ax + 8, ay - 48, C.text); label('R', ax + 105, ay + 2, C.text);
      axis(rx + 34, ry + 263, rx + 337, ry + 263); axis(rx + 34, ry + 263, rx + 34, ry + 185);
      ctx.strokeStyle = C.emerald; ctx.lineWidth = 2.2; ctx.beginPath();
      for (var i = 0; i <= 45; i++) {
        var xv = -2 + i * 4 / 45, yv = xv / Math.pow(1 + xv * xv, 1.5);
        var px = ax + xv * 65, py = ry + 231 - yv * 74;
        if (i) ctx.lineTo(px, py); else ctx.moveTo(px, py);
      }
      ctx.stroke();
      drawNodeCircle(ctx, ax + 65 / Math.sqrt(2), ry + 199, 5, C.amber);
      label('E(x) peak: x = R/√2', cx, ry + 286, C.amber, 9.5, 'center');
      for (var j = 0; j < 7; j++) drawArrow(ctx, rx + 28 + j * 52, ry + 326, rx + 28 + j * 52, ry + 296, C.cyan, 1.5);
      label('Infinite flat sheet: E = 2πGσ', cx, ry + 340, C.text, 9.5, 'center');
    } else if (type === 'grav_shell_solid') {
      var drawSubGraph = function(gx, ttl, solid) {
        var gy = ry + 300, gw = 145, gh = 140, base = gy - 36, mid = gx + 72;
        label(ttl, mid, ry + 53, C.amber, 9.5, 'center');
        axis(gx + 10, base, gx + gw, base);
        axis(gx + 10, base, gx + 10, base - gh + 65);
        ctx.strokeStyle = solid ? C.emerald : C.cyan; ctx.lineWidth = 2.4; ctx.beginPath();
        ctx.moveTo(gx + 12, base);
        ctx.lineTo(mid, solid ? base - 77 : base);
        if (!solid) ctx.moveTo(mid, base - 77);
        ctx.quadraticCurveTo(mid + 9, base - 82, mid + 17, base - 77);
        ctx.lineTo(gx + 133, base - 16); ctx.stroke();
        if (stageVisible(1)) {
          drawNodeCircle(ctx, gx + 18 + ((t * 23) % 105), base - (solid ? 30 : 3), 4, C.amber);
          label(solid ? 'inside: E ∝ r' : 'inside: E = 0', mid, ry + 328, C.text, 8, 'center');
        }
      };
      drawSubGraph(rx + 13, 'Hollow Shell', false);
      drawSubGraph(rx + 198, 'Solid Sphere', true);
      label('r = R', cx, ry + 344, C.muted, 9, 'center');
    } else if (type === 'grav_cavity') {
      ctx.strokeStyle = C.cyan; ctx.lineWidth = 2;
      ctx.beginPath(); ctx.arc(cx - 16, ry + 196, 114, 0, Math.PI * 2); ctx.stroke();
      ctx.fillStyle = 'rgba(29,78,216,0.08)'; ctx.fill();
      var cavX = cx + 39, cavY = ry + 197;
      ctx.fillStyle = '#FFFFFF'; ctx.beginPath(); ctx.arc(cavX, cavY, 43, 0, Math.PI * 2); ctx.fill();
      ctx.strokeStyle = C.coral; ctx.stroke();
      drawNodeCircle(ctx, cx - 16, ry + 196, 5, C.amber);
      drawNodeCircle(ctx, cavX, cavY, 5, C.coral);
      label('O, +ρ', cx - 28, ry + 183, C.text, 9, 'right');
      label('C, –ρ', cavX + 10, cavY - 47, C.coral);
      if (stageVisible(1)) {
        for (var i = 0; i < 5; i++) drawArrow(ctx, cavX - 29, cavY - 30 + i * 15, cavX + 28, cavY - 30 + i * 15, C.emerald, 1.4);
        label('E = –(4/3)πGρ c', cx, ry + 330, C.text, 11, 'center');
      }
    } else if (type === 'grav_g_graph') {
      var gx = rx + 42, gy = ry + 280;
      axis(gx, gy, rx + 338, gy); axis(gx, gy, gx, ry + 79);
      ctx.strokeStyle = C.cyan; ctx.lineWidth = 2.8; ctx.beginPath();
      ctx.moveTo(gx + 2, gy); ctx.lineTo(gx + 126, gy - 102);
      for (var i = 1; i <= 26; i++) {
        var x = i / 26;
        ctx.lineTo(gx + 126 + x * 160, gy - 102 + 102 * (1 - 1 / ((1 + x * 2) * (1 + x * 2))));
      }
      ctx.stroke();
      if (stageVisible(1)) {
        if (userLab && Number.isFinite(lp.rOverR)) {
          var rr = lp.rOverR;
          var gFrac = rr <= 1 ? rr : 1 / (rr * rr);
          var px = rr <= 1 ? (gx + 2 + rr * 124) : (gx + 126 + ((rr - 1) / 2) * 160);
          var py = gy - 102 * gFrac;
          ctx.setLineDash([4, 4]); ctx.strokeStyle = C.amber;
          ctx.beginPath(); ctx.moveTo(px, gy); ctx.lineTo(px, py); ctx.lineTo(gx, py); ctx.stroke(); ctx.setLineDash([]);
          drawNodeCircle(ctx, px, py, 6, C.coral);
          label('r/R = ' + rr.toFixed(2) + '  ⇒  g = ' + gFrac.toFixed(2) + ' g₀', cx, ry + 327, C.cyan, 11, 'center');
        } else {
          var xd = gx + 126 * (0.34 + 0.12 * Math.sin(t)), xh = gx + 151, yTie = gy - 43 - 15 * Math.sin(t * 1.2);
          ctx.setLineDash([5, 4]); ctx.strokeStyle = C.amber;
          ctx.beginPath(); ctx.moveTo(xd, yTie); ctx.lineTo(xh, yTie); ctx.stroke(); ctx.setLineDash([]);
          drawNodeCircle(ctx, xd, yTie, 5, C.amber); drawNodeCircle(ctx, xh, yTie, 5, C.coral);
          label('d = 2h for small h', cx, ry + 327, C.emerald, 11, 'center');
        }
      }
    } else if (type === 'grav_rotation') {
      var lamDeg = userLab && Number.isFinite(lp.lat) ? lp.lat : 30;
      var spinMul = userLab && Number.isFinite(lp.spin) ? lp.spin : 1;
      var lamRad = lamDeg * Math.PI / 180;
      var ex = cx - 28, ey = ry + 190;
      ctx.fillStyle = 'rgba(29,78,216,0.12)'; ctx.strokeStyle = C.cyan; ctx.lineWidth = 2;
      ctx.beginPath(); ctx.ellipse(ex, ey, 80, 62, 0, 0, Math.PI * 2); ctx.fill(); ctx.stroke();
      ctx.strokeStyle = C.amber; ctx.beginPath(); ctx.moveTo(ex, ry + 112); ctx.lineTo(ex, ry + 268); ctx.stroke();
      var px = ex + 80 * Math.cos(lamRad), py = ey - 62 * Math.sin(lamRad);
      drawNodeCircle(ctx, px, py, 6, C.coral);
      var cfLen = Math.min(72, 18 + (spinMul / 17) * 54 * Math.cos(lamRad));
      if (cfLen > 4) drawArrow(ctx, px, py, px + cfLen, py, C.coral);
      var gRatio = Math.max(0, 1 - Math.pow(spinMul / 17, 2) * Math.pow(Math.cos(lamRad), 2));
      label('λ = ' + lamDeg.toFixed(0) + '° · ω = ' + spinMul.toFixed(1) + 'ω₀', cx, ry + 283, C.amber, 9.5, 'center');
      label('g_eff = ' + (gRatio * 100).toFixed(1) + '% g₀  (Pole unchanged)', cx, ry + 328, C.text, 9.5, 'center');
    } else if (type === 'grav_potential_well') {
      var gx = rx + 44, gy = ry + 236;
      axis(gx, gy, rx + 337, gy); axis(gx, ry + 73, gx, ry + 321);
      label('V = 0', rx + 330, gy - 8, C.muted, 9, 'right');
      ctx.strokeStyle = C.cyan; ctx.lineWidth = 2.4; ctx.beginPath();
      ctx.moveTo(gx + 3, gy + 82); ctx.lineTo(gx + 102, gy + 82);
      for (var i = 1; i <= 22; i++) { var x = i / 22; ctx.lineTo(gx + 102 + x * 183, gy + 82 / (1 + x * 4)); }
      ctx.stroke();
      ctx.strokeStyle = C.emerald; ctx.beginPath();
      ctx.moveTo(gx + 3, gy + 126); ctx.quadraticCurveTo(gx + 75, gy + 124, gx + 102, gy + 82);
      for (var j = 1; j <= 22; j++) { var x2 = j / 22; ctx.lineTo(gx + 102 + x2 * 183, gy + 82 / (1 + x2 * 4)); }
      ctx.stroke();
      label('Shell: flat –GM/R', rx + 54, ry + 340, C.cyan, 9);
      label('Solid: –1.5 GM/R center', rx + 190, ry + 340, C.emerald, 9);
    } else if (type === 'grav_energy_lift') {
      var lifts = [['R', 0.5], ['2R', 2 / 3], ['3R', 0.75], ['∞', 1]];
      lifts.forEach(function(item, i) {
        var x = rx + 35 + i * 82, bh = 108 * item[1] * (0.94 + 0.06 * Math.sin(t * 2 + i));
        label(item[0], x + 24, ry + 84, C.text, 10, 'center');
        roundRect(ctx, x, ry + 218 - bh, 48, bh, 5); ctx.fillStyle = [C.cyan, C.emerald, C.amber, C.violet][i]; ctx.fill();
        label((item[1] === 1 ? '1.0' : item[1].toFixed(2)) + ' mgR', x + 24, ry + 235, C.text, 8.5, 'center');
      });
      label('Lifting work W = mgR·h/(R+h)', cx, ry + 62, C.cyan, 10.5, 'center');
      label('Launch v = k·v_e ⇒ h_max = R·k²/(1–k²)', cx, ry + 305, C.text, 9, 'center');
    } else if (type === 'grav_escape') {
      var px = rx + 104, py = ry + 204;
      var vRatio = userLab && Number.isFinite(lp.vRatio) ? lp.vRatio : 1.0;
      drawNodeCircle(ctx, px, py, 36, C.cyan);
      var trajCol = vRatio < 0.99 ? C.coral : (vRatio <= 1.03 ? C.amber : C.emerald);
      ctx.strokeStyle = trajCol; ctx.lineWidth = 2.6; ctx.beginPath();
      if (vRatio < 0.99) {
        var rEll = 44 + vRatio * 55;
        ctx.ellipse(px + rEll * 0.25, py, rEll, rEll * 0.65, 0, 0, Math.PI * 2);
      } else {
        ctx.moveTo(px + 36, py);
        ctx.quadraticCurveTo(px + 95, py - 35 * vRatio, rx + rw - 16, py - 90 * vRatio);
      }
      ctx.stroke();
      var vInf = vRatio > 1 ? Math.sqrt(vRatio * vRatio - 1) * 11.2 : 0;
      label('v / v_e = ' + vRatio.toFixed(2) + (vRatio < 1 ? ' (Bound)' : ' (Escapes!)'), rx + 168, ry + 91, trajCol, 9.5);
      label('v_e = 11.2 km/s (All Angles)', rx + 168, ry + 126, C.text, 8.5);
      label(vRatio > 1 ? ('v∞ = ' + vInf.toFixed(2) + ' km/s') : 'v∞ = 0 (Falls back)', rx + 168, ry + 161, C.cyan, 9);
      label('v_e = √(–2V)  |  Center: √(3gR)', rx + 168, ry + 196, C.emerald, 8.5);
    } else if (type === 'grav_atmosphere') {
      var boxes = [[rx + 14, 'MOON', '2.38 km/s', C.cyan], [rx + 191, 'EARTH', '11.2 km/s', C.emerald]];
      boxes.forEach(function(b, i) {
        roundRect(ctx, b[0], ry + 55, 162, 204, 10); ctx.fillStyle = '#FFFFFF'; ctx.fill();
        ctx.strokeStyle = b[3]; ctx.stroke();
        label(b[1], b[0] + 81, ry + 80, b[3], 11, 'center');
        label('v_e = ' + b[2], b[0] + 81, ry + 104, C.text, 9, 'center');
        drawNodeCircle(ctx, b[0] + 81, ry + 207, 27, b[3]);
        label(i === 0 ? 'Gas escapes' : 'Gas trapped', b[0] + 81, ry + 280, b[3], 9, 'center');
      });
      label('v_rms = √(3RT/M)', cx, ry + 329, C.text, 11, 'center');
    } else if (type === 'grav_satellite_energy') {
      var px = rx + 104, py = ry + 183;
      var rOrb = userLab && Number.isFinite(lp.rOrb) ? lp.rOrb : 2.0;
      var orbPx = Math.max(38, Math.min(82, 28 + rOrb * 12));
      ctx.strokeStyle = C.cyan; ctx.lineWidth = 2; ctx.beginPath(); ctx.arc(px, py, orbPx, 0, Math.PI * 2); ctx.stroke();
      drawNodeCircle(ctx, px, py, 23, C.amber);
      var sa = t * (1.6 / Math.sqrt(rOrb)), sx = px + orbPx * Math.cos(sa), sy = py + orbPx * Math.sin(sa);
      drawNodeCircle(ctx, sx, sy, 8, C.cyan);
      drawArrow(ctx, sx, sy, sx - 26 * Math.sin(sa), sy + 26 * Math.cos(sa), C.emerald);
      label('r = ' + rOrb.toFixed(1) + 'R · v_o = ' + (7.91 / Math.sqrt(rOrb)).toFixed(2) + ' km/s', px, ry + 290, C.text, 8.5, 'center');
      var axisY = ry + 222; axis(rx + 207, axisY, rx + 350, axisY);
      var eScale = 2.0 / rOrb;
      if (stageVisible(1)) {
        [['K (+1)', 1 * eScale, C.emerald], ['U (–2)', -2 * eScale, C.cyan], ['E (–1)', -1 * eScale, C.coral]].forEach(function(bar, i) {
          var x = rx + 220 + i * 42, h = Math.min(68, Math.abs(bar[1]) * 28);
          ctx.fillStyle = bar[2]; ctx.fillRect(x, bar[1] > 0 ? axisY - h : axisY, 25, h);
          label(bar[0], x + 12, ry + 300, bar[2], 7.5, 'center');
        });
      }
      label('Virial: 2K + U = 0', rx + 284, ry + 111, C.amber, 9, 'center');
      label('+41.4% v_o to escape', rx + 284, ry + 337, C.text, 8.5, 'center');
    } else if (type === 'grav_drag_hohmann') {
      var ox = cx - 8, oy = ry + 188;
      ctx.strokeStyle = C.cyan; ctx.beginPath(); ctx.arc(ox, oy, 48, 0, Math.PI * 2); ctx.stroke();
      ctx.strokeStyle = C.emerald; ctx.beginPath(); ctx.arc(ox, oy, 111, 0, Math.PI * 2); ctx.stroke();
      ctx.setLineDash([5, 4]); ctx.strokeStyle = C.amber;
      ctx.beginPath(); ctx.ellipse(ox, oy, 80, 48, 0, Math.PI, Math.PI * 2); ctx.stroke(); ctx.setLineDash([]);
      drawNodeCircle(ctx, ox, oy, 23, C.cyan);
      var a = t * 0.8; drawNodeCircle(ctx, ox + 80 * Math.cos(a), oy - 48 * Math.sin(a), 6, C.amber);
      label('Drag paradox: E↓ ⇒ r↓ ⇒ v_o↑', cx, ry + 312, C.text, 9, 'center');
      label('Crash t = T/(4√2)', cx, ry + 337, C.coral, 10, 'center');
    } else if (type === 'grav_geostationary') {
      var ex = cx - 2, ey = ry + 208;
      drawNodeCircle(ctx, ex, ey, 32, C.cyan);
      ctx.strokeStyle = C.emerald; ctx.lineWidth = 2; ctx.beginPath(); ctx.ellipse(ex, ey, 145, 57, 0, 0, Math.PI * 2); ctx.stroke();
      for (var i = 0; i < 3; i++) { var ag = t * 0.34 + i * 2 * Math.PI / 3; drawNodeCircle(ctx, ex + 145 * Math.cos(ag), ey + 57 * Math.sin(ag), 7, C.amber); }
      label('Clarke Belt: h ≈ 35,800 km, T = 24 hr', cx, ry + 82, C.emerald, 9, 'center');
      label('Polar N–S: 500–800 km, T ≈ 100 min', cx, ry + 337, C.text, 8.5, 'center');
    } else if (type === 'grav_weightless') {
      ctx.strokeStyle = C.cyan; ctx.lineWidth = 2; ctx.strokeRect(rx + 65, ry + 92, 238, 158);
      var bob = Math.sin(t * 1.7) * 5;
      drawNodeCircle(ctx, cx - 26, ry + 174 + bob, 11, C.amber);
      drawNodeCircle(ctx, cx + 64, ry + 155 + Math.sin(t * 1.2) * 4, 7, C.cyan);
      drawArrow(ctx, cx + 90, ry + 132, cx + 90, ry + 195, C.coral);
      label('m g(r) – N = m a_c ⇒ N = 0', cx, ry + 287, C.amber, 10, 'center');
      label('Pendulum stops · spring-mass works', cx, ry + 328, C.text, 9, 'center');
    } else if (type === 'grav_tunnel_shm') {
      var ex = rx + 171, ey = ry + 207;
      ctx.strokeStyle = C.cyan; ctx.lineWidth = 2; ctx.beginPath(); ctx.arc(ex, ey, 107, 0, Math.PI * 2); ctx.stroke();
      ctx.strokeStyle = C.amber; ctx.lineWidth = 4; ctx.beginPath(); ctx.moveTo(ex - 107, ey); ctx.lineTo(ex + 107, ey); ctx.stroke();
      ctx.strokeStyle = C.emerald; ctx.lineWidth = 4; ctx.beginPath(); ctx.moveTo(ex - 77, ey + 55); ctx.lineTo(ex + 77, ey + 55); ctx.stroke();
      drawNodeCircle(ctx, ex - 95 * Math.cos(t * 1.6), ey, 6, C.amber);
      drawNodeCircle(ctx, ex + 68 * Math.cos(t * 1.6), ey + 55, 6, C.emerald);
      label('Both: cos(ωt) · T = 2π√(R/g) ≈ 84.6 min', cx, ry + 341, C.text, 8.5, 'center');
    } else if (type === 'grav_kepler_ellipse') {
      var ecc = userLab && Number.isFinite(lp.ecc) ? lp.ecc : 0.65;
      var ox = cx - 10, oy = ry + 188, a = 128, b = Math.max(42, a * Math.sqrt(Math.max(0.05, 1 - ecc * ecc)));
      ctx.strokeStyle = C.cyan; ctx.lineWidth = 2; ctx.beginPath(); ctx.ellipse(ox, oy, a, b, 0, 0, Math.PI * 2); ctx.stroke();
      var focus = ox - a * ecc; drawNodeCircle(ctx, focus, oy, 12, C.amber);
      var mean = userLab && Number.isFinite(lp.phase) ? lp.phase : (t * 0.48);
      var E = mean + ecc * Math.sin(mean);
      var px = ox + a * Math.cos(E), py = oy + b * Math.sin(E);
      drawNodeCircle(ctx, px, py, 8, C.cyan);
      if (stageVisible(1)) {
        ctx.fillStyle = 'rgba(217,119,6,0.16)'; ctx.beginPath(); ctx.moveTo(focus, oy); ctx.lineTo(ox - a, oy); ctx.ellipse(ox, oy, a, b, 0, Math.PI, Math.PI * 1.38); ctx.closePath(); ctx.fill();
      }
      var vpVa = (1 + ecc) / Math.max(0.05, 1 - ecc);
      label('e = ' + ecc.toFixed(2) + ' · v_p/v_a = ' + vpVa.toFixed(2), cx, ry + 305, C.amber, 9.5, 'center');
      if (stageVisible(2)) label('dA/dt = L/(2m) · T² ∝ a³', cx, ry + 326, C.emerald, 9, 'center');
    } else if (type === 'grav_binary_stars') {
      var mx = cx, my = ry + 182, r1 = 58, r2 = 29, a = t * 0.65;
      ctx.strokeStyle = C.cyan; ctx.beginPath(); ctx.arc(mx, my, r1, 0, Math.PI * 2); ctx.stroke();
      ctx.strokeStyle = C.emerald; ctx.beginPath(); ctx.arc(mx, my, r2, 0, Math.PI * 2); ctx.stroke();
      var x1 = mx + r1 * Math.cos(a), y1 = my + r1 * Math.sin(a);
      var x2 = mx - r2 * Math.cos(a), y2 = my - r2 * Math.sin(a);
      drawNodeCircle(ctx, x1, y1, 17, C.cyan); drawNodeCircle(ctx, x2, y2, 24, C.amber);
      drawNodeCircle(ctx, mx, my, 4, C.coral);
      label('M', x1, y1 + 4, '#FFFFFF', 10, 'center'); label('2M', x2, y2 + 4, '#FFFFFF', 10, 'center');
      label('Same ω & T = 2π√[d³/G(m₁+m₂)]', cx, ry + 311, C.emerald, 8.5, 'center');
      label('r₁/r₂ = v₁/v₂ = K₁/K₂ = m₂/m₁', cx, ry + 337, C.amber, 8, 'center');
    } else if (type === 'grav_tides') {
      var ex = rx + 157, ey = ry + 199;
      ctx.strokeStyle = C.cyan; ctx.lineWidth = 2; ctx.beginPath(); ctx.ellipse(ex, ey, 129 + 7 * Math.sin(t * 2), 80, 0, 0, Math.PI * 2); ctx.stroke();
      drawNodeCircle(ctx, ex + 153, ey - 5, 17, C.amber); label('Moon', ex + 152, ey + 24, C.text, 8, 'center');
      drawNodeCircle(ctx, ex, ey, 31, C.cyan);
      drawArrow(ctx, ex - 68, ey, ex - 116, ey, C.coral); drawArrow(ctx, ex + 68, ey, ex + 116, ey, C.coral);
      label('ΔF = (2GMm Δr)/r³ ∝ M/r³', cx, ry + 308, C.text, 9, 'center');
      label('Core P_c = 3GM²/(8πR⁴)', cx, ry + 337, C.amber, 10, 'center');
    } else if (type === 'tetrahedral') {
      var a = t * 0.8;
      var pts3 = [[0, -1, 0], [0.94, 0.33, 0], [-0.47, 0.33, 0.81], [-0.47, 0.33, -0.81]];
      pts3.forEach(function(p) {
        var xr = p[0] * Math.cos(a) - p[2] * Math.sin(a);
        var zr = p[0] * Math.sin(a) + p[2] * Math.cos(a);
        var x = cx + xr * 86, y = cy - 38 + p[1] * 86 + zr * 15;
        ctx.strokeStyle = zr > 0 ? C.cyan : '#93C5FD'; ctx.lineWidth = zr > 0 ? 4 : 2;
        ctx.beginPath(); ctx.moveTo(cx, cy - 38); ctx.lineTo(x, y); ctx.stroke();
        drawNodeCircle(ctx, x, y, zr > 0 ? 11 : 8, C.emerald);
        label('H', x, y + 4, '#FFFFFF', 10, 'center');
      });
      drawNodeCircle(ctx, cx, cy - 38, 16, C.cyan);
      label('C', cx, cy - 34, '#FFFFFF', 13, 'center');
      label("109° 28' Tetrahedral", cx, cy + 68, C.amber, 11.5, 'center');
      var catBars = [['C–C', 335, C.cyan], ['Si–Si', 220, C.amber], ['Ge–Ge', 167, C.coral]];
      ctx.textAlign = 'left';
      catBars.forEach(function(b, i) {
        var bx = rx + 22, by = ry + 264 + i * 24;
        var w = (b[1] / 350) * 195 * Math.min(1, 0.45 + 0.55 * Math.abs(Math.sin(t * 0.4 + 1)));
        ctx.fillStyle = C.muted; ctx.font = 'bold 10.5px ui-monospace, monospace'; ctx.fillText(b[0], bx, by + 11);
        ctx.fillStyle = b[2]; roundRect(ctx, bx + 48, by, w, 13, 4); ctx.fill();
        ctx.fillStyle = C.text; ctx.fillText(b[1] + ' kJ/mol', bx + 54 + w, by + 11);
      });
    } else if (type === 'hybridisation') {
      var specs = [
        { name: 'sp³ (25% s)', ang: "109°28'", col: C.cyan, len: 54, y: ry + 86 },
        { name: 'sp² (33% s)', ang: '120° Planar', col: C.emerald, len: 44, y: ry + 174 },
        { name: 'sp (50% s)', ang: '180° Linear', col: C.coral, len: 34, y: ry + 262 }
      ];
      var hybSel = userLab && Number.isFinite(lp.hybIdx) ? Math.round(lp.hybIdx) : -1;
      specs.forEach(function(s, i) {
        if (i === hybSel) {
          roundRect(ctx, rx + 14, s.y - 34, rw - 28, 68, 10);
          ctx.fillStyle = '#DBEAFE'; ctx.fill();
          ctx.strokeStyle = s.col; ctx.lineWidth = 1.8; ctx.stroke();
        }
        var pulse = i === hybSel ? 1.09 : (1 + 0.05 * Math.sin(t * 2 + i));
        ctx.save();
        ctx.translate(rx + 118, s.y);
        ctx.fillStyle = s.col + '22'; ctx.strokeStyle = s.col; ctx.lineWidth = 2.2;
        ctx.beginPath(); ctx.ellipse(s.len * 0.55 * pulse, 0, s.len * 0.65 * pulse, 18 + i * 3, 0, 0, Math.PI * 2); ctx.fill(); ctx.stroke();
        ctx.beginPath(); ctx.ellipse(-14, 0, 14, 10, 0, 0, Math.PI * 2); ctx.fill(); ctx.stroke();
        drawNodeCircle(ctx, 0, 0, 5, C.amber);
        ctx.restore();
        ctx.fillStyle = s.col; ctx.font = 'bold 13px sans-serif'; ctx.textAlign = 'left';
        ctx.fillText(s.name, rx + 202, s.y - 4);
        ctx.fillStyle = C.muted; ctx.font = '12px ui-monospace, monospace';
        ctx.fillText(s.ang, rx + 202, s.y + 15);
      });
      label('Higher % s-char ⇒ Shorter, Stronger, More EN', cx, ry + 325, C.cyan, 11, 'center');
    } else if (type === 'bond_graph') {
      var bondData = [
        ['C–C (sp³)', 1.54, 83, C.cyan],
        ['C–C (sp²)', 1.48, 92, C.violet],
        ['C–C (sp)', 1.38, 104, C.amber],
        ['C=C', 1.34, 171, C.emerald],
        ['C≡C', 1.20, 230, C.coral]
      ];
      ctx.textAlign = 'left';
      ctx.fillStyle = C.muted; ctx.font = 'bold 10.5px ui-monospace, monospace';
      ctx.fillText('Bond        Length (Å)   BDE (kcal/mol)', rx + 18, ry + 54);
      bondData.forEach(function(d, i) {
        var y = ry + 78 + i * 48;
        ctx.fillStyle = C.text; ctx.font = 'bold 11.5px ui-monospace, monospace'; ctx.fillText(d[0], rx + 18, y + 12);
        var lw = (d[1] / 1.65) * 86;
        ctx.fillStyle = '#DBEAFE'; roundRect(ctx, rx + 102, y, lw, 15, 4); ctx.fill();
        ctx.fillStyle = C.cyan; ctx.font = 'bold 10.5px ui-monospace, monospace'; ctx.fillText(d[1].toFixed(2), rx + 106, y + 11);
        var bw = (d[2] / 245) * 132 * (0.86 + 0.14 * Math.sin(t * 1.5 + i));
        ctx.fillStyle = d[3]; roundRect(ctx, rx + 202, y, bw, 15, 4); ctx.fill();
        ctx.fillStyle = '#FFFFFF'; ctx.font = 'bold 10.5px ui-monospace, monospace'; ctx.fillText(String(d[2]), rx + 208, y + 11);
      });
      label('Length ↓   ⇒   Bond Strength ↑', cx, ry + 328, C.amber, 11.5, 'center');
    } else if (type === 'structural_rep') {
      ctx.strokeStyle = C.cyan; ctx.lineWidth = 3;
      ctx.beginPath();
      var zpts = [[rx + 35, ry + 115], [rx + 85, ry + 75], [rx + 135, ry + 115], [rx + 185, ry + 75], [rx + 235, ry + 115]];
      zpts.forEach(function(p, i) { if (i) ctx.lineTo(p[0], p[1]); else ctx.moveTo(p[0], p[1]); });
      ctx.stroke();
      label('Bond-Line Zig-Zag (Pentane)', rx + 35, ry + 58, C.emerald, 11.5);
      ctx.strokeStyle = C.amber; ctx.lineWidth = 3;
      ctx.beginPath(); ctx.moveTo(rx + 40, ry + 190); ctx.lineTo(rx + 320, ry + 190); ctx.stroke();
      ctx.beginPath(); ctx.moveTo(rx + 130, ry + 183); ctx.lineTo(rx + 230, ry + 183); ctx.stroke();
      ctx.beginPath(); ctx.moveTo(rx + 130, ry + 197); ctx.lineTo(rx + 230, ry + 197); ctx.stroke();
      label('Alkyne MUST be 180° Linear!', rx + 55, ry + 168, C.amber, 11.5);
      var wx = cx, wy = ry + 275;
      ctx.strokeStyle = C.text; ctx.lineWidth = 2.5;
      ctx.beginPath(); ctx.moveTo(wx, wy); ctx.lineTo(wx, wy - 45); ctx.moveTo(wx, wy); ctx.lineTo(wx - 50, wy + 25); ctx.stroke();
      ctx.fillStyle = C.cyan;
      ctx.beginPath(); ctx.moveTo(wx, wy); ctx.lineTo(wx + 55, wy + 20); ctx.lineTo(wx + 48, wy + 34); ctx.closePath(); ctx.fill();
      ctx.strokeStyle = C.coral; ctx.lineWidth = 2;
      for (var k = 1; k <= 5; k++) {
        ctx.beginPath(); ctx.moveTo(wx + k * 8, wy - k * 5 - k * 1.1); ctx.lineTo(wx + k * 8, wy - k * 5 + k * 1.1); ctx.stroke();
      }
      label('▲ Toward You', wx + 60, wy + 32, C.cyan, 10.5);
      label('⋯ Away', wx + 55, wy - 25, C.coral, 10.5);
    } else if (type === 'classification_tree' || type === 'isomer_tree') {
      var rootLabel = type === 'classification_tree' ? 'Organic Skeletons' : 'Isomerism';
      var branches = type === 'classification_tree'
        ? [['Acyclic', 'Straight / Branched', C.cyan], ['Homocyclic', 'Alicyclic / Aromatic', C.emerald], ['Heterocyclic', 'THF / Furan / Pyridine', C.amber]]
        : [['Chain & Position', 'Skeleton / Locant', C.cyan], ['Functional & Ring', 'ROH↔ROR / C3H6', C.emerald], ['Metamer & Tautomer', '–O– / Keto ⇌ Enol', C.amber]];
      roundRect(ctx, cx - 88, ry + 44, 176, 34, 8); ctx.fillStyle = '#EDE9FE'; ctx.fill(); ctx.strokeStyle = C.violet; ctx.lineWidth = 1.6; ctx.stroke();
      ctx.fillStyle = C.violet; ctx.font = 'bold 13px sans-serif'; ctx.textAlign = 'center'; ctx.fillText(rootLabel, cx, ry + 66);
      branches.forEach(function(b, i) {
        var bx = rx + 62 + i * 122, by = ry + 148;
        ctx.strokeStyle = b[2]; ctx.lineWidth = 2;
        ctx.beginPath(); ctx.moveTo(cx, ry + 78); ctx.lineTo(bx, by - 18); ctx.stroke();
        roundRect(ctx, bx - 54, by - 18, 108, 64, 9); ctx.fillStyle = '#FFFFFF'; ctx.fill(); ctx.stroke();
        ctx.fillStyle = b[2]; ctx.font = 'bold 11px sans-serif'; ctx.fillText(b[0], bx, by + 6);
        ctx.fillStyle = C.muted; ctx.font = '9.5px ui-monospace, monospace'; ctx.fillText(b[1], bx, by + 26);
      });
      if (type === 'isomer_tree') {
        label('CH3–C(=O)–CH3   ⇌   CH2=C(OH)–CH3', cx, ry + 276, C.text, 12, 'center');
        drawCurvedElectronArrow(ctx, cx - 100, ry + 256, cx - 50, ry + 226, cx - 10, ry + 256, t, C.amber);
        label('1,3-Migration of α-H (Dynamic Equilibrium)', cx, ry + 308, C.emerald, 11, 'center');
      } else {
        var drawPoly = function(px, py, sides, r, lbl, hetero) {
          ctx.beginPath();
          for (var p = 0; p < sides; p++) {
            var ang = -Math.PI / 2 + p * 2 * Math.PI / sides;
            var x = px + r * Math.cos(ang), y = py + r * Math.sin(ang);
            if (p) ctx.lineTo(x, y); else ctx.moveTo(x, y);
          }
          ctx.closePath(); ctx.strokeStyle = C.cyan; ctx.lineWidth = 2.2; ctx.stroke();
          ctx.beginPath(); ctx.arc(px, py, r * 0.52, 0, Math.PI * 2); ctx.strokeStyle = C.amber; ctx.lineWidth = 1.5; ctx.stroke();
          label(hetero, px, py + r + 4, C.coral, 11.5, 'center');
          label(lbl, px, py + r + 20, C.muted, 10, 'center');
        };
        drawPoly(cx - 88, ry + 264, 5, 27, 'Furan (6π)', 'O');
        drawPoly(cx + 2, ry + 264, 5, 27, 'Pyrrole (6π)', 'NH');
        drawPoly(cx + 92, ry + 264, 6, 27, 'Pyridine (6π)', 'N');
      }
    } else if (type === 'iupac_builder' || type === 'functional_grid') {
      var slots = type === 'iupac_builder'
        ? [['2° Prefix', '3-chloro', C.coral], ['1° Prefix', '(cyclo)', C.violet], ['Word Root', 'but', C.cyan], ['1° Suffix', 'an(e)', C.amber], ['2° Suffix', '-1-ol', C.emerald]]
        : [['Alcohol', '–OH (H-bond)', C.emerald], ['Aldehyde', '–CHO (C-1)', C.cyan], ['Carboxyl', '–COOH', C.coral], ['Ketone', '>C=O', C.amber], ['Amine', '–NH2', C.violet]];
      var activeSlot = Math.floor(t * 0.9) % slots.length;
      slots.forEach(function(sl, i) {
        var y = ry + 48 + i * 54;
        var glow = i === activeSlot;
        roundRect(ctx, rx + 22, y, rw - 44, 42, 9);
        ctx.fillStyle = glow ? '#DBEAFE' : '#FFFFFF';
        ctx.fill();
        ctx.strokeStyle = glow ? sl[2] : '#CBD5E1';
        ctx.lineWidth = glow ? 2.4 : 1.2;
        ctx.stroke();
        ctx.fillStyle = sl[2]; ctx.font = 'bold 12.5px ui-monospace, monospace'; ctx.textAlign = 'left';
        ctx.fillText(sl[0], rx + 36, y + 26);
        ctx.fillStyle = C.text; ctx.font = 'bold 12.5px sans-serif'; ctx.textAlign = 'right';
        ctx.fillText(sl[1], rx + rw - 36, y + 26);
      });
    } else if (type === 'alkane_chain') {
      var cpts = [[rx + 35, ry + 145], [rx + 82, ry + 95], [rx + 130, ry + 145], [rx + 178, ry + 95], [rx + 226, ry + 145], [rx + 274, ry + 95], [rx + 322, ry + 145]];
      ctx.strokeStyle = C.cyan; ctx.lineWidth = 3.5;
      ctx.beginPath(); cpts.forEach(function(p, i) { if (i) ctx.lineTo(p[0], p[1]); else ctx.moveTo(p[0], p[1]); }); ctx.stroke();
      ctx.strokeStyle = C.emerald; ctx.lineWidth = 3;
      ctx.beginPath(); ctx.moveTo(cpts[2][0], cpts[2][1]); ctx.lineTo(cpts[2][0], cpts[2][1] + 42); ctx.stroke();
      ctx.beginPath(); ctx.moveTo(cpts[4][0], cpts[4][1]); ctx.lineTo(cpts[4][0], cpts[4][1] + 32); ctx.stroke();
      label('–C2H5 (3)', cpts[2][0], cpts[2][1] + 56, C.emerald, 10.5, 'center');
      label('–CH3 (5)', cpts[4][0], cpts[4][1] + 46, C.emerald, 10.5, 'center');
      var step = Math.floor(t * 2) % 7;
      cpts.forEach(function(p, i) {
        drawNodeCircle(ctx, p[0], p[1], i === step ? 12 : 9, i === step ? C.amber : C.cyan);
        label(String(i + 1), p[0], p[1] + 4, '#FFFFFF', 10.5, 'center');
      });
      label('3-Ethyl-5-methylheptane (Alphabet Tie-Breaker)', cx, ry + 62, C.amber, 11, 'center');
      ctx.strokeStyle = C.violet; ctx.lineWidth = 2.5;
      ctx.strokeRect(cx - 58, ry + 235, 116, 62);
      ctx.beginPath(); ctx.moveTo(cx, ry + 235); ctx.lineTo(cx, ry + 297); ctx.stroke();
      drawNodeCircle(ctx, cx, ry + 235, 6, C.amber);
      drawNodeCircle(ctx, cx, ry + 297, 6, C.amber);
      label('Bicyclo[2.2.0]hexane · Bridgeheads Marked', cx, ry + 320, C.violet, 11, 'center');
    } else if (type === 'polyfunctional_ladder') {
      var groups = ['–COOH (oic acid)', '–SO3H (sulphonic)', '–COOR (oate)', '–COCl (oyl chl.)', '–CONH2 (amide)', '–CN (nitrile)', '–CHO (al / oxo)', '>C=O (one / oxo)', '–OH (ol / hydroxy)', '–NH2 (amine)'];
      var hi = Math.floor(t * 1.4) % groups.length;
      groups.forEach(function(g, i) {
        var y = ry + 42 + i * 28;
        var isHi = i === hi;
        roundRect(ctx, rx + 24, y, rw - 48, 23, 6);
        ctx.fillStyle = isHi ? '#FEF3C7' : '#FFFFFF';
        ctx.fill();
        ctx.strokeStyle = isHi ? C.amber : '#CBD5E1'; ctx.lineWidth = isHi ? 1.8 : 1; ctx.stroke();
        ctx.fillStyle = isHi ? '#92400E' : C.text; ctx.font = (isHi ? 'bold ' : '') + '11.5px ui-monospace, monospace'; ctx.textAlign = 'left';
        ctx.fillText((i + 1) + '. ' + g, rx + 34, y + 16);
      });
    } else if (type === 'dbe_calc') {
      roundRect(ctx, rx + 18, ry + 46, rw - 36, 54, 10);
      ctx.fillStyle = '#DBEAFE'; ctx.fill(); ctx.strokeStyle = C.cyan; ctx.lineWidth = 1.6; ctx.stroke();
      label('DBE = C + 1 – (H + X – N)/2', cx, ry + 79, '#1E3A8A', 15, 'center');
      var dbeBoxes = [['2 Alkynes', 'But-1-yne\nBut-2-yne', C.cyan], ['2 Dienes', '1,3- & 1,2-\nButadiene', C.emerald], ['4 Cyclo', 'Cyclobutene\n+ 3 C3-rings', C.amber], ['1 Bicyclo', '[1.1.0]\nButane', C.coral]];
      dbeBoxes.forEach(function(bxItem, i) {
        var bx = rx + 22 + (i % 2) * 168, by = ry + 124 + Math.floor(i / 2) * 86;
        roundRect(ctx, bx, by, 156, 72, 9);
        ctx.fillStyle = '#FFFFFF'; ctx.fill(); ctx.strokeStyle = bxItem[2]; ctx.lineWidth = 1.6; ctx.stroke();
        ctx.textAlign = 'center'; ctx.fillStyle = bxItem[2]; ctx.font = 'bold 12.5px sans-serif'; ctx.fillText(bxItem[0], bx + 78, by + 23);
        ctx.fillStyle = C.text; ctx.font = '10.5px ui-monospace, monospace';
        bxItem[1].split('\n').forEach(function(ln, k) { ctx.fillText(ln, bx + 78, by + 43 + k * 15); });
      });
      label('Total C4H6 Isomers = 2 + 2 + 4 + 1 = 9', cx, ry + 324, C.emerald, 11.5, 'center');
    } else if (type === 'chirality_mirror') {
      ctx.setLineDash([6, 5]); ctx.strokeStyle = C.amber; ctx.lineWidth = 2;
      ctx.beginPath(); ctx.moveTo(cx, ry + 44); ctx.lineTo(cx, ry + 260); ctx.stroke();
      ctx.setLineDash([]);
      label('MIRROR PLANE', cx, ry + 275, C.amber, 10.5, 'center');
      var drawChiral = function(px, py, flip, lbl, col) {
        var wob = Math.sin(t * 1.5) * 3;
        ctx.strokeStyle = col; ctx.lineWidth = 2.6;
        ctx.beginPath();
        ctx.moveTo(px, py); ctx.lineTo(px, py - 56);
        ctx.moveTo(px, py); ctx.lineTo(px - flip * 52, py + 26 + wob);
        ctx.moveTo(px, py); ctx.lineTo(px + flip * 50, py + 12);
        ctx.moveTo(px, py); ctx.lineTo(px + flip * 24, py + 52);
        ctx.stroke();
        drawNodeCircle(ctx, px, py, 11, col);
        label('C*', px, py + 4, '#FFFFFF', 10.5, 'center');
        label('COOH', px, py - 63, C.text, 10.5, 'center');
        label('OH', px + flip * 60, py + 15, C.emerald, 10.5, 'center');
        label('CH3', px - flip * 58, py + 38, C.coral, 10.5, 'center');
        label('H', px + flip * 28, py + 66, C.muted, 10.5, 'center');
        label(lbl, px, py + 94, col, 11, 'center');
      };
      drawChiral(cx - 88, ry + 140, 1, '(+)-Lactic Acid', C.cyan);
      drawChiral(cx + 88, ry + 140, -1, '(–)-Lactic Acid', C.violet);
      label('Non-Superimposable ⇒ Optically Active', cx, ry + 318, C.coral, 11, 'center');
    } else if (type === 'fischer_ez') {
      var fx = rx + 95, fy = ry + 155;
      ctx.strokeStyle = C.cyan; ctx.lineWidth = 3;
      ctx.beginPath(); ctx.moveTo(fx, fy - 60); ctx.lineTo(fx, fy + 60); ctx.stroke();
      ctx.strokeStyle = C.amber; ctx.lineWidth = 4;
      ctx.beginPath(); ctx.moveTo(fx - 50, fy); ctx.lineTo(fx + 50, fy); ctx.stroke();
      label('COOH (C-1)', fx, fy - 68, C.text, 10.5, 'center');
      label('CH3', fx, fy + 76, C.text, 10.5, 'center');
      label('OH', fx + 62, fy + 4, C.emerald, 10.5, 'center');
      label('H', fx - 60, fy + 4, C.muted, 10.5, 'center');
      label('Horiz = Toward You', fx, fy + 100, C.amber, 10, 'center');
      var ex = rx + 265, ey = ry + 155;
      ctx.strokeStyle = C.cyan; ctx.lineWidth = 3;
      ctx.beginPath(); ctx.moveTo(ex - 26, ey - 4); ctx.lineTo(ex + 26, ey - 4); ctx.moveTo(ex - 26, ey + 4); ctx.lineTo(ex + 26, ey + 4); ctx.stroke();
      ctx.beginPath();
      ctx.moveTo(ex - 26, ey); ctx.lineTo(ex - 56, ey - 36);
      ctx.moveTo(ex - 26, ey); ctx.lineTo(ex - 56, ey + 36);
      ctx.moveTo(ex + 26, ey); ctx.lineTo(ex + 56, ey - 36);
      ctx.moveTo(ex + 26, ey); ctx.lineTo(ex + 56, ey + 36);
      ctx.stroke();
      label('Br [1]', ex - 60, ey - 44, C.coral, 10.5, 'center');
      label('Cl [1]', ex + 60, ey - 44, C.coral, 10.5, 'center');
      label('H [2]', ex - 60, ey + 50, C.muted, 10.5, 'center');
      label('CH3 [2]', ex + 62, ey + 50, C.muted, 10.5, 'center');
      label('Z-Isomer (Same Side)', ex, ey + 88, C.emerald, 11, 'center');
      label('Maleic sol. 788 vs Fumaric 0.7 g/100mL', cx, ry + 322, C.amber, 10.5, 'center');
    } else if (type === 'inductive_flow') {
      var xs = [rx + 52, rx + 130, rx + 208, rx + 295];
      var y = ry + 110;
      ctx.strokeStyle = C.cyan; ctx.lineWidth = 3;
      ctx.beginPath(); ctx.moveTo(xs[0], y); ctx.lineTo(xs[3], y); ctx.stroke();
      var shift = (t * 28) % 58;
      [0, 1, 2].forEach(function(i) {
        var ax = xs[i] + 15 + shift * 0.7;
        drawArrow(ctx, ax - 14, y, ax, y, C.coral, 2.2);
      });
      var ilbls = [['C3', 'δδδ+', C.cyan], ['C2', 'δδ+', C.cyan], ['C1', 'δ+', C.amber], ['Cl', 'δ–', C.coral]];
      ilbls.forEach(function(it, i) {
        drawNodeCircle(ctx, xs[i], y, 16, it[2]);
        label(it[0], xs[i], y + 4, '#FFFFFF', 11, 'center');
        label(it[1], xs[i], y - 24, it[2], 11, 'center');
      });
      var clSel = userLab && Number.isFinite(lp.clCount) ? Math.round(lp.clCount) : -1;
      var pkas = [['CH3COOH', 4.76, C.cyan], ['ClCH2COOH', 2.86, C.emerald], ['Cl2CHCOOH', 1.29, C.amber], ['Cl3CCOOH', 0.65, C.coral]];
      ctx.textAlign = 'left';
      pkas.forEach(function(pk, i) {
        var py = ry + 185 + i * 32;
        var bw = (pk[1] / 5.0) * 162;
        if (i === clSel) {
          roundRect(ctx, rx + 12, py - 4, rw - 24, 24, 6);
          ctx.fillStyle = '#DBEAFE'; ctx.fill();
          ctx.strokeStyle = C.cyan; ctx.lineWidth = 1.4; ctx.stroke();
        }
        ctx.fillStyle = C.text; ctx.font = 'bold 11px ui-monospace, monospace'; ctx.fillText(pk[0], rx + 20, py + 13);
        ctx.fillStyle = pk[2]; roundRect(ctx, rx + 114, py, bw, 16, 4); ctx.fill();
        ctx.fillStyle = C.muted; ctx.fillText('pKa ' + pk[1].toFixed(2), rx + 120 + bw, py + 13);
      });
      label('Lower pKa ⇒ STRONGER Acid (More –I Cl)', cx, ry + 328, C.amber, 11, 'center');
    } else if (type === 'resonance_ring') {
      var bx = rx + 106, by = ry + 160, R = 56;
      ctx.beginPath();
      for (var k = 0; k < 6; k++) {
        var ang = -Math.PI / 2 + k * Math.PI / 3;
        var x = bx + R * Math.cos(ang), y = by + R * Math.sin(ang);
        if (k) ctx.lineTo(x, y); else ctx.moveTo(x, y);
      }
      ctx.closePath(); ctx.strokeStyle = C.cyan; ctx.lineWidth = 3; ctx.stroke();
      ctx.beginPath(); ctx.arc(bx, by, R * 0.62, 0, Math.PI * 2);
      ctx.strokeStyle = 'rgba(217,119,6,0.5)'; ctx.lineWidth = 2; ctx.stroke();
      for (var k2 = 0; k2 < 6; k2++) {
        var ang2 = t * 1.4 + k2 * Math.PI / 3;
        drawNodeCircle(ctx, bx + R * 0.62 * Math.cos(ang2), by + R * 0.62 * Math.sin(ang2), 4.2, C.amber);
      }
      label('All C–C = 1.39 Å', bx, by + 84, C.cyan, 11.5, 'center');
      var ex = rx + 208;
      ctx.strokeStyle = C.coral; ctx.lineWidth = 3;
      ctx.beginPath(); ctx.moveTo(ex, ry + 86); ctx.lineTo(ex + 125, ry + 86); ctx.stroke();
      ctx.strokeStyle = C.emerald; ctx.lineWidth = 3;
      ctx.beginPath(); ctx.moveTo(ex, ry + 195); ctx.lineTo(ex + 125, ry + 195); ctx.stroke();
      drawArrow(ctx, ex + 62, ry + 92, ex + 62, ry + 188, C.amber, 2.5);
      label('Hypoth. Triene (-85.8)', ex + 62, ry + 76, C.coral, 10, 'center');
      label('RE = 36 kcal/mol', ex + 62, ry + 145, C.amber, 12, 'center');
      label('Real Benzene (-49.8)', ex + 62, ry + 215, C.emerald, 10, 'center');
      label('Phenoxide (5 no-charge) >> Ethanol', cx, ry + 312, C.violet, 11, 'center');
    } else if (type === 'hyperconj_steric') {
      label('Baker–Nathan σ(C–H) → p Overlap', cx, ry + 52, C.emerald, 11.5, 'center');
      ctx.strokeStyle = C.cyan; ctx.lineWidth = 3;
      ctx.beginPath(); ctx.moveTo(cx - 55, ry + 125); ctx.lineTo(cx + 55, ry + 125); ctx.stroke();
      ctx.strokeStyle = C.amber; ctx.lineWidth = 3;
      ctx.beginPath(); ctx.moveTo(cx - 55, ry + 125); ctx.lineTo(cx - 55, ry + 75); ctx.stroke();
      ctx.fillStyle = 'rgba(124,58,237,0.16)'; ctx.strokeStyle = C.violet; ctx.lineWidth = 2;
      ctx.beginPath(); ctx.ellipse(cx + 55, ry + 95, 16, 30, 0, 0, Math.PI * 2); ctx.fill(); ctx.stroke();
      ctx.beginPath(); ctx.ellipse(cx + 55, ry + 155, 16, 30, 0, 0, Math.PI * 2); ctx.fill(); ctx.stroke();
      drawCurvedElectronArrow(ctx, cx - 50, ry + 95, cx, ry + 65, cx + 44, ry + 95, t, C.emerald);
      label('H', cx - 55, ry + 68, C.text, 11.5, 'center');
      label('C⁺ / C=C', cx + 55, ry + 130, C.text, 11, 'center');
      var pulseR = 22 + 5 * Math.sin(t * 3);
      ctx.fillStyle = 'rgba(220,38,38,0.16)';
      ctx.beginPath(); ctx.arc(cx - 32, ry + 235, pulseR, 0, Math.PI * 2); ctx.fill();
      ctx.beginPath(); ctx.arc(cx + 32, ry + 235, pulseR, 0, Math.PI * 2); ctx.fill();
      label('CH3   CLASH   CH3', cx, ry + 240, C.coral, 11.5, 'center');
      label('cis-2-butene (28.6) vs trans (27.6 kcal/mol)', cx, ry + 312, C.amber, 10.5, 'center');
    } else if (type === 'ortho_chart') {
      ctx.textAlign = 'left';
      label('Toluic Acids Acidity (Lower pKa = Stronger)', rx + 16, ry + 54, C.amber, 11);
      var orows = [['o-Toluic (ORTHO)', 3.91, C.coral], ['Benzoic Acid', 4.17, C.cyan], ['m-Toluic', 4.27, C.emerald], ['p-Toluic', 4.37, C.violet]];
      orows.forEach(function(r, i) {
        var y = ry + 72 + i * 33;
        var w = (r[1] / 4.8) * 136;
        ctx.fillStyle = C.text; ctx.font = 'bold 11px ui-monospace, monospace'; ctx.fillText(r[0], rx + 16, y + 13);
        ctx.fillStyle = r[2]; roundRect(ctx, rx + 158, y, w, 16, 4); ctx.fill();
        ctx.fillStyle = C.amber; ctx.fillText(r[1].toFixed(2), rx + 164 + w, y + 13);
      });
      label('Toluidines Basicity (Higher pKa = Stronger)', rx + 16, ry + 224, C.cyan, 11);
      var brows = [['p-Toluidine', 5.12, C.emerald], ['m-Toluidine', 4.69, C.cyan], ['Aniline', 4.58, C.violet], ['o-Toluidine (SIP)', 4.39, C.coral]];
      brows.forEach(function(r, i) {
        var y = ry + 238 + i * 24;
        var w = (r[1] / 5.5) * 136;
        ctx.fillStyle = C.text; ctx.font = '10.5px ui-monospace, monospace'; ctx.fillText(r[0], rx + 16, y + 12);
        ctx.fillStyle = r[2]; roundRect(ctx, rx + 158, y, w, 13, 4); ctx.fill();
        ctx.fillStyle = C.text; ctx.fillText(r[1].toFixed(2), rx + 164 + w, y + 12);
      });
    } else if (type === 'intermediates_energy') {
      var icols = [
        { name: 'C⁺ (sp²)', sub: '6 e⁻ · Planar', col: C.coral, x: rx + 68 },
        { name: 'C• (sp²)', sub: '7 e⁻ · Paramag.', col: C.amber, x: rx + 184 },
        { name: 'C⁻ (sp³)', sub: '8 e⁻ · Pyramidal', col: C.emerald, x: rx + 300 }
      ];
      icols.forEach(function(c, i) {
        var y = ry + 130;
        drawNodeCircle(ctx, c.x, y, 18, c.col);
        label(c.name.split(' ')[0], c.x, y + 4, '#FFFFFF', 11.5, 'center');
        ctx.strokeStyle = c.col; ctx.lineWidth = 2.2;
        if (i < 2) {
          ctx.beginPath(); ctx.moveTo(c.x, y - 18); ctx.lineTo(c.x, y - 45);
          ctx.moveTo(c.x - 15, y + 10); ctx.lineTo(c.x - 36, y + 28);
          ctx.moveTo(c.x + 15, y + 10); ctx.lineTo(c.x + 36, y + 28); ctx.stroke();
        } else {
          label('• •', c.x, y - 28, C.amber, 12, 'center');
          ctx.beginPath(); ctx.moveTo(c.x, y + 18); ctx.lineTo(c.x, y + 46);
          ctx.moveTo(c.x - 15, y + 12); ctx.lineTo(c.x - 38, y + 38);
          ctx.moveTo(c.x + 15, y + 12); ctx.lineTo(c.x + 38, y + 38); ctx.stroke();
        }
        label(c.name, c.x, ry + 205, c.col, 11.5, 'center');
        label(c.sub, c.x, ry + 224, C.muted, 10, 'center');
      });
      label('1,2-Hydride / Methyl Shift → More Stable C⁺', cx, ry + 286, C.cyan, 11.5, 'center');
      drawCurvedElectronArrow(ctx, cx - 75, ry + 266, cx, ry + 240, cx + 75, ry + 266, t, C.amber);
    } else if (type === 'reaction_types') {
      var rcards = [
        ['SN2 Inversion', 'Nu:⁻ → C–X (1 step)\nCH3 > 1° > 2° >> 3°', C.cyan],
        ['SN1 Carbocation', 'C–X → C⁺ → Nu–C\n3° > 2° > 1° (Racemic)', C.emerald],
        ['Addition (π→2σ)', 'C=C + E⁺ (AE)\nC=O + Nu⁻ (AN)', C.amber],
        ['Elimination (2σ→π)', 'alc. KOH / Δ\nSaytzeff Alkene', C.coral]
      ];
      rcards.forEach(function(rc, i) {
        var bx = rx + 20 + (i % 2) * 168, by = ry + 56 + Math.floor(i / 2) * 135;
        roundRect(ctx, bx, by, 158, 118, 10);
        ctx.fillStyle = '#FFFFFF'; ctx.fill(); ctx.strokeStyle = rc[2]; ctx.lineWidth = 1.8; ctx.stroke();
        ctx.textAlign = 'center'; ctx.fillStyle = rc[2]; ctx.font = 'bold 12.5px sans-serif'; ctx.fillText(rc[0], bx + 79, by + 30);
        ctx.fillStyle = C.text; ctx.font = '11px ui-monospace, monospace';
        rc[1].split('\n').forEach(function(ln, k) { ctx.fillText(ln, bx + 79, by + 62 + k * 22); });
      });
    } else if (type === 'purification_lab') {
      var px = rx + 42, py = ry + 56, pw = 120, ph = 240;
      roundRect(ctx, px, py, pw, ph, 6); ctx.fillStyle = '#FFFFFF'; ctx.fill(); ctx.strokeStyle = C.cyan; ctx.lineWidth = 1.6; ctx.stroke();
      ctx.strokeStyle = C.muted; ctx.setLineDash([4, 4]);
      ctx.beginPath(); ctx.moveTo(px + 8, py + 210); ctx.lineTo(px + pw - 8, py + 210); ctx.stroke();
      ctx.strokeStyle = C.cyan;
      ctx.beginPath(); ctx.moveTo(px + 8, py + 30); ctx.lineTo(px + pw - 8, py + 30); ctx.stroke();
      ctx.setLineDash([]);
      var frac = userLab && Number.isFinite(lp.tlcFrac) ? lp.tlcFrac : (0.35 + 0.65 * Math.min(1, ((t * 0.25) % 1.3)));
      drawNodeCircle(ctx, px + 40, py + 210 - 150 * frac, 9, C.cyan);
      drawNodeCircle(ctx, px + 82, py + 210 - 85 * frac, 9, C.coral);
      label('Rf(A)=' + (0.83 * frac).toFixed(2) + ' · Rf(B)=' + (0.47 * frac).toFixed(2), px + pw / 2, py + ph + 20, C.cyan, 9, 'center');
      var dists = [['Simple (>40°)', 'CHCl3 + Aniline', C.cyan], ['Fractional', 'Crude Oil / Bz+Tol', C.emerald], ['Vacuum', 'Glycerol (290°C)', C.amber], ['Steam', 'o- vs p-Nitrophenol', C.coral]];
      dists.forEach(function(d, i) {
        var dy = ry + 62 + i * 62;
        roundRect(ctx, rx + 182, dy, 168, 50, 8);
        ctx.fillStyle = '#FFFFFF'; ctx.fill(); ctx.strokeStyle = d[2]; ctx.lineWidth = 1.5; ctx.stroke();
        label(d[0], rx + 192, dy + 20, d[2], 11.5);
        label(d[1], rx + 192, dy + 38, C.text, 10.5);
      });
    } else if (type === 'lassaigne_lab') {
      var tubes = [
        { lbl: 'N', sub: 'Prussian Blue', col: '#1D4ED8', x: rx + 58 },
        { lbl: 'N + S', sub: 'Blood Red', col: '#DC2626', x: rx + 142 },
        { lbl: 'S', sub: 'Violet', col: '#7C3AED', x: rx + 226 },
        { lbl: 'Cl/Br/I', sub: 'AgX ppt', col: '#D97706', x: rx + 310 }
      ];
      tubes.forEach(function(tb, i) {
        var ty = ry + 85, th = 148, tw = 42;
        var fillH = 65 + 15 * Math.sin(t * 2 + i);
        roundRect(ctx, tb.x - tw / 2, ty, tw, th, 18);
        ctx.fillStyle = '#FFFFFF'; ctx.fill();
        ctx.strokeStyle = '#94A3B8'; ctx.lineWidth = 2; ctx.stroke();
        roundRect(ctx, tb.x - tw / 2 + 3, ty + th - fillH, tw - 6, fillH - 3, 14);
        ctx.fillStyle = tb.col; ctx.fill();
        label(tb.lbl, tb.x, ty - 12, C.text, 12, 'center');
        label(tb.sub, tb.x, ty + th + 22, C.amber, 10.5, 'center');
      });
      label('Boil SFE + conc. HNO3 before AgNO3', cx, ry + 305, C.coral, 11, 'center');
      label('Hydrazine (NH2NH2) FAILS (no carbon)', cx, ry + 324, C.muted, 10.5, 'center');
    } else if (type === 'quant_analysis') {
      var qforms = [
        ['Liebig % C', '(3 / 11) × (mCO2 / w) × 100', C.cyan],
        ['Liebig % H', '(1 / 9) × (mH2O / w) × 100', C.emerald],
        ['Dumas % N', 'V_STP / (8 × w)  [Fast]', C.amber],
        ['Kjeldahl % N', '(1.4 × N × V_mL) / w', C.violet],
        ['Carius S / P', 'BaSO4 (32/233) · Mg2P2O7 (62/222)', C.coral]
      ];
      qforms.forEach(function(qf, i) {
        var y = ry + 48 + i * 56;
        roundRect(ctx, rx + 16, y, rw - 32, 46, 8);
        ctx.fillStyle = '#FFFFFF'; ctx.fill(); ctx.strokeStyle = qf[2]; ctx.lineWidth = 1.6; ctx.stroke();
        label(qf[0], rx + 28, y + 19, qf[2], 11.5);
        label(qf[1], rx + 28, y + 38, C.text, 11.5);
      });
    } else if (type === 'boss_arena') {
      var bang = t * 0.9;
      for (var bk = 0; bk < 6; bk++) {
        var ba = bang + bk * Math.PI / 3;
        drawNodeCircle(ctx, cx + 82 * Math.cos(ba), cy - 10 + 82 * Math.sin(ba), 7, [C.cyan, C.emerald, C.amber, C.coral, C.violet, C.teal][bk]);
      }
      drawNodeCircle(ctx, cx, cy - 10, 48, '#EFF6FF');
      ctx.strokeStyle = C.cyan; ctx.lineWidth = 2.5;
      ctx.beginPath(); ctx.arc(cx, cy - 10, 48, 0, Math.PI * 2); ctx.stroke();
      label('UNIT 4', cx, cy - 14, C.cyan, 18, 'center');
      label('100% READY', cx, cy + 12, C.emerald, 12.5, 'center');
      label('WBCHSE · WBJEE · JEE MAIN/ADV', cx, ry + 305, C.text, 11.5, 'center');
    } else {
      if (!spec || !drawDiagramSpec(ctx, spec, t, stageNum, { rx: rx, ry: ry, rw: rw, rh: rh, cx: cx, cy: cy, label: label, axis: axis })) {
        var ang2 = t * 0.8;
        for (var m = 0; m < 6; m++) {
          var am = ang2 + m * Math.PI / 3;
          drawNodeCircle(ctx, cx + 78 * Math.cos(am), cy - 12 + 78 * Math.sin(am), 7, [C.cyan, C.teal, C.emerald, C.amber, C.violet, C.cyan][m]);
        }
        ctx.strokeStyle = C.cyan; ctx.lineWidth = 2.5;
        ctx.beginPath(); ctx.arc(cx, cy - 12, 48, 0, Math.PI * 2); ctx.stroke();
        label(session.id || 'LESSON', cx, cy - 14, C.cyan, 18, 'center');
        label('HOUR ' + (session.hour || 1), cx, cy + 12, C.emerald, 12, 'center');
      }
    }

    ctx.restore();
  }

  var WhiteboardEngine = {
    render: function(canvas, session, sceneIdx, sceneProgress, animTime, activeBullet, activeStage, labParams, labTouched) {
      if (!canvas || !session || !session.scenes || !session.scenes.length) return;
      var dprLimit = state.powerProfile === 'saver' ? 1.5 : (state.powerProfile === 'studio' ? 2 : 1.75);
      var dpr = Math.min(window.devicePixelRatio || 1, dprLimit);
      var rect = canvas.getBoundingClientRect();
      if (!rect.width || !rect.height) return;
      var targetW = Math.round(rect.width * dpr);
      var targetH = Math.round(rect.height * dpr);
      if (canvas.width !== targetW || canvas.height !== targetH) {
        canvas.width = targetW;
        canvas.height = targetH;
      }

      var ctx = canvas.getContext('2d');
      ctx.save();
      ctx.scale(canvas.width / 960, canvas.height / 540);

      // Clean white academic drafting canvas
      ctx.fillStyle = C.bg;
      ctx.fillRect(0, 0, 960, 540);

      // Crisp ice-blue math grid
      ctx.strokeStyle = C.grid;
      ctx.lineWidth = 1;
      for (var gx = 0; gx <= 960; gx += 32) {
        ctx.beginPath(); ctx.moveTo(gx, 0); ctx.lineTo(gx, 540); ctx.stroke();
      }
      for (var gy = 0; gy <= 540; gy += 32) {
        ctx.beginPath(); ctx.moveTo(0, gy); ctx.lineTo(960, gy); ctx.stroke();
      }

      var scene = session.scenes[sceneIdx] || session.scenes[0];

      // Top Header Strip
      ctx.fillStyle = C.headerBg;
      ctx.fillRect(0, 0, 960, 76);
      ctx.strokeStyle = C.panelBorder;
      ctx.lineWidth = 1.5;
      ctx.beginPath(); ctx.moveTo(0, 76); ctx.lineTo(960, 76); ctx.stroke();

      roundRect(ctx, 24, 14, 152, 24, 6);
      ctx.fillStyle = '#DBEAFE'; ctx.fill();
      ctx.fillStyle = C.cyan; ctx.font = 'bold 11.5px ui-monospace, monospace'; ctx.textAlign = 'left';
      ctx.fillText('HOUR ' + (session.hour || 1) + ' · ' + (session.id || 'S1') + ' · §' + (session.section || ''), 32, 30);

      roundRect(ctx, 184, 14, 190, 24, 6);
      ctx.fillStyle = '#FEF3C7'; ctx.fill();
      ctx.fillStyle = C.amber; ctx.font = 'bold 11.5px ui-monospace, monospace';
      ctx.fillText((scene.stamp || '00:00') + ' · ' + String(scene.label || 'SCENE').toUpperCase(), 194, 30);

      ctx.fillStyle = C.muted; ctx.font = '600 12px ui-monospace, monospace'; ctx.textAlign = 'right';
      ctx.fillText((session.pages || '') + '  |  Scene ' + (sceneIdx + 1) + '/' + session.scenes.length, 934, 30);

      ctx.fillStyle = C.text; ctx.textAlign = 'left';
      var hSize = 21;
      ctx.font = 'bold ' + hSize + 'px -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif';
      while (hSize > 14 && ctx.measureText(scene.heading || '').width > 912) {
        hSize--;
        ctx.font = 'bold ' + hSize + 'px -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif';
      }
      ctx.fillText(scene.heading || '', 24, 63, 912);

      // Left Teaching Column
      ctx.fillStyle = C.cyan; ctx.font = '600 13.5px -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif';
      ctx.fillText(scene.sub || '', 24, 108, 518);

      // Formula Card
      roundRect(ctx, 24, 122, 518, 46, 9);
      var formulaActive = activeBullet === -1;
      ctx.fillStyle = formulaActive ? '#DBEAFE' : '#EFF6FF'; ctx.fill();
      ctx.strokeStyle = formulaActive ? C.cyan : '#93C5FD'; ctx.lineWidth = formulaActive ? 2.2 : 1.3; ctx.stroke();
      ctx.fillStyle = '#1E3A8A'; ctx.font = 'bold 12.5px ui-monospace, monospace';
      wrapText(ctx, session.formula || '', 36, 142, 494, 16);

      // Trap Callout Geometry
      var bullets = scene.bullets || [];
      var trapText = 'Trap: ' + (session.trap || '');
      ctx.font = activeBullet === 99 ? 'bold 12px sans-serif' : '12px sans-serif';
      var trapLines = wrappedLineCount(ctx, trapText, 494);
      var trapHeight = Math.max(46, Math.min(92, 18 + trapLines * 16));
      var trapTopY = 448 - trapHeight;

      var layouts = [
        { fontSize: 14.5, lineH: 20, gap: 11 },
        { fontSize: 13.5, lineH: 18, gap: 9 },
        { fontSize: 12.5, lineH: 16, gap: 7 },
        { fontSize: 11.5, lineH: 15, gap: 6 }
      ];
      var chosen = layouts[layouts.length - 1];
      for (var li = 0; li < layouts.length; li++) {
        var lay = layouts[li];
        ctx.font = lay.fontSize + 'px sans-serif';
        var totalH = bullets.reduce(function(acc, b) {
          return acc + wrappedLineCount(ctx, b, 488) * lay.lineH + lay.gap;
        }, 0);
        chosen = lay;
        if (totalH <= trapTopY - 12 - 194) break;
      }

      var by = 194;
      ctx.save();
      ctx.beginPath();
      ctx.rect(24, 174, 518, Math.max(0, trapTopY - 12 - 174));
      ctx.clip();
      bullets.forEach(function(b, i) {
        var threshold = i * 0.16;
        var alpha = activeBullet === i ? 1 : activeBullet >= 0 ? (i < activeBullet ? 0.92 : 0.36) : activeBullet === -1 ? 0.38 : Math.max(0.32, Math.min(1, (sceneProgress - threshold + 0.25) * 4));
        ctx.save();
        ctx.globalAlpha = alpha;
        if (activeBullet === i) {
          var lines = wrappedLineCount(ctx, b, 488);
          roundRect(ctx, 26, by - 18, 512, Math.max(38, lines * chosen.lineH + 12), 9);
          ctx.fillStyle = '#DBEAFE'; ctx.fill();
          ctx.strokeStyle = C.cyan; ctx.lineWidth = 1.6; ctx.stroke();
        }
        drawNodeCircle(ctx, 35, by - 4, 4.5, activeBullet === i ? C.amber : C.cyan);
        ctx.fillStyle = C.text;
        ctx.font = (activeBullet === i ? '600 ' : '') + chosen.fontSize + 'px -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif';
        by = wrapText(ctx, b, 48, by, 488, chosen.lineH) + chosen.gap;
        ctx.restore();
      });
      ctx.restore();

      // Exam Trap Box
      if (session.trap) {
        roundRect(ctx, 24, trapTopY, 518, trapHeight, 9);
        var trapActive = activeBullet === 99;
        ctx.fillStyle = trapActive ? '#FEE2E2' : '#FEF2F2'; ctx.fill();
        ctx.strokeStyle = trapActive ? C.coral : '#FCA5A5'; ctx.lineWidth = trapActive ? 2.2 : 1.3; ctx.stroke();
        ctx.fillStyle = '#991B1B'; ctx.font = (trapActive ? 'bold ' : '600 ') + '12px sans-serif';
        wrapText(ctx, trapText, 36, trapTopY + 18, 494, 16);
      }

      // Right Visual Diagram
      drawDiagram(ctx, session.visual, animTime, sceneIdx, session, sceneProgress <= 0 ? 0 : activeStage, labParams, labTouched);

      // Bottom Micro Progress Bar
      ctx.fillStyle = '#DBEAFE';
      ctx.fillRect(0, 535, 960, 5);
      ctx.fillStyle = C.cyan;
      ctx.fillRect(0, 535, 960 * Math.min(1, Math.max(0, sceneProgress)), 5);

      ctx.restore();
    }
  };

  // =========================================================================
  // 4. Main Application State & Exact AndroidBridge Wiring
  // =========================================================================
  var $ = function(id) { return document.getElementById(id); };
  var boardCanvas = $('boardCanvas');
  var drawCanvas = $('drawCanvas');
  var dCtx = drawCanvas.getContext('2d');

  var reqSeq = 0;
  function nextReqId(prefix) {
    reqSeq++;
    return prefix + '_' + Date.now() + '_' + reqSeq;
  }

  var state = {
    catalog: [],
    activeFilename: '',
    manifest: null,
    sessionCache: Object.create(null),
    currentSession: null,
    courseId: 'default',
    sessionIdx: 0,
    sceneIdx: 0,
    segIdx: 0,
    playing: false,
    speed: 1.0,
    volume: 1.0,
    lastNonZeroVolume: 1.0,
    voiceOn: true,
    voiceBackend: 'piper',
    stageTheme: 'academic_white',
    powerProfile: 'balanced',
    captionsOn: true,
    drawMode: false,
    drawColor: '#1D4ED8',
    drawWidth: 4,
    cramMode: false,
    completed: {},
    scores: {},
    quizAttempts: {},
    mistakeSnapshots: {},
    sm2State: {},
    notesText: {},
    ttsPaused: false,
    ttsBackendActive: 'piper',
    drillMode: false,
    drillQueue: [],
    drillIdx: 0,
    drillAnswered: false,
    labParams: {},
    labTouched: false,
    hasLabSliders: false,
    playerLayout: 'youtube',
    labBarVisible: false,
    asrBarVisible: false,
    optionsOpen: false,
    activeDialDrawer: '',
    piperStatus: null,
    asrState: { state: 'unavailable', modelName: 'Not installed', mode: 'command', rmsLevel: 0 },
    asrListening: false,
    asrReqId: '',
    pendingManifestReqId: '',
    pendingSessionReqId: '',
    pendingPrecacheRequestId: ''
  };

  var activeUtteranceId = '';
  var activePackAudio = null;
  var testUtteranceId = '';
  var drillUtteranceId = '';
  var lastScrolledScriptKey = '';
  var segAdvanceTimer = null;
  var watchdogTimer = null;
  var activeBullet = -2;
  var activeStage = 0;
  var segFraction = 0;
  var animTime = 0;
  var lastFrame = performance.now();
  var lastRenderMs = 0;
  var needsRedraw = true;
  var frameHandle = null;
  var idleTimer = null;
  var searchDebounce = null;
  var notesDebounce = null;
  var progressSaveTimer = null;
  var vectorStrokes = [];
  var activeStroke = null;
  var hudHideTimer = null;
  var playBtnMode = 'play';

  function syncPlayButton(mode) {
    if (mode) playBtnMode = mode;
    var btn = $('btnPlay');
    if (!btn) return;
    var isYt = state.playerLayout === 'youtube';
    if (playBtnMode === 'pause') {
      btn.innerHTML = isYt ? '&#9208;' : '&#9208; Pause';
      btn.setAttribute('aria-label', 'Pause');
    } else if (playBtnMode === 'replay') {
      btn.innerHTML = isYt ? '&#8635;' : '&#8635; Replay';
      btn.setAttribute('aria-label', 'Replay');
    } else {
      btn.innerHTML = isYt ? '&#9654;' : '&#9654; Play';
      btn.setAttribute('aria-label', 'Play');
    }
  }

  function clearHudTimer() {
    if (hudHideTimer) {
      clearTimeout(hudHideTimer);
      hudHideTimer = null;
    }
  }

  function scheduleHudAutoHide() {
    clearHudTimer();
    if (state.playerLayout !== 'youtube' || !state.playing || state.optionsOpen || state.drawMode) return;
    hudHideTimer = setTimeout(function() {
      hudHideTimer = null;
      if (state.playerLayout === 'youtube' && state.playing && !state.optionsOpen && !state.drawMode) {
        $('playerShell').classList.remove('hud-visible');
      }
    }, 2800);
  }

  function setHudVisible(visible, autoHide) {
    var shell = $('playerShell');
    if (!shell) return;
    if (state.playerLayout !== 'youtube') {
      shell.classList.add('hud-visible');
      clearHudTimer();
      return;
    }
    if (state.drawMode) {
      shell.classList.remove('hud-visible');
      clearHudTimer();
      return;
    }
    shell.classList.toggle('hud-visible', !!visible);
    if (visible && autoHide !== false) scheduleHudAutoHide();
    else if (!visible) clearHudTimer();
  }

  function syncAuxPanels() {
    var showLab = state.hasLabSliders && state.labBarVisible;
    if ($('labControlBar')) $('labControlBar').classList.toggle('hidden', !showLab);
    if ($('btnQuickLab')) {
      $('btnQuickLab').classList.toggle('hidden', !state.hasLabSliders);
      $('btnQuickLab').classList.toggle('active', showLab);
      $('btnQuickLab').setAttribute('aria-pressed', String(showLab));
    }
    if ($('optRowLab')) $('optRowLab').classList.toggle('hidden', !state.hasLabSliders);
    if ($('btnToggleLabBar')) {
      $('btnToggleLabBar').textContent = showLab ? 'Visible' : 'Hidden';
      $('btnToggleLabBar').classList.toggle('active', showLab);
      $('btnToggleLabBar').setAttribute('aria-pressed', String(showLab));
    }
    if ($('asrBarWrap')) $('asrBarWrap').classList.toggle('hidden', !state.asrBarVisible);
    if ($('btnToggleAsrBar')) {
      $('btnToggleAsrBar').textContent = state.asrBarVisible ? 'Visible' : 'Hidden';
      $('btnToggleAsrBar').classList.toggle('active', state.asrBarVisible);
      $('btnToggleAsrBar').setAttribute('aria-pressed', String(state.asrBarVisible));
    }
  }

  function setPlayerLayout(mode, persist) {
    state.playerLayout = mode === 'classic' ? 'classic' : 'youtube';
    var shell = $('playerShell');
    if (shell) {
      shell.classList.toggle('yt-mode', state.playerLayout === 'youtube');
      shell.classList.toggle('classic-mode', state.playerLayout === 'classic');
    }
    if ($('btnTogglePlayerLayout')) {
      $('btnTogglePlayerLayout').textContent = state.playerLayout === 'youtube' ? 'YouTube' : 'Classic';
    }
    if (state.playerLayout === 'classic') {
      state.labBarVisible = state.hasLabSliders;
      state.asrBarVisible = true;
      setHudVisible(true, false);
    } else {
      state.labBarVisible = false;
      state.asrBarVisible = false;
      setHudVisible(!state.playing, state.playing);
    }
    syncPlayButton();
    syncAuxPanels();
    if (persist) {
      try { localStorage.setItem('tutor_player_layout', state.playerLayout); } catch (e) {}
    }
    requestRedraw();
  }

  function setDialDrawer(which) {
    var next = state.activeDialDrawer === which ? '' : which;
    state.activeDialDrawer = next;
    var speedOpen = next === 'speed';
    var volOpen = next === 'volume';
    if ($('speedDialDrawer')) $('speedDialDrawer').classList.toggle('hidden', !speedOpen);
    if ($('volumeDialDrawer')) $('volumeDialDrawer').classList.toggle('hidden', !volOpen);
    if ($('optRowSpeed')) $('optRowSpeed').setAttribute('aria-expanded', String(speedOpen));
    if ($('optRowVolume')) $('optRowVolume').setAttribute('aria-expanded', String(volOpen));
    if (speedOpen) requestAnimationFrame(function() { speedDial.relayout(); });
    if (volOpen) requestAnimationFrame(function() { volumeDial.relayout(); });
  }

  function setOptionsOpen(open) {
    state.optionsOpen = !!open;
    if ($('playerOptionsBackdrop')) $('playerOptionsBackdrop').classList.toggle('hidden', !state.optionsOpen);
    if ($('playerOptionsSheet')) $('playerOptionsSheet').classList.toggle('hidden', !state.optionsOpen);
    if ($('btnPlayerOptions')) $('btnPlayerOptions').setAttribute('aria-expanded', String(state.optionsOpen));
    if (!state.optionsOpen) {
      state.activeDialDrawer = '';
      if ($('speedDialDrawer')) $('speedDialDrawer').classList.add('hidden');
      if ($('volumeDialDrawer')) $('volumeDialDrawer').classList.add('hidden');
      if ($('optRowSpeed')) $('optRowSpeed').setAttribute('aria-expanded', 'false');
      if ($('optRowVolume')) $('optRowVolume').setAttribute('aria-expanded', 'false');
      if (state.playing) scheduleHudAutoHide();
    } else {
      clearHudTimer();
      setHudVisible(true, false);
    }
  }

  function syncOptionReadouts() {
    if ($('optSpeedVal')) $('optSpeedVal').textContent = state.speed.toFixed(2) + 'x';
    if ($('optVolumeVal')) $('optVolumeVal').textContent = state.volume <= 0.001 ? 'Muted' : Math.round(state.volume * 100) + '%';
  }

  function storageKey(cid) { return 'coursera_tutor_v3_' + cid; }

  function loadProgress(cid) {
    try {
      var raw = JSON.parse(localStorage.getItem(storageKey(cid)) || '{}');
      state.completed = raw.completed || {};
      state.scores = raw.scores || {};
      state.quizAttempts = raw.quizAttempts || {};
      state.mistakeSnapshots = raw.mistakeSnapshots || {};
      state.sm2State = raw.sm2State || {};
      state.notesText = raw.notesText || {};
      state.cramMode = !!raw.cramMode;
      state.sessionIdx = Number.isInteger(raw.sessionIdx) ? raw.sessionIdx : 0;
      state.sceneIdx = Number.isInteger(raw.sceneIdx) ? raw.sceneIdx : 0;
      state.segIdx = Number.isInteger(raw.segIdx) ? raw.segIdx : 0;
      if (typeof raw.speed === 'number' && Number.isFinite(raw.speed)) {
        state.speed = Math.max(0.5, Math.min(2.0, raw.speed));
      }
      if (typeof raw.volume === 'number' && Number.isFinite(raw.volume)) {
        state.volume = Math.max(0.0, Math.min(1.0, raw.volume));
        if (state.volume > 0) state.lastNonZeroVolume = state.volume;
      }
    } catch (e) {
      state.completed = {};
      state.scores = {};
      state.quizAttempts = {};
      state.mistakeSnapshots = {};
      state.sm2State = {};
      state.notesText = {};
      state.cramMode = false;
      state.sessionIdx = 0;
      state.sceneIdx = 0;
      state.segIdx = 0;
    }
  }

  function persistProgressNow() {
    try {
      localStorage.setItem(storageKey(state.courseId), JSON.stringify({
        completed: state.completed,
        scores: state.scores,
        quizAttempts: state.quizAttempts,
        mistakeSnapshots: state.mistakeSnapshots,
        sm2State: state.sm2State,
        notesText: state.notesText,
        cramMode: state.cramMode,
        sessionIdx: state.sessionIdx,
        sceneIdx: state.sceneIdx,
        segIdx: state.segIdx,
        speed: state.speed,
        volume: state.volume
      }));
    } catch (e) {}
  }

  function saveProgress(flush) {
    if (progressSaveTimer) {
      clearTimeout(progressSaveTimer);
      progressSaveTimer = null;
    }
    if (flush) {
      persistProgressNow();
      return;
    }
    progressSaveTimer = setTimeout(function() {
      progressSaveTimer = null;
      persistProgressNow();
    }, 400);
  }

  document.addEventListener('visibilitychange', function() {
    if (document.hidden) saveProgress(true);
    else requestRedraw();
  });

  function showToast(msg, level) {
    var el = $('toastBar');
    el.textContent = msg;
    el.className = 'toast-bar' + (level ? ' ' + level : '');
    el.style.display = 'block';
    clearTimeout(window._toastTimer);
    window._toastTimer = setTimeout(function() { el.style.display = 'none'; }, 3800);
  }

  function escapeHtml(str) {
    return String(str == null ? '' : str)
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;');
  }

  function formatChemPhysHtml(value) {
    var template = document.createElement('template');
    template.innerHTML = String(value == null ? '' : value);
    var safeTags = {
      A: 1, B: 1, BR: 1, CODE: 1, DIV: 1, EM: 1, I: 1, LI: 1, MARK: 1, OL: 1,
      P: 1, SMALL: 1, SPAN: 1, STRONG: 1, SUB: 1, SUP: 1, TABLE: 1, TBODY: 1,
      TD: 1, TH: 1, THEAD: 1, TR: 1, U: 1, UL: 1
    };
    var formula = /(\^\([^()]{1,48}\)|\^[+-]?[A-Za-z0-9]+|_\([^()]{1,48}\))/g;
    function formatText(node) {
      var source = node.nodeValue || '';
      if (!/[\^_]/.test(source)) return;
      var fragment = document.createDocumentFragment();
      var cursor = 0;
      var match;
      while ((match = formula.exec(source))) {
        fragment.appendChild(document.createTextNode(source.slice(cursor, match.index)));
        var token = match[0];
        var el = document.createElement(token[0] === '^' ? 'sup' : 'sub');
        el.textContent = token[0] === '^' ? token.slice(1).replace(/^\(|\)$/g, '') : token.slice(2, -1);
        fragment.appendChild(el);
        cursor = match.index + token.length;
      }
      formula.lastIndex = 0;
      if (cursor === 0) return;
      fragment.appendChild(document.createTextNode(source.slice(cursor)));
      node.parentNode.replaceChild(fragment, node);
    }
    function clean(node) {
      if (node.nodeType === Node.TEXT_NODE) { formatText(node); return; }
      if (node.nodeType !== Node.ELEMENT_NODE) { node.remove(); return; }
      if (['SCRIPT', 'STYLE', 'IFRAME', 'OBJECT', 'SVG', 'MATH'].indexOf(node.tagName) >= 0) {
        node.remove();
        return;
      }
      Array.from(node.childNodes).forEach(clean);
      if (!safeTags[node.tagName]) {
        var kids = Array.from(node.childNodes);
        for (var i = 0; i < kids.length; i++) node.parentNode.insertBefore(kids[i], node);
        node.remove();
        return;
      }
      Array.from(node.attributes).forEach(function(attr) { node.removeAttribute(attr.name); });
    }
    Array.from(template.content.childNodes).forEach(clean);
    return template.innerHTML;
  }

  function getSceneSegments(sc) {
    if (!sc) return [];
    if (Array.isArray(sc.segments) && sc.segments.length) return sc.segments;
    var sentences = String(sc.narration || '').match(/[^.!?]+[.!?]?/g) || [];
    var bullets = sc.bullets || [];
    return sentences.map(function(text, i) {
      return {
        bullet: i === 0 || !bullets.length ? -1 : Math.min(i - 1, bullets.length - 1),
        stage: i,
        text: text.trim()
      };
    }).filter(function(seg) { return seg.text; });
  }

  function estimateSegmentSec(text) {
    var words = (String(text || '').match(/\S+/g) || []).length;
    return Math.max(2.2, words / (2.55 * state.speed));
  }

  function computeSessionTimeline(session) {
    var scenes = (session && session.scenes) || [];
    var sceneStarts = [];
    var sceneDurs = [];
    var total = 0;
    for (var i = 0; i < scenes.length; i++) {
      sceneStarts.push(total);
      var segs = getSceneSegments(scenes[i]);
      var dur = 0;
      for (var j = 0; j < segs.length; j++) dur += estimateSegmentSec(segs[j].text);
      if (dur < 10) dur = 60;
      sceneDurs.push(dur);
      total += dur;
    }
    return { totalSec: Math.max(1, total), sceneStarts: sceneStarts, sceneDurs: sceneDurs };
  }

  function fmtTime(sec) {
    var s = Math.max(0, Math.floor(sec));
    var m = Math.floor(s / 60);
    var rem = s % 60;
    return String(m).padStart(2, '0') + ':' + String(rem).padStart(2, '0');
  }

  function currentTimelinePosSec() {
    var session = state.currentSession;
    if (!session || !session.scenes || !session.scenes.length) return { current: 0, total: 0, sceneProg: 0 };
    var tl = computeSessionTimeline(session);
    var si = Math.min(session.scenes.length - 1, Math.max(0, state.sceneIdx));
    var segs = getSceneSegments(session.scenes[si]);
    var segCount = Math.max(1, segs.length);
    var sceneProg = Math.min(1, (state.segIdx + segFraction) / segCount);
    var cur = tl.sceneStarts[si] + sceneProg * tl.sceneDurs[si];
    return { current: cur, total: tl.totalSec, sceneProg: sceneProg };
  }

  function requestRedraw() {
    needsRedraw = true;
    scheduleTick();
  }

  function scheduleTick() {
    if (document.hidden || !state.currentSession) return;
    if (state.playing || needsRedraw) {
      if (idleTimer !== null) { clearTimeout(idleTimer); idleTimer = null; }
      if (frameHandle === null) frameHandle = requestAnimationFrame(tick);
    }
  }

  function tick(now) {
    frameHandle = null;
    if (document.hidden) { lastFrame = now; return; }
    var fps = state.powerProfile === 'saver' ? 15 : (state.powerProfile === 'studio' ? 60 : 24);
    var frameInterval = 1000 / fps;
    if (state.playing && now - lastRenderMs < frameInterval) {
      scheduleTick();
      return;
    }
    var dt = Math.min(0.1, (now - lastFrame) / 1000);
    lastFrame = now;
    animTime += dt;

    if (state.currentSession && (state.playing || needsRedraw || now - lastRenderMs >= 90)) {
      var pos = currentTimelinePosSec();
      var activeScene = state.currentSession.scenes[state.sceneIdx] || {};
      if (activeScene.timeline && window.ManimLiteEngine) {
        var sceneBullets = activeScene.bullets || [];
        var activeBulletText = activeBullet >= 0 && activeBullet < sceneBullets.length
          ? sceneBullets[activeBullet]
          : (activeBullet === 99 ? 'Exam trap: ' + String(state.currentSession.trap || '') : '');
        window.ManimLiteEngine.render(
          boardCanvas,
          activeScene,
          state.segIdx,
          segFraction,
          animTime,
          {
            theme: state.stageTheme,
            powerProfile: state.powerProfile,
            labParams: state.labParams,
            activeBullet: state.captionsOn ? '' : activeBulletText,
            onAssetLoaded: requestRedraw,
            assetBase: window.location.origin + '/pack/' + encodeURIComponent(state.activeFilename || '') + '/'
          }
        );
      } else {
        WhiteboardEngine.render(boardCanvas, state.currentSession, state.sceneIdx, pos.sceneProg, animTime, activeBullet, activeStage, state.labParams, state.labTouched);
      }
      lastRenderMs = now;
      needsRedraw = false;
    }
    scheduleTick();
  }

  function setTtsBadge(visible, text) {
    var badge = $('ttsStatusBadge');
    if (!badge) return;
    badge.classList.toggle('hidden', !visible);
    if (text) $('ttsStatusText').textContent = text;
  }

  function clearSpeechTimers() {
    if (segAdvanceTimer) { clearTimeout(segAdvanceTimer); segAdvanceTimer = null; }
    if (watchdogTimer) { clearTimeout(watchdogTimer); watchdogTimer = null; }
  }

  function armSpeechWatchdog(uid, timeoutMs) {
    if (watchdogTimer) { clearTimeout(watchdogTimer); watchdogTimer = null; }
    watchdogTimer = setTimeout(function() {
      if (activeUtteranceId === uid && state.playing && !state.ttsPaused) {
        setTtsBadge(false);
        advanceSegment();
      }
    }, Math.max(12000, timeoutMs || 15000));
  }

  function stopLessonForSideAudio() {
    clearSpeechTimers();
    if (activePackAudio) {
      activePackAudio.pause();
      activePackAudio = null;
    }
    activeUtteranceId = '';
    state.playing = false;
    state.ttsPaused = false;
    setTtsBadge(false);
    syncPlayButton('play'); setHudVisible(true, false);
    requestRedraw();
  }

  function stopPlaybackSpeech() {
    clearSpeechTimers();
    activeUtteranceId = '';
    state.ttsPaused = false;
    setTtsBadge(false);
    if (activePackAudio) {
      activePackAudio.pause();
      activePackAudio = null;
    }
    try { AndroidBridge.stopSpeak(); } catch (e) {}
  }

  function setPlaybackPosition(sceneIdx, segIdx) {
    var s = state.currentSession;
    if (!s || !s.scenes || !s.scenes.length) return;
    if (activePackAudio) {
      activePackAudio.pause();
      activePackAudio = null;
    }
    state.sceneIdx = Math.max(0, Math.min(s.scenes.length - 1, sceneIdx));
    var segs = getSceneSegments(s.scenes[state.sceneIdx]);
    state.segIdx = Math.max(0, Math.min(Math.max(0, segs.length - 1), segIdx || 0));
    segFraction = 0;
    var seg = segs[state.segIdx];
    activeBullet = seg && Number.isInteger(seg.bullet) ? seg.bullet : -2;
    activeStage = seg && Number.isInteger(seg.stage) ? seg.stage : 0;
    saveProgress();
    updateTimelineAndCaptions();
    highlightActiveScriptLine();
    requestRedraw();
  }

  function findCramSegment(session, sceneStart, segStart) {
    var scenes = session.scenes || [];
    for (var si = sceneStart; si < scenes.length; si++) {
      var segs = getSceneSegments(scenes[si]);
      var from = si === sceneStart ? (segStart || 0) : 0;
      for (var k = from; k < segs.length; k++) {
        if (segs[k] && (segs[k].bullet === -1 || segs[k].bullet === 99)) {
          return { sceneIdx: si, segIdx: k };
        }
      }
    }
    return null;
  }

  function advanceSegment() {
    if (!state.playing || !state.currentSession) return;
    var s = state.currentSession;
    var sc = s.scenes[state.sceneIdx];
    if (!sc) return;
    var segs = getSceneSegments(sc);

    var nextSegIdx = -1;
    if (state.cramMode) {
      for (var k = state.segIdx + 1; k < segs.length; k++) {
        if (segs[k] && (segs[k].bullet === -1 || segs[k].bullet === 99)) {
          nextSegIdx = k;
          break;
        }
      }
    } else if (state.segIdx + 1 < segs.length) {
      nextSegIdx = state.segIdx + 1;
    }

    if (nextSegIdx >= 0) {
      setPlaybackPosition(state.sceneIdx, nextSegIdx);
      playCurrentSegment();
      return;
    }

    var finishedScene = state.sceneIdx;
    if (sc.quizIdx !== null && sc.quizIdx !== undefined) {
      setPlaybackPosition(Math.min(s.scenes.length - 1, finishedScene + 1), 0);
      state.playing = false;
      syncPlayButton('play'); setHudVisible(true, false);
      openInVideoQuiz(sc.quizIdx);
      return;
    }

    if (finishedScene + 1 < s.scenes.length) {
      var nextPos = state.cramMode
        ? findCramSegment(s, finishedScene + 1, 0)
        : { sceneIdx: finishedScene + 1, segIdx: 0 };
      if (nextPos) {
        setPlaybackPosition(nextPos.sceneIdx, nextPos.segIdx);
        playCurrentSegment();
        return;
      }
    }

    state.completed[s.id] = true;
    saveProgress();
    renderCurriculum($('searchBox').value);
    updateMarkDoneButton();

    var totalSessions = state.manifest && state.manifest.sessions ? state.manifest.sessions.length : 1;
    if (state.cramMode && state.sessionIdx + 1 < totalSessions) {
      requestSessionLoad(state.sessionIdx + 1, true, 0, 0);
      return;
    }

    state.playing = false;
    segFraction = 1;
    syncPlayButton('replay'); setHudVisible(true, false);
    updateTimelineAndCaptions();
    requestRedraw();
  }

  function playCurrentSegment() {
    if (!state.playing || !state.currentSession) return;
    var s = state.currentSession;
    var sc = s.scenes[state.sceneIdx];
    var segs = getSceneSegments(sc);
    var seg = segs[state.segIdx];
    if (!seg || !seg.text) {
      advanceSegment();
      return;
    }

    clearSpeechTimers();
    segFraction = 0;
    activeBullet = Number.isInteger(seg.bullet) ? seg.bullet : -2;
    activeStage = Number.isInteger(seg.stage) ? seg.stage : 0;
    updateTimelineAndCaptions();
    highlightActiveScriptLine();
    requestRedraw();

    var estMs = Math.round(estimateSegmentSec(seg.text) * 1000);
    if (!state.voiceOn) {
      setTtsBadge(false);
      var startT = performance.now();
      segAdvanceTimer = setInterval(function() {
        var frac = Math.min(1, (performance.now() - startT) / Math.max(1, estMs));
        segFraction = frac;
        updateTimelineAndCaptions();
        if (frac >= 1) {
          clearInterval(segAdvanceTimer);
          segAdvanceTimer = null;
          advanceSegment();
        }
      }, 100);
      return;
    }

    var audioRef = seg.audio_ref || (segs.length === 1 ? sc.audio_ref : '');
    if (audioRef) {
      if (!/^assets\/[A-Za-z0-9_./-]{1,180}$/.test(audioRef) || audioRef.split('/').indexOf('..') >= 0) {
        showToast('Lesson audio reference is not a safe assets/ path.', 'error');
        return;
      }
      var audioPath = audioRef.split('/').map(encodeURIComponent).join('/');
      var packAudio = new Audio(
        window.location.origin + '/pack/' + encodeURIComponent(state.activeFilename || '') + '/' + audioPath
      );
      activePackAudio = packAudio;
      packAudio.playbackRate = state.speed;
      packAudio.volume = state.volume;
      packAudio.ontimeupdate = function() {
        if (activePackAudio !== packAudio) return;
        segFraction = packAudio.duration > 0 ? packAudio.currentTime / packAudio.duration : 0;
        updateTimelineAndCaptions();
        requestRedraw();
      };
      packAudio.onended = function() {
        if (activePackAudio !== packAudio) return;
        activePackAudio = null;
        segFraction = 1;
        advanceSegment();
      };
      packAudio.onerror = function() {
        if (activePackAudio !== packAudio) return;
        activePackAudio = null;
        state.playing = false;
        syncPlayButton('play'); setHudVisible(true, false);
        showToast('Could not load the lesson audio asset.', 'error');
      };
      setTtsBadge(true, 'Playing bundled audio\u2026');
      packAudio.play().catch(function(error) {
        if (activePackAudio !== packAudio) return;
        activePackAudio = null;
        state.playing = false;
        syncPlayButton('play'); setHudVisible(true, false);
        showToast('Bundled audio playback failed: ' + String(error), 'error');
      });
      return;
    }

    var uid = nextReqId('utt');
    activeUtteranceId = uid;
    state.ttsPaused = false;
    setTtsBadge(true, 'Synthesizing\u2026');
    $('sentenceReadout').textContent = 'Line ' + (state.segIdx + 1) + '/' + segs.length;

    armSpeechWatchdog(uid, Math.max(15000, estMs + 10000));

    try {
      AndroidBridge.speak(uid, state.courseId, s.id, state.sceneIdx, state.segIdx, seg.text, state.speed);
    } catch (e) {
      setTtsBadge(false);
      showToast('Speech call failed: ' + e, 'error');
      return;
    }

    var nextSeg = null;
    if (state.segIdx + 1 < segs.length) {
      nextSeg = { sceneIdx: state.sceneIdx, segIdx: state.segIdx + 1, text: segs[state.segIdx + 1].text };
    } else if (state.sceneIdx + 1 < s.scenes.length) {
      var nSegs = getSceneSegments(s.scenes[state.sceneIdx + 1]);
      if (nSegs.length) nextSeg = { sceneIdx: state.sceneIdx + 1, segIdx: 0, text: nSegs[0].text };
    }
    if (nextSeg) {
      try {
        AndroidBridge.prefetchNext(state.courseId, s.id, nextSeg.sceneIdx, nextSeg.segIdx, nextSeg.text, state.speed);
      } catch (e) {}
    }
  }

  var LAB_CONFIGS = {
    grav_force: {
      title: 'Inverse-Square Gravity Lab',
      sliders: [
        { key: 'r', label: 'Separation r / r₀', min: 0.5, max: 3.0, step: 0.1, def: 1.0, fmt: function(v) { return v.toFixed(1) + ' r₀'; } },
        { key: 'm2', label: 'Mass ratio m₂ / m₁', min: 0.5, max: 4.0, step: 0.1, def: 1.5, fmt: function(v) { return v.toFixed(1) + '×'; } }
      ],
      readout: function(p) { return 'F = ' + (p.m2 / (p.r * p.r)).toFixed(2) + ' F₀'; }
    },
    grav_g_graph: {
      title: 'Gravity Depth & Altitude Probe',
      sliders: [
        { key: 'rOverR', label: 'Radial position r / R', min: 0.1, max: 3.0, step: 0.05, def: 1.0, fmt: function(v) { return v.toFixed(2) + ' R'; } }
      ],
      readout: function(p) {
        var g = p.rOverR <= 1 ? p.rOverR : 1 / (p.rOverR * p.rOverR);
        return (p.rOverR < 1 ? 'Inside: ' : 'Outside: ') + 'g = ' + g.toFixed(2) + ' g₀';
      }
    },
    grav_rotation: {
      title: 'Earth Spin & Latitude Lab',
      sliders: [
        { key: 'lat', label: 'Latitude λ', min: 0, max: 90, step: 5, def: 30, fmt: function(v) { return v.toFixed(0) + '°'; } },
        { key: 'spin', label: 'Spin rate ω / ω₀', min: 0, max: 17, step: 0.5, def: 1.0, fmt: function(v) { return v.toFixed(1) + ' ω₀'; } }
      ],
      readout: function(p) {
        var rad = p.lat * Math.PI / 180;
        var gPct = Math.max(0, 1 - Math.pow(p.spin / 17, 2) * Math.pow(Math.cos(rad), 2)) * 100;
        return 'g_eff = ' + gPct.toFixed(1) + '% g₀';
      }
    },
    grav_escape: {
      title: 'Escape Trajectory Explorer',
      sliders: [
        { key: 'vRatio', label: 'Launch speed v / v_e', min: 0.5, max: 1.5, step: 0.05, def: 1.0, fmt: function(v) { return v.toFixed(2) + ' v_e'; } }
      ],
      readout: function(p) {
        return p.vRatio > 1 ? ('Escapes · v∞ = ' + (Math.sqrt(p.vRatio * p.vRatio - 1) * 11.2).toFixed(2) + ' km/s') : (p.vRatio >= 0.99 ? 'Parabolic Escape' : 'Bound Orbit');
      }
    },
    grav_satellite_energy: {
      title: 'Circular Orbit Energy Lab',
      sliders: [
        { key: 'rOrb', label: 'Orbit radius r / R_e', min: 1.0, max: 5.0, step: 0.2, def: 2.0, fmt: function(v) { return v.toFixed(1) + ' R_e'; } }
      ],
      readout: function(p) { return 'v_o = ' + (7.91 / Math.sqrt(p.rOrb)).toFixed(2) + ' km/s'; }
    },
    grav_kepler_ellipse: {
      title: 'Kepler Ellipse Explorer',
      sliders: [
        { key: 'ecc', label: 'Eccentricity e', min: 0.05, max: 0.8, step: 0.05, def: 0.65, fmt: function(v) { return v.toFixed(2); } },
        { key: 'phase', label: 'Orbit anomaly', min: 0, max: 6.28, step: 0.1, def: 0.8, fmt: function(v) { return Math.round(v * 180 / Math.PI) + '°'; } }
      ],
      readout: function(p) { return 'v_p / v_a = ' + ((1 + p.ecc) / (1 - p.ecc)).toFixed(2); }
    },
    inductive_flow: {
      title: 'Inductive Acid Strength Lab',
      sliders: [
        { key: 'clCount', label: 'Chlorine atoms (–I)', min: 0, max: 3, step: 1, def: 1, fmt: function(v) { return Math.round(v) + ' Cl'; } }
      ],
      readout: function(p) {
        var vals = ['4.76 (Acetic)', '2.86 (Chloro)', '1.29 (Dichloro)', '0.65 (Trichloro)'];
        return 'pKa = ' + (vals[Math.round(p.clCount)] || vals[0]);
      }
    },
    hybridisation: {
      title: 'Orbital % s-Character Explorer',
      sliders: [
        { key: 'hybIdx', label: 'Hybridisation state', min: 0, max: 2, step: 1, def: 0, fmt: function(v) { return ['sp³ (25%)', 'sp² (33%)', 'sp (50%)'][Math.round(v)] || 'sp³'; } }
      ],
      readout: function(p) {
        return ['109°28′ · Tetrahedral', '120° · Trigonal Planar', '180° · Linear'][Math.round(p.hybIdx)] || '';
      }
    },
    purification_lab: {
      title: 'TLC Chromatography Scrubber',
      sliders: [
        { key: 'tlcFrac', label: 'Solvent front progress', min: 0.1, max: 1.0, step: 0.05, def: 0.65, fmt: function(v) { return Math.round(v * 100) + '%'; } }
      ],
      readout: function(p) { return 'Rf(Blue)=' + (0.83 * p.tlcFrac).toFixed(2) + ' · Rf(Red)=' + (0.47 * p.tlcFrac).toFixed(2); }
    }
  };

  function renderLabControls(session) {
    var bar = $('labControlBar');
    var wrap = $('labSliders');
    var customSliders = session && Array.isArray(session.lab_sliders) ? session.lab_sliders : [];
    var cfg = customSliders.length ? {
      title: session.lab_title || 'Interactive Parameters',
      sliders: customSliders.slice(0, 12).filter(function(slider) {
        return slider && /^[A-Za-z_][A-Za-z0-9_]{0,31}$/.test(String(slider.key || slider.id || ''));
      }).map(function(slider) {
        var sKey = String(slider.key || slider.id);
        var min = Number(slider.min);
        var max = Number(slider.max);
        var step = Number(slider.step);
        var rawDef = slider.default !== undefined ? slider.default : (slider.def !== undefined ? slider.def : slider.value);
        var def = Number(rawDef);
        if (!Number.isFinite(min) || !Number.isFinite(max) || max <= min) return null;
        return {
          key: sKey,
          label: String(slider.label || sKey).slice(0, 80),
          min: min,
          max: max,
          step: Number.isFinite(step) && step > 0 ? step : (max - min) / 100,
          def: Number.isFinite(def) ? Math.max(min, Math.min(max, def)) : min,
          fmt: function(value) {
            return Number(value).toFixed(Number.isInteger(step) || step >= 1 ? 0 : 2) + String(slider.unit || '');
          }
        };
      }).filter(Boolean),
      readout: function(values) {
        return cfg.sliders.map(function(sl) {
          return sl.label + ': ' + sl.fmt(values[sl.key]);
        }).join(' · ');
      }
    } : (session && session.visual ? LAB_CONFIGS[session.visual] : null);
    state.labParams = {};
    state.labTouched = false;
    if (!cfg || !cfg.sliders || !cfg.sliders.length) {
      state.hasLabSliders = false;
      state.labBarVisible = false;
      bar.classList.add('hidden');
      wrap.innerHTML = '';
      syncAuxPanels();
      return;
    }
    state.hasLabSliders = true;
    state.labBarVisible = state.playerLayout === 'classic';
    syncAuxPanels();
    $('labTitle').textContent = cfg.title;
    wrap.innerHTML = '';

    cfg.sliders.forEach(function(sl) {
      state.labParams[sl.key] = sl.def;
      var item = document.createElement('div');
      item.className = 'lab-slider-item';
      var lbl = document.createElement('div');
      lbl.className = 'lab-slider-label';
      var valSpan = document.createElement('span');
      valSpan.className = 'lab-slider-val';
      valSpan.textContent = sl.fmt(sl.def);
      lbl.innerHTML = '<span>' + escapeHtml(sl.label) + '</span>';
      lbl.appendChild(valSpan);

      var input = document.createElement('input');
      input.type = 'range';
      input.className = 'lab-range';
      input.min = String(sl.min);
      input.max = String(sl.max);
      input.step = String(sl.step);
      input.value = String(sl.def);
      input.oninput = function() {
        var v = parseFloat(input.value);
        state.labParams[sl.key] = v;
        state.labTouched = true;
        valSpan.textContent = sl.fmt(v);
        $('labReadout').textContent = cfg.readout(state.labParams);
        requestRedraw();
      };
      item.appendChild(lbl);
      item.appendChild(input);
      wrap.appendChild(item);
    });
    $('labReadout').textContent = cfg.readout(state.labParams);
    $('btnLabReset').onclick = function() {
      renderLabControls(session);
      requestRedraw();
    };
  }

  function stripProsodyTags(text) {
    return String(text || '').replace(/\[(?:slow|emphasis|pause=\d{1,5})\]/g, '').replace(/\s+/g, ' ').trim();
  }

  function renderKaraokeCaption(text, fraction) {
    var bar = $('captionBar');
    if (!text) {
      if (bar.dataset.captionText !== '') {
        bar.textContent = '';
        bar.dataset.captionText = '';
      }
      return;
    }
    var words = String(text).trim().split(/\s+/).filter(Boolean);
    if (!words.length) { bar.textContent = ''; return; }
    if (bar.dataset.captionText !== String(text)) {
      var fragment = document.createDocumentFragment();
      words.forEach(function(word, index) {
        if (index > 0) fragment.appendChild(document.createTextNode(' '));
        var node = document.createElement('span');
        node.className = 'cap-word';
        node.innerHTML = formatChemPhysHtml(word);
        fragment.appendChild(node);
      });
      bar.replaceChildren(fragment);
      bar.dataset.captionText = String(text);
    }
    var f = Math.min(1, Math.max(0, Number(fraction || 0)));
    var activeWordIdx = f <= 0 && !state.playing ? -1 : Math.min(words.length - 1, Math.floor(f * words.length));
    var nodes = bar.querySelectorAll('.cap-word');
    for (var i = 0; i < nodes.length; i++) {
      var cls = 'cap-word';
      if (activeWordIdx >= 0) {
        if (i < activeWordIdx) cls += ' cap-spoken';
        else if (i === activeWordIdx) cls += ' cap-active';
      } else {
        cls += ' cap-spoken';
      }
      nodes[i].className = cls;
    }
  }

  function updateTimelineAndCaptions() {
    var s = state.currentSession;
    if (!s) return;
    var sc = s.scenes[state.sceneIdx];
    var segs = getSceneSegments(sc);
    var seg = segs[state.segIdx];
    renderKaraokeCaption(seg ? stripProsodyTags(seg.text) : '', segFraction);
    $('captionBar').classList.toggle('hidden', !state.captionsOn || !seg);
    if ($('ytSceneBadge')) {
      $('ytSceneBadge').textContent = 'Scene ' + (state.sceneIdx + 1) + '/' + s.scenes.length + (sc && sc.label ? ' · ' + sc.label : '');
    }

    var pos = currentTimelinePosSec();
    var pct = pos.total > 0 ? Math.min(100, (pos.current / pos.total) * 100) : 0;
    $('timeReadout').textContent = fmtTime(pos.current) + ' / ' + fmtTime(pos.total);
    $('timelineFill').style.width = pct.toFixed(2) + '%';
    if ($('ytMiniProgressFill')) $('ytMiniProgressFill').style.width = pct.toFixed(2) + '%';
    $('timelineWrap').setAttribute('aria-valuenow', String(Math.round(pct)));

    var chips = $('sceneStrip').querySelectorAll('.scene-chip');
    for (var i = 0; i < chips.length; i++) {
      chips[i].classList.toggle('active', i === state.sceneIdx);
    }
    highlightActiveScriptLine(false);
  }

  function highlightActiveScriptLine(allowScroll) {
    var lines = document.querySelectorAll('.script-line');
    var key = state.sceneIdx + '_' + state.segIdx;
    var shouldAutoScroll = allowScroll !== false && key !== lastScrolledScriptKey;
    var notesTabActive = $('tabNotes') && $('tabNotes').classList.contains('active');
    var typingInNotes = document.activeElement && document.activeElement.id === 'myNoteBox';

    for (var i = 0; i < lines.length; i++) {
      var el = lines[i];
      var match = Number(el.dataset.scene) === state.sceneIdx && Number(el.dataset.seg) === state.segIdx;
      el.classList.toggle('active-line', match);
      if (match) {
        el.style.setProperty('--line-prog', Math.round(segFraction * 100) + '%');
        var textSpan = el.querySelector('.script-text');
        if (textSpan && textSpan.dataset.rawText) {
          var words = textSpan.dataset.rawText.trim().split(/\s+/).filter(Boolean);
          var wIdx = state.playing || segFraction > 0 ? Math.min(words.length - 1, Math.floor(segFraction * words.length)) : -1;
          if (wIdx >= 0 && words.length > 1) {
            var out = '';
            for (var w = 0; w < words.length; w++) {
              if (w > 0) out += ' ';
              var fmtWord = formatChemPhysHtml(words[w]);
              out += w === wIdx
                ? '<span class="scr-word scr-active">' + fmtWord + '</span>'
                : fmtWord;
            }
            textSpan.innerHTML = out;
          }
        }
        if (shouldAutoScroll && notesTabActive && !typingInNotes) {
          lastScrolledScriptKey = key;
          var listEl = el.parentElement;
          if (listEl && listEl.scrollHeight > listEl.clientHeight) {
            var delta = el.getBoundingClientRect().top - listEl.getBoundingClientRect().top;
            listEl.scrollTop = Math.max(0, listEl.scrollTop + delta - 8);
          }
        }
      } else {
        el.style.removeProperty('--line-prog');
        var resetSpan = el.querySelector('.script-text');
        if (resetSpan && resetSpan.dataset.rawHtml && resetSpan.querySelector('.scr-active')) {
          resetSpan.innerHTML = resetSpan.dataset.rawHtml;
        }
      }
    }
  }

  function renderTimelineMarkers(session) {
    var track = $('timelineTrack');
    track.querySelectorAll('.chapter-tick, .quiz-pin').forEach(function(n) { n.remove(); });
    var tl = computeSessionTimeline(session);
    var scenes = session.scenes || [];

    for (var i = 1; i < scenes.length; i++) {
      var tickEl = document.createElement('div');
      tickEl.className = 'chapter-tick';
      tickEl.style.left = ((tl.sceneStarts[i] / tl.totalSec) * 100).toFixed(2) + '%';
      track.appendChild(tickEl);
    }

    scenes.forEach(function(sc, idx) {
      if (sc.quizIdx === null || sc.quizIdx === undefined) return;
      var pin = document.createElement('div');
      pin.className = 'quiz-pin';
      var pinTime = tl.sceneStarts[idx] + tl.sceneDurs[idx] * 0.96;
      pin.style.left = Math.min(99, (pinTime / tl.totalSec) * 100).toFixed(2) + '%';
      pin.title = 'Checkpoint Quiz (Scene ' + (idx + 1) + ')';
      pin.onclick = function(e) {
        e.stopPropagation();
        setPlaybackPosition(idx, 0);
        openInVideoQuiz(sc.quizIdx);
      };
      track.appendChild(pin);
    });
  }

  function updateMarkDoneButton() {
    var s = state.currentSession;
    if (!s) return;
    var done = !!state.completed[s.id];
    $('btnMarkDone').textContent = done ? '\u2713 Completed' : 'Mark Done';
    $('btnMarkDone').classList.toggle('active', done);
  }

  function renderCurriculum(filterText) {
    var container = $('curriculum');
    container.innerHTML = '';
    var manifest = state.manifest;
    var sessions = manifest && Array.isArray(manifest.sessions) ? manifest.sessions : [];
    var q = String(filterText || '').trim().toLowerCase();
    var groups = {};

    sessions.forEach(function(s) {
      var haystack = [s.id, s.title, s.section, s.formula, s.trap, s.hourTitle].join(' ').toLowerCase();
      if (q && haystack.indexOf(q) < 0) return;
      var h = s.hour || 1;
      if (!groups[h]) groups[h] = { title: s.hourTitle || ('Module ' + h), items: [] };
      groups[h].items.push(s);
    });

    Object.keys(groups).sort(function(a, b) { return Number(a) - Number(b); }).forEach(function(h) {
      var grp = document.createElement('div');
      grp.className = 'hour-group';
      var doneCount = groups[h].items.filter(function(item) { return !!state.completed[item.id]; }).length;
      var head = document.createElement('div');
      head.className = 'hour-header';
      head.innerHTML = '<span>Hour ' + escapeHtml(h) + ': ' + escapeHtml(groups[h].title) + '</span>' +
        '<span class="h-meta">' + doneCount + '/' + groups[h].items.length + '</span>';
      head.onclick = function() { grp.classList.toggle('collapsed'); };
      grp.appendChild(head);

      var list = document.createElement('div');
      list.className = 'session-list';
      groups[h].items.forEach(function(s) {
        var el = document.createElement('div');
        el.className = 'session-item' + (s.index === state.sessionIdx ? ' active' : '') + (state.completed[s.id] ? ' done' : '');
        el.innerHTML = '<div class="s-check">\u2713</div>' +
          '<div><div class="s-title">' + escapeHtml(s.id) + ' · ' + escapeHtml(s.title) + '</div>' +
          '<div class="s-sub">§' + escapeHtml(s.section || '') + (s.pages ? ' · ' + escapeHtml(s.pages) : '') + '</div></div>' +
          '<div class="s-dur">' + escapeHtml(s.duration || '') + '</div>';
        el.onclick = function() {
          requestSessionLoad(s.index, true, 0, 0);
          if (window.innerWidth <= 920) setSidebarOpen(false);
        };
        list.appendChild(el);
      });
      grp.appendChild(list);
      container.appendChild(grp);
    });

    var doneTotal = sessions.filter(function(s) { return !!state.completed[s.id]; }).length;
    var pct = sessions.length ? Math.round((doneTotal / sessions.length) * 100) : 0;
    $('progText').textContent = doneTotal + '/' + sessions.length + ' (' + pct + '%)';
    $('progFill').style.width = pct + '%';
  }

  function normalizeNotes(notes) {
    if (Array.isArray(notes)) return notes;
    return typeof notes === 'string' && notes.trim() ? notes.split(/\r?\n+/).filter(Boolean) : [];
  }

  function renderNotesAndScriptTab(session) {
    var scriptItemsHtml = '';
    (session.scenes || []).forEach(function(sc, sIdx) {
      var segs = getSceneSegments(sc);
      segs.forEach(function(seg, gIdx) {
        var cleanSegText = stripProsodyTags(seg.text);
        var formattedSeg = formatChemPhysHtml(cleanSegText);
        scriptItemsHtml += '<div class="script-line" data-scene="' + sIdx + '" data-seg="' + gIdx + '">' +
          '<span class="script-idx">S' + (sIdx + 1) + '.' + (gIdx + 1) + '</span>' +
          '<span class="script-text" data-raw-text="' + escapeHtml(cleanSegText) + '" data-raw-html="' + escapeHtml(formattedSeg) + '">' + formattedSeg + '</span></div>';
      });
    });

    $('tabNotes').innerHTML =
      '<div class="card">' +
      '<h3>Key Formula &amp; Exam Trap</h3>' +
      '<div class="formula-box">' + formatChemPhysHtml(session.formula || 'No formula specified.') + '</div>' +
      (session.trap ? '<div class="trap-box"><strong>Exam Trap:</strong> ' + formatChemPhysHtml(session.trap) + '</div>' : '') +
      '</div>' +
      '<div class="card">' +
      '<h3>Interactive Synchronized Script</h3>' +
      '<div class="script-list">' + scriptItemsHtml + '</div>' +
      '</div>' +
      '<div class="card">' +
      '<h3>Whiteboard Summary Notes</h3>' +
      '<ul class="notes-list">' + normalizeNotes(session.notes).map(function(n) { return '<li>' + formatChemPhysHtml(n) + '</li>'; }).join('') + '</ul>' +
      '</div>' +
      '<div class="card">' +
      '<h3>Personal Revision Notes</h3>' +
      '<textarea id="myNoteBox" class="notes-textarea" placeholder="Write your revision notes for ' + escapeHtml(session.id) + '\u2026"></textarea>' +
      '</div>';

    var noteBox = $('myNoteBox');
    noteBox.value = state.notesText[session.id] || '';
    noteBox.oninput = function(e) {
      state.notesText[session.id] = e.target.value;
      clearTimeout(notesDebounce);
      notesDebounce = setTimeout(saveProgress, 400);
    };

    $('tabNotes').querySelectorAll('.script-line').forEach(function(line) {
      line.onclick = function() {
        var si = Number(line.dataset.scene);
        var gi = Number(line.dataset.seg);
        setPlaybackPosition(si, gi);
        state.playing = true;
        syncPlayButton('pause'); scheduleHudAutoHide();
        playCurrentSegment();
      };
    });
    highlightActiveScriptLine();
  }

  function renderExercisesTab(session) {
    var wrap = $('tabQuiz');
    wrap.innerHTML = '';
    var quizzes = session.quizzes || [];
    if (!quizzes.length) {
      wrap.innerHTML = '<div class="card"><p class="mistake-explanation">No exercises attached to this lesson.</p></div>';
      return;
    }

    quizzes.forEach(function(qz, qi) {
      var card = document.createElement('div');
      card.className = 'q-card';
      var scoreKey = session.id + '_' + qi;

      var head = document.createElement('div');
      head.className = 'q-head';
      head.innerHTML = '<span class="q-num">Exercise ' + (qi + 1) + ' · ' + escapeHtml(session.id) + '</span>';
      var retry = document.createElement('button');
      retry.className = 'btn mini-btn';
      retry.type = 'button';
      retry.textContent = 'Retry';
      head.appendChild(retry);
      card.appendChild(head);

      var qText = document.createElement('div');
      qText.className = 'q-text';
      qText.innerHTML = formatChemPhysHtml(qz.q);
      card.appendChild(qText);

      var fb = document.createElement('div');
      fb.className = 'quiz-feedback';

      retry.onclick = function() {
        card.querySelectorAll('.opt-btn').forEach(function(b) {
          b.disabled = false;
          b.classList.remove('correct', 'wrong');
        });
        fb.classList.remove('show');
        fb.innerHTML = '';
        delete state.scores[scoreKey];
        delete state.quizAttempts[scoreKey];
        delete state.mistakeSnapshots[scoreKey];
        delete state.sm2State[scoreKey];
        saveProgress();
        renderMistakesTab();
      };

      (qz.opts || []).forEach(function(opt, oi) {
        var btn = document.createElement('button');
        btn.className = 'opt-btn';
        btn.type = 'button';
        btn.innerHTML = String.fromCharCode(65 + oi) + '.  ' + formatChemPhysHtml(opt);
        if (typeof state.scores[scoreKey] === 'boolean') {
          btn.disabled = true;
          if (oi === qz.ans) btn.classList.add('correct');
          else if (state.scores[scoreKey] === false && oi === state.quizAttempts[scoreKey]) btn.classList.add('wrong');
        }
        btn.onclick = function() {
          card.querySelectorAll('.opt-btn').forEach(function(b, k) {
            b.disabled = true;
            if (k === qz.ans) b.classList.add('correct');
            else if (k === oi) b.classList.add('wrong');
          });
          fb.innerHTML = (oi === qz.ans
            ? '<strong style="color:var(--emerald)">\u2713 Correct!</strong> '
            : '<strong style="color:var(--crimson)">\u2717 Watch the trap:</strong> ') + formatChemPhysHtml(qz.exp || '');
          fb.classList.add('show');
          state.scores[scoreKey] = (oi === qz.ans);
          state.quizAttempts[scoreKey] = oi;
          if (oi === qz.ans) {
            delete state.mistakeSnapshots[scoreKey];
            delete state.sm2State[scoreKey];
          } else {
            state.mistakeSnapshots[scoreKey] = {
              sid: session.id, qi: qi, q: qz.q, opts: qz.opts, ans: qz.ans, exp: qz.exp || ''
            };
            initSm2ForKey(scoreKey);
          }
          saveProgress();
          renderMistakesTab();
        };
        card.appendChild(btn);
      });

      if (typeof state.scores[scoreKey] === 'boolean') {
        fb.innerHTML = (state.scores[scoreKey]
          ? '<strong style="color:var(--emerald)">\u2713 Correct!</strong> '
          : '<strong style="color:var(--crimson)">\u2717 Watch the trap:</strong> ') + formatChemPhysHtml(qz.exp || '');
        fb.classList.add('show');
      }
      card.appendChild(fb);
      wrap.appendChild(card);
    });
  }

  function initSm2ForKey(key) {
    state.sm2State[key] = {
      reps: 0,
      intervalDays: 0,
      easeFactor: 2.5,
      nextDueMs: Date.now(),
      lastReviewedMs: 0
    };
  }

  function getSm2Entry(key) {
    if (!state.sm2State[key]) initSm2ForKey(key);
    return state.sm2State[key];
  }

  function isSm2Due(key) {
    var e = getSm2Entry(key);
    return (e.nextDueMs || 0) <= Date.now();
  }

  function formatSm2DueLabel(entry) {
    var diffMs = (entry.nextDueMs || 0) - Date.now();
    if (diffMs <= 0) return { text: 'Due Now', due: true };
    var days = Math.max(1, Math.ceil(diffMs / 86400000));
    return { text: 'Next in ' + days + 'd', due: false };
  }

  function gradeSm2Mistake(key, rating) {
    var e = getSm2Entry(key);
    var now = Date.now();
    if (rating === 'again') {
      e.reps = 0;
      e.intervalDays = 0;
      e.easeFactor = Math.max(1.3, Number((e.easeFactor - 0.2).toFixed(2)));
      e.nextDueMs = now;
    } else if (rating === 'hard') {
      e.reps = Math.max(1, e.reps);
      e.intervalDays = Math.max(1, Math.round((e.intervalDays || 1) * 1.2));
      e.easeFactor = Math.max(1.3, Number((e.easeFactor - 0.15).toFixed(2)));
      e.nextDueMs = now + e.intervalDays * 86400000;
    } else {
      e.reps = (e.reps || 0) + 1;
      if (e.reps === 1) e.intervalDays = 1;
      else if (e.reps === 2) e.intervalDays = 6;
      else e.intervalDays = Math.max(1, Math.round((e.intervalDays || 6) * e.easeFactor));
      e.easeFactor = Math.min(3.0, Number((e.easeFactor + 0.1).toFixed(2)));
      e.nextDueMs = now + e.intervalDays * 86400000;
    }
    e.lastReviewedMs = now;
    saveProgress();
  }

  function speakMistakeExplanation(sid, qi, text) {
    if (!text) return;
    stopLessonForSideAudio();
    drillUtteranceId = nextReqId('drill');
    try {
      AndroidBridge.speak(drillUtteranceId, state.courseId, sid || 'DRILL', 0, qi || 0, text, state.speed);
    } catch (e) {}
  }

  function collectMistakeItems() {
    var misses = [];
    Object.keys(state.scores).forEach(function(key) {
      if (state.scores[key] !== false) return;
      var parts = key.split('_');
      var qi = Number(parts.pop());
      var sid = parts.join('_');
      var cachedSession = null;
      Object.keys(state.sessionCache).forEach(function(idxKey) {
        if (state.sessionCache[idxKey] && state.sessionCache[idxKey].id === sid) {
          cachedSession = state.sessionCache[idxKey];
        }
      });
      var quiz = (cachedSession && cachedSession.quizzes && cachedSession.quizzes[qi]) || state.mistakeSnapshots[key] || null;
      misses.push({ key: key, sid: sid, qi: qi, quiz: quiz, sm2: getSm2Entry(key), due: isSm2Due(key) });
    });
    misses.sort(function(a, b) { return (a.sm2.nextDueMs || 0) - (b.sm2.nextDueMs || 0); });
    return misses;
  }

  function renderMistakesTab() {
    var panel = $('tabMistakes');
    panel.innerHTML = '';
    var misses = collectMistakeItems();
    var dueMisses = misses.filter(function(m) { return m.due; });

    var badge = $('mistakeCountBadge');
    badge.textContent = String(dueMisses.length || misses.length);
    badge.classList.toggle('hidden', misses.length === 0);

    var card = document.createElement('div');
    card.className = 'card';

    var summaryBar = document.createElement('div');
    summaryBar.className = 'sm2-summary-bar';
    var stats = document.createElement('div');
    stats.className = 'sm2-stats';
    stats.innerHTML =
      '<strong>Spaced-Repetition Deck</strong>' +
      '<span class="sm2-pill ' + (dueMisses.length ? 'due' : 'scheduled') + '">' + dueMisses.length + ' due today</span>' +
      '<span class="sm2-pill">' + misses.length + ' total</span>';
    summaryBar.appendChild(stats);

    var actions = document.createElement('div');
    actions.className = 'action-wrap';

    if (dueMisses.length || state.drillMode) {
      var drillBtn = document.createElement('button');
      drillBtn.className = 'btn mini-btn ' + (state.drillMode ? 'secondary' : 'primary');
      drillBtn.type = 'button';
      drillBtn.textContent = state.drillMode ? 'Exit Drill' : 'Drill Due Mistakes (' + dueMisses.length + ')';
      drillBtn.onclick = function() {
        if (state.drillMode) {
          state.drillMode = false;
          state.drillQueue = [];
          state.drillIdx = 0;
          state.drillAnswered = false;
        } else {
          state.drillMode = true;
          state.drillQueue = dueMisses.filter(function(m) { return !!m.quiz; }).map(function(m) { return m.key; });
          state.drillIdx = 0;
          state.drillAnswered = false;
          if (!state.drillQueue.length) {
            state.drillMode = false;
            showToast('No reviewable due cards right now.', 'info');
          }
        }
        renderMistakesTab();
      };
      actions.appendChild(drillBtn);
    }

    var clearBtn = document.createElement('button');
    clearBtn.className = 'btn mini-btn secondary';
    clearBtn.type = 'button';
    clearBtn.textContent = 'Clear Mistakes';
    clearBtn.onclick = function() {
      Object.keys(state.scores).forEach(function(k) {
        if (state.scores[k] === false) {
          delete state.scores[k];
          delete state.quizAttempts[k];
          delete state.mistakeSnapshots[k];
          delete state.sm2State[k];
        }
      });
      state.drillMode = false;
      state.drillQueue = [];
      saveProgress();
      renderMistakesTab();
      if (state.currentSession) renderExercisesTab(state.currentSession);
      showToast('Mistake Deck cleared.', 'success');
    };
    actions.appendChild(clearBtn);
    summaryBar.appendChild(actions);
    card.appendChild(summaryBar);

    if (state.drillMode && state.drillQueue.length) {
      var activeKey = state.drillQueue[state.drillIdx];
      var activeItem = misses.find(function(m) { return m.key === activeKey; });
      if (!activeItem || !activeItem.quiz) {
        state.drillMode = false;
        renderMistakesTab();
        return;
      }
      var dCard = document.createElement('div');
      dCard.className = 'drill-card';
      dCard.innerHTML =
        '<div class="drill-progress">SM-2 Drill · Card ' + (state.drillIdx + 1) + ' of ' + state.drillQueue.length + ' · ' + escapeHtml(activeItem.sid) + ' Q' + (activeItem.qi + 1) + '</div>' +
        '<div class="q-text">' + formatChemPhysHtml(activeItem.quiz.q) + '</div>';

      var optsWrap = document.createElement('div');
      var fb = document.createElement('div');
      fb.className = 'quiz-feedback';
      var gradeRow = document.createElement('div');
      gradeRow.className = 'sm2-grade-row hidden';

      (activeItem.quiz.opts || []).forEach(function(opt, oi) {
        var b = document.createElement('button');
        b.className = 'opt-btn';
        b.type = 'button';
        b.innerHTML = String.fromCharCode(65 + oi) + '.  ' + formatChemPhysHtml(opt);
        b.onclick = function() {
          optsWrap.querySelectorAll('.opt-btn').forEach(function(btn, k) {
            btn.disabled = true;
            if (k === activeItem.quiz.ans) btn.classList.add('correct');
            else if (k === oi) btn.classList.add('wrong');
          });
          var correct = oi === activeItem.quiz.ans;
          fb.innerHTML = (correct
            ? '<strong style="color:var(--emerald)">\u2713 Nailed it!</strong> '
            : '<strong style="color:var(--crimson)">\u2717 Review trap:</strong> ') + formatChemPhysHtml(activeItem.quiz.exp || '');
          fb.classList.add('show');
          gradeRow.classList.remove('hidden');
          if (state.voiceOn && activeItem.quiz.exp) {
            speakMistakeExplanation(activeItem.sid, activeItem.qi, activeItem.quiz.exp);
          }
        };
        optsWrap.appendChild(b);
      });

      function advanceDrill(rating) {
        gradeSm2Mistake(activeKey, rating);
        if (rating === 'again') {
          state.drillQueue.push(activeKey);
        }
        state.drillIdx++;
        if (state.drillIdx >= state.drillQueue.length) {
          state.drillMode = false;
          state.drillQueue = [];
          state.drillIdx = 0;
          showToast('All due mistakes drilled!', 'success');
        }
        renderMistakesTab();
      }

      [['again', 'Again (Now)', 'grade-again'], ['hard', 'Hard (1d+)', 'grade-hard'], ['good', 'Good (SM-2)', 'grade-good']].forEach(function(g) {
        var gb = document.createElement('button');
        gb.className = 'btn mini-btn ' + g[2];
        gb.type = 'button';
        gb.textContent = g[1];
        gb.onclick = function() { advanceDrill(g[0]); };
        gradeRow.appendChild(gb);
      });

      var speakBtn = document.createElement('button');
      speakBtn.className = 'btn mini-btn secondary';
      speakBtn.type = 'button';
      speakBtn.textContent = 'Speak Explanation';
      speakBtn.onclick = function() {
        speakMistakeExplanation(activeItem.sid, activeItem.qi, activeItem.quiz.exp || activeItem.quiz.q);
      };
      gradeRow.appendChild(speakBtn);

      dCard.appendChild(optsWrap);
      dCard.appendChild(fb);
      dCard.appendChild(gradeRow);
      card.appendChild(dCard);
      panel.appendChild(card);
      return;
    }

    if (!misses.length) {
      var empty = document.createElement('p');
      empty.className = 'mistake-explanation';
      empty.textContent = 'No missed questions yet. Incorrect answers from exercises and checkpoints will schedule here via SM-2 spaced repetition.';
      card.appendChild(empty);
    } else {
      misses.forEach(function(m) {
        var item = document.createElement('article');
        item.className = 'q-card';
        var dueInfo = formatSm2DueLabel(m.sm2);
        var choice = state.quizAttempts[m.key];
        var optText = m.quiz && m.quiz.opts && Number.isInteger(choice) ? m.quiz.opts[choice] : null;
        item.innerHTML =
          '<div class="q-head">' +
            '<span class="q-num">' + escapeHtml(m.sid) + ' · Question ' + (m.qi + 1) + '</span>' +
            '<span class="sm2-pill ' + (dueInfo.due ? 'due' : 'scheduled') + '">' + escapeHtml(dueInfo.text) + ' · EF ' + Number(m.sm2.easeFactor || 2.5).toFixed(2) + '</span>' +
          '</div>' +
          '<div class="q-text">' + (m.quiz ? formatChemPhysHtml(m.quiz.q) : 'Open lesson ' + escapeHtml(m.sid) + ' to review this question.') + '</div>' +
          '<div class="mistake-badge">' + (optText ? 'Your answer: ' + String.fromCharCode(65 + choice) + '. ' + escapeHtml(optText) : 'Marked incorrect') + '</div>' +
          (m.quiz && m.quiz.exp ? '<div class="mistake-explanation">' + formatChemPhysHtml(m.quiz.exp) + '</div>' : '');

        var row = document.createElement('div');
        row.className = 'sm2-grade-row';
        [['again', 'Again', 'grade-again'], ['hard', 'Hard', 'grade-hard'], ['good', 'Good', 'grade-good']].forEach(function(g) {
          var gb = document.createElement('button');
          gb.className = 'btn mini-btn ' + g[2];
          gb.type = 'button';
          gb.textContent = g[1];
          gb.onclick = function() {
            gradeSm2Mistake(m.key, g[0]);
            renderMistakesTab();
          };
          row.appendChild(gb);
        });
        if (m.quiz && m.quiz.exp) {
          var sp = document.createElement('button');
          sp.className = 'btn mini-btn secondary';
          sp.type = 'button';
          sp.textContent = 'Speak';
          sp.onclick = function() { speakMistakeExplanation(m.sid, m.qi, m.quiz.exp); };
          row.appendChild(sp);
        }
        item.appendChild(row);
        card.appendChild(item);
      });
    }
    panel.appendChild(card);
  }

  function openInVideoQuiz(idx) {
    var s = state.currentSession;
    var qz = s && s.quizzes && s.quizzes[idx || 0];
    if (!qz) return;
    state.playing = false;
    syncPlayButton('play'); setHudVisible(true, false);
    stopPlaybackSpeech();
    $('modalQText').innerHTML = formatChemPhysHtml(qz.q);
    var optsWrap = $('modalOpts');
    var fb = $('modalFeedback');
    optsWrap.innerHTML = '';
    fb.classList.remove('show');

    (qz.opts || []).forEach(function(opt, oi) {
      var b = document.createElement('button');
      b.className = 'opt-btn';
      b.type = 'button';
      b.innerHTML = String.fromCharCode(65 + oi) + '.  ' + formatChemPhysHtml(opt);
      b.onclick = function() {
        optsWrap.querySelectorAll('.opt-btn').forEach(function(btn, k) {
          btn.disabled = true;
          if (k === qz.ans) btn.classList.add('correct');
          else if (k === oi) btn.classList.add('wrong');
        });
        fb.innerHTML = (oi === qz.ans
          ? '<strong style="color:var(--emerald)">\u2713 Spot on!</strong> '
          : '<strong style="color:var(--crimson)">\u2717 Watch that trap:</strong> ') + formatChemPhysHtml(qz.exp || '');
        fb.classList.add('show');
        var scoreKey = s.id + '_' + (idx || 0);
        state.scores[scoreKey] = (oi === qz.ans);
        state.quizAttempts[scoreKey] = oi;
        if (oi === qz.ans) {
          delete state.mistakeSnapshots[scoreKey];
          delete state.sm2State[scoreKey];
        } else {
          state.mistakeSnapshots[scoreKey] = {
            sid: s.id, qi: idx || 0, q: qz.q, opts: qz.opts, ans: qz.ans, exp: qz.exp || ''
          };
          initSm2ForKey(scoreKey);
        }
        saveProgress();
        renderExercisesTab(s);
        renderMistakesTab();
      };
      optsWrap.appendChild(b);
    });
    $('quizOverlay').classList.add('open');
  }

  function applyLoadedSession(session, sessionIndex, autoPlay, sceneIdx, segIdx) {
    state.sessionIdx = sessionIndex;
    state.currentSession = session;
    state.sessionCache[sessionIndex] = session;

    $('sessionSkeleton').classList.add('hidden');
    $('playerShell').classList.remove('hidden');
    speedDial.relayout();
    volumeDial.relayout();

    stopPlaybackSpeech();
    $('quizOverlay').classList.remove('open');
    vectorStrokes = [];
    activeStroke = null;
    redrawVectorScratchpad();

    $('crumb').textContent = 'HOUR ' + (session.hour || 1) + '  ·  ' + String(session.hourTitle || 'MODULE').toUpperCase() + '  ·  §' + (session.section || '');
    $('sessionTitle').textContent = (session.id || 'S1') + ': ' + (session.title || 'Lesson');
    $('badgeSec').textContent = '§' + (session.section || '1.1');
    $('badgePages').textContent = session.pages || (session.scenes ? session.scenes.length + ' scenes' : 'Lesson');
    updateMarkDoneButton();

    var strip = $('sceneStrip');
    strip.innerHTML = '';
    (session.scenes || []).forEach(function(sc, i) {
      var chip = document.createElement('button');
      chip.className = 'scene-chip';
      chip.type = 'button';
      chip.innerHTML = '<div class="sc-top"><span>' + escapeHtml(sc.stamp || ('Scene ' + (i + 1))) + ' · ' + escapeHtml(sc.label || 'Part') + '</span>' +
        (sc.quizIdx !== null && sc.quizIdx !== undefined ? '<span class="sc-quiz">\u2605 Quiz</span>' : '') + '</div>' +
        '<div class="sc-name">' + escapeHtml(sc.heading || '') + '</div>';
      chip.onclick = function() {
        setPlaybackPosition(i, 0);
        if (state.playing) playCurrentSegment();
      };
      strip.appendChild(chip);
    });

    renderLabControls(session);
    renderTimelineMarkers(session);
    renderNotesAndScriptTab(session);
    renderExercisesTab(session);
    renderMistakesTab();
    renderCurriculum($('searchBox').value);

    setPlaybackPosition(sceneIdx || 0, segIdx || 0);
    state.playing = !!autoPlay;
    syncPlayButton(state.playing ? 'pause' : 'play'); setHudVisible(true, state.playing);
    if (state.playing) playCurrentSegment();
  }

  var pendingSessionOpts = { autoPlay: false, sceneIdx: 0, segIdx: 0 };

  function requestSessionLoad(sessionIndex, autoPlay, sceneIdx, segIdx) {
    if (!state.manifest || !state.manifest.sessions || !state.manifest.sessions.length) return;
    var clamped = Math.max(0, Math.min(state.manifest.sessions.length - 1, sessionIndex));
    if (state.sessionCache[clamped]) {
      applyLoadedSession(state.sessionCache[clamped], clamped, autoPlay, sceneIdx, segIdx);
      return;
    }
    stopPlaybackSpeech();
    state.playing = false;
    syncPlayButton('play'); setHudVisible(true, false);
    $('sessionSkeleton').classList.remove('hidden');
    $('playerShell').classList.add('hidden');

    var reqId = nextReqId('sess');
    state.pendingSessionReqId = reqId;
    pendingSessionOpts = { autoPlay: !!autoPlay, sceneIdx: sceneIdx || 0, segIdx: segIdx || 0 };
    AndroidBridge.loadSessionAsync(reqId, state.activeFilename, clamped);
  }

  function requestCourseManifest(filename) {
    if (!filename) return;
    state.activeFilename = filename;
    state.sessionCache = Object.create(null);
    try { localStorage.setItem('last_course_file', filename); } catch (e) {}
    var reqId = nextReqId('mf');
    state.pendingManifestReqId = reqId;
    $('sessionSkeleton').classList.remove('hidden');
    AndroidBridge.loadCourseManifestAsync(reqId, filename);
  }

  function renderPiperInfo(info) {
    if (!info) return;
    state.piperStatus = info;
    var box = $('piperInfoBox');
    if (box) {
      box.innerHTML =
        '<div class="kv-item"><span class="kv-label">Neural Model</span><span class="kv-value">' + escapeHtml(info.modelName || 'Unavailable') + '</span></div>' +
        '<div class="kv-item"><span class="kv-label">Engine Status</span><span class="kv-value">' + (info.ready ? 'Ready (Offline CPU)' : 'Unavailable') + '</span></div>' +
        '<div class="kv-item"><span class="kv-label">Active Backend</span><span class="kv-value">' + escapeHtml(info.engineName || (info.backend === 'system' ? 'Android System TTS' : 'Piper VITS Neural')) + '</span></div>' +
        '<div class="kv-item"><span class="kv-label">Audio Rate</span><span class="kv-value">' + (info.sampleRate || 22050) + ' Hz · ' + (info.threads || 2) + ' threads</span></div>';
    }
    if ($('engineInfoBadge')) $('engineInfoBadge').textContent = info.engineName || 'Piper VITS';
    if ($('piperLiveLine')) $('piperLiveLine').textContent = info.statusMessage || '';
    if ($('piperCacheStats')) {
      $('piperCacheStats').textContent = 'Persistent cache: ' + (info.cacheFiles || 0) + ' files · ' + Number(info.cacheMb || 0).toFixed(2) + ' / 250 MB';
    }
    if ($('voiceEngineSelect') && info.backend) $('voiceEngineSelect').value = info.backend;
    if ($('piperThreadsSelect') && info.threads) $('piperThreadsSelect').value = String(info.threads);
    if ($('piperPauseSelect') && info.pauseMs !== undefined) $('piperPauseSelect').value = String(info.pauseMs);
    if ($('speakerSidSelect')) {
      var speakerCount = Math.max(1, Math.min(128, Number(info.speakerCount || 1)));
      if ($('speakerSidSelect').dataset.speakerCount !== String(speakerCount)) {
        $('speakerSidSelect').textContent = '';
        for (var sid = 0; sid < speakerCount; sid++) {
          var option = document.createElement('option');
          option.value = String(sid);
          option.textContent = 'Speaker ' + sid;
          $('speakerSidSelect').appendChild(option);
        }
        $('speakerSidSelect').dataset.speakerCount = String(speakerCount);
      }
      $('speakerSidSelect').value = String(info.activeSid || 0);
      $('speakerSidControl').classList.toggle('hidden', speakerCount <= 1);
    }
    if ($('supertonicSteps') && info.numSteps !== undefined) {
      $('supertonicSteps').value = String(info.numSteps);
      $('supertonicStepsValue').textContent = String(info.numSteps);
    }
    if ($('supertonicStepsControl')) {
      $('supertonicStepsControl').classList.toggle('hidden', !/supertonic/i.test(info.engineName || ''));
    }
    if ($('powerProfileSelect') && info.powerProfile) {
      state.powerProfile = info.powerProfile;
      $('powerProfileSelect').value = info.powerProfile;
    }
  }

  function renderAsrUi(asr) {
    state.asrState = Object.assign({}, state.asrState, asr || {});
    var st = state.asrState.state || 'unavailable';
    var pill = $('asrStatusPill');
    var btn = $('btnAsrMic');
    var fill = $('asrRmsFill');
    var labelMap = {
      ready: 'TinyASR: Ready',
      listening: 'TinyASR: Listening',
      processing: 'TinyASR: Decoding\u2026',
      stopped: 'TinyASR: Ready',
      permission_required: 'TinyASR: Mic Needed',
      unavailable: 'TinyASR: No Model',
      error: 'TinyASR: Error'
    };
    pill.textContent = labelMap[st] || ('TinyASR: ' + st);
    pill.className = 'asr-status-pill' + (st === 'listening' ? ' listening' : (st === 'ready' || st === 'stopped' ? ' ready' : ''));
    state.asrListening = (st === 'listening');
    btn.classList.toggle('listening', state.asrListening);
    btn.setAttribute('aria-pressed', String(state.asrListening));
    $('asrBtnLabel').textContent = state.asrListening ? 'Stop Mic' : 'Voice Cmd';
    fill.style.width = Math.round(Math.min(1, Math.max(0, Number(state.asrState.rmsLevel || 0))) * 100) + '%';

    var infoBox = $('asrInfoBox');
    if (infoBox) {
      infoBox.innerHTML =
        '<div class="kv-item"><span class="kv-label">ASR Model</span><span class="kv-value">' + escapeHtml(state.asrState.modelName || 'Not installed') + '</span></div>' +
        '<div class="kv-item"><span class="kv-label">State</span><span class="kv-value">' + escapeHtml(st) + '</span></div>' +
        '<div class="kv-item"><span class="kv-label">Mode</span><span class="kv-value">' + escapeHtml($('asrModeSelect').value) + '</span></div>';
    }
  }

  function handleVoiceCommand(cmd, transcript) {
    if (cmd === 'pause') {
      if (state.playing) $('btnPlay').click();
      showToast('Voice command: Paused', 'info');
    } else if (cmd === 'play') {
      if (!state.playing) $('btnPlay').click();
      showToast('Voice command: Playing', 'info');
    } else if (cmd === 'next_scene') {
      $('btnNextScene').click();
      showToast('Voice command: Next scene', 'info');
    } else if (cmd === 'prev_scene') {
      $('btnPrevScene').click();
      showToast('Voice command: Previous scene', 'info');
    } else if (cmd === 'repeat') {
      state.playing = true;
      syncPlayButton('pause'); scheduleHudAutoHide();
      playCurrentSegment();
      showToast('Voice command: Repeating line', 'info');
    } else if (cmd === 'open_quiz') {
      openInVideoQuiz(0);
      showToast('Voice command: Opened quiz', 'info');
    } else if (cmd === 'cram_mode') {
      $('btnCram').click();
    } else if (transcript && state.currentSession) {
      var q = transcript.toLowerCase();
      var notes = normalizeNotes(state.currentSession.notes);
      var hit = notes.find(function(n) { return String(n).toLowerCase().indexOf(q) >= 0; });
      if (hit) {
        showToast('Match: ' + hit, 'success');
      } else {
        showToast('Heard: "' + transcript + '"', 'info');
      }
    }
  }

  function setSidebarOpen(open) {
    var layout = $('layout');
    var backdrop = $('sidebarBackdrop');
    layout.classList.toggle('sidebar-hidden', !open);
    if (window.innerWidth <= 920) {
      backdrop.classList.toggle('visible', open);
    } else {
      backdrop.classList.remove('visible');
    }
    requestRedraw();
  }

  // =========================================================================
  // 5. Subscribe to All 14 Native Events
  // =========================================================================
  window.TutorNative.on('courseCatalog', function(evt) {
    if (!evt.ok) {
      showToast(evt.error || 'Could not load course catalog.', 'error');
      return;
    }
    state.catalog = Array.isArray(evt.courses) ? evt.courses : [];
    var sel = $('courseSwitcher');
    sel.innerHTML = '';
    if (!state.catalog.length) {
      $('emptyStateCard').classList.remove('hidden');
      $('workspace').classList.add('hidden');
      return;
    }
    $('emptyStateCard').classList.add('hidden');
    $('workspace').classList.remove('hidden');

    state.catalog.forEach(function(c) {
      var opt = document.createElement('option');
      opt.value = c.filename;
      opt.textContent = c.title + ' (' + c.session_count + ')';
      sel.appendChild(opt);
    });

    var lastFile = '';
    try { lastFile = localStorage.getItem('last_course_file') || ''; } catch (e) {}
    var chosen = state.activeFilename ||
      (state.catalog.some(function(c) { return c.filename === lastFile; }) ? lastFile : state.catalog[0].filename);
    sel.value = chosen;
    requestCourseManifest(chosen);
  });

  window.TutorNative.on('courseImportProgress', function(evt) {
    var box = $('importProgressBox');
    box.classList.remove('hidden');
    $('importProgressMsg').textContent = evt.message || 'Importing\u2026';
    $('importProgressPct').textContent = (evt.percent || 0) + '%';
    $('importProgressFill').style.width = (evt.percent || 0) + '%';
  });

  window.TutorNative.on('courseImported', function(evt) {
    $('importProgressBox').classList.add('hidden');
    if (!evt.ok) {
      if (evt.error && evt.error !== 'Import cancelled' && evt.error !== 'Preview mode') {
        showToast(evt.error, 'error');
      }
      return;
    }
    state.activeFilename = evt.filename || '';
    showToast('Imported course: ' + ((evt.summary && evt.summary.title) || evt.filename), 'success');
    AndroidBridge.listCoursesAsync(nextReqId('cat'));
  });

  window.TutorNative.on('courseManifest', function(evt) {
    if (evt.requestId && state.pendingManifestReqId && evt.requestId !== state.pendingManifestReqId) return;
    if (!evt.ok || !evt.manifest) {
      $('sessionSkeleton').classList.add('hidden');
      showToast(evt.error || 'Failed to load course manifest.', 'error');
      return;
    }
    state.manifest = evt.manifest;
    state.courseId = evt.manifest.course_id || evt.filename || 'course';
    var v2StageEligible = Number(evt.manifest.schema_version) >= 2 &&
      /^(math|physics|chemistry)$/i.test(String(evt.manifest.subject || ''));
    state.stageTheme = v2StageEligible && evt.manifest.default_stage_theme === '3b1b_slate'
      ? '3b1b_slate' : 'academic_white';
    $('btnStageTheme').textContent = state.stageTheme === '3b1b_slate' ? 'Stage: Slate 3B1B' : 'Stage: Whiteboard';
    var stageWrapEl = document.querySelector('.stage-wrap');
    if (stageWrapEl) stageWrapEl.classList.toggle('slate-theme', state.stageTheme === '3b1b_slate');
    loadProgress(state.courseId);
    $('btnCram').classList.toggle('active', state.cramMode);
    $('btnCram').setAttribute('aria-pressed', String(state.cramMode));
    $('btnCram').textContent = state.cramMode ? 'Cram: ON' : 'Cram: OFF';
    speedDial.setValue(state.speed, false, false);
    volumeDial.setValue(state.volume, false, false);
    syncMuteButton();
    syncOptionReadouts();
    try { AndroidBridge.setPlaybackSpeed(state.speed); } catch (e) {}
    try { AndroidBridge.setPlaybackVolume(state.volume); } catch (e) {}
    $('courseTitleTop').textContent = evt.manifest.title || 'Coursera Tutor';
    $('courseSubTop').textContent = evt.manifest.subtitle || (evt.manifest.sessions.length + ' interactive lessons');
    renderCurriculum($('searchBox').value);
    requestSessionLoad(state.sessionIdx, false, state.sceneIdx, state.segIdx);
  });

  window.TutorNative.on('sessionLoaded', function(evt) {
    if (evt.requestId && state.pendingSessionReqId && evt.requestId !== state.pendingSessionReqId) return;
    if (!evt.ok || !evt.session) {
      $('sessionSkeleton').classList.add('hidden');
      showToast(evt.error || 'Failed to load session.', 'error');
      return;
    }
    applyLoadedSession(
      evt.session,
      evt.sessionIndex,
      pendingSessionOpts.autoPlay,
      pendingSessionOpts.sceneIdx,
      pendingSessionOpts.segIdx
    );
  });

  window.TutorNative.on('ttsState', function(evt) {
    if (evt.utteranceId && evt.utteranceId === testUtteranceId) {
      if (evt.state === 'playing') showToast('Playing test voice sample\u2026', 'info');
      if (evt.state === 'error') showToast(evt.error || 'Voice test failed.', 'error');
      return;
    }
    if (evt.utteranceId && evt.utteranceId === drillUtteranceId) {
      if (evt.state === 'error') showToast(evt.error || 'Explanation playback failed.', 'error');
      return;
    }
    if (!evt.utteranceId || evt.utteranceId !== activeUtteranceId) return;

    if (evt.backend) state.ttsBackendActive = evt.backend;
    if (evt.state === 'buffering') {
      setTtsBadge(true, 'Synthesizing\u2026');
    } else if (evt.state === 'playing') {
      state.ttsPaused = false;
      state.playing = true;
      syncPlayButton('pause'); scheduleHudAutoHide();
      setTtsBadge(true, evt.backend === 'system' ? 'System TTS' : (evt.backend === 'mp3' ? 'Offline Audio' : 'Piper Neural'));
    } else if (evt.state === 'paused') {
      clearSpeechTimers();
      state.ttsPaused = true;
      state.playing = false;
      syncPlayButton('play'); setHudVisible(true, false);
      setTtsBadge(true, 'Paused');
    } else if (evt.state === 'completed') {
      clearSpeechTimers();
      setTtsBadge(false);
      segFraction = 1;
      updateTimelineAndCaptions();
      if (state.playing) {
        var pauseMs = parseInt($('piperPauseSelect').value || '280', 10) || 280;
        segAdvanceTimer = setTimeout(advanceSegment, pauseMs);
      }
    } else if (evt.state === 'error') {
      clearSpeechTimers();
      setTtsBadge(false);
      showToast(evt.error || 'Speech playback error.', 'error');
      if (state.playing) {
        state.playing = false;
        syncPlayButton('play'); setHudVisible(true, false);
      }
    } else if (evt.state === 'stopped') {
      clearSpeechTimers();
      setTtsBadge(false);
    }
  });

  window.TutorNative.on('ttsProgress', function(evt) {
    if (!evt.utteranceId || evt.utteranceId !== activeUtteranceId) return;
    segFraction = Math.min(1, Math.max(0, Number(evt.fraction || 0)));
    if (state.playing && !state.ttsPaused) {
      armSpeechWatchdog(evt.utteranceId, 15000);
    }
    if (evt.sentenceCount > 1) {
      $('sentenceReadout').textContent = 'Sentence ' + ((evt.sentenceIndex || 0) + 1) + '/' + evt.sentenceCount;
    }
    updateTimelineAndCaptions();
    requestRedraw();
  });

  window.TutorNative.on('piperStatus', function(evt) {
    renderPiperInfo(evt);
  });

  window.TutorNative.on('ttsPrecacheProgress', function(evt) {
    if (evt.requestId && state.pendingPrecacheRequestId && evt.requestId !== state.pendingPrecacheRequestId) return;
    var percent = Math.max(0, Math.min(100, Number(evt.percent || 0)));
    $('precacheProgressBox').classList.remove('hidden');
    $('precacheProgressPct').textContent = percent + '%';
    $('precacheProgressFill').style.width = percent + '%';
    $('precacheProgressMsg').textContent =
      evt.status === 'completed' ? 'Lesson audio cached (' + Number(evt.cachedMb || 0).toFixed(1) + ' MB)' :
      evt.status === 'error' ? 'Audio pre-render failed' :
      evt.status === 'cancelled' ? 'Pre-render cancelled' :
      'Pre-rendered ' + (evt.done || 0) + ' / ' + (evt.total || 0) + ' captions';
    if (evt.status === 'completed' || evt.status === 'error' || evt.status === 'cancelled') {
      state.pendingPrecacheRequestId = '';
      renderPiperInfo(Object.assign({}, state.piperStatus || {}, { cacheMb: evt.cachedMb }));
    }
  });

  window.TutorNative.on('audioFocusChanged', function(evt) {
    if (evt.state === 'lost' || evt.state === 'becoming_noisy') {
      if (activePackAudio) {
        activePackAudio.pause();
        state.ttsPaused = true;
      }
      if (state.playing) {
        state.playing = false;
        syncPlayButton('play'); setHudVisible(true, false);
        showToast(
          evt.state === 'becoming_noisy'
            ? 'Playback paused (audio output disconnected).'
            : 'Playback paused (audio focus lost).',
          'warn'
        );
      }
    }
  });

  window.TutorNative.on('asrState', function(evt) {
    renderAsrUi(evt);
    if (evt.error && evt.state !== 'unavailable') {
      showToast(evt.error, evt.state === 'permission_required' ? 'warn' : 'error');
    }
  });

  window.TutorNative.on('asrTranscript', function(evt) {
    var line = $('asrTranscriptLine');
    var text = evt.isFinal ? evt.finalText : evt.partial;
    if (text) {
      line.textContent = (evt.isFinal ? 'Final: "' : 'Hearing: "') + text + '"';
    }
    if (evt.isFinal) {
      handleVoiceCommand(evt.matchedCommand, evt.finalText);
    }
  });

  window.TutorNative.on('progressExported', function(evt) {
    if (evt.ok) showToast('Exported progress to ' + (evt.displayName || 'JSON'), 'success');
    else if (evt.error && evt.error !== 'Export cancelled') showToast(evt.error, 'error');
  });

  window.TutorNative.on('progressImported', function(evt) {
    if (!evt.ok || !evt.payload) {
      if (evt.error && evt.error !== 'Import cancelled' && evt.error !== 'Preview mode') showToast(evt.error, 'error');
      return;
    }
    try {
      var b = evt.payload;
      if (b.schema_version !== 1) throw new Error('Unsupported backup schema');
      if (b.courseId && b.courseId !== state.courseId) {
        throw new Error('Backup belongs to ' + b.courseId + ', not ' + state.courseId);
      }
      if (b.completed && typeof b.completed === 'object') Object.assign(state.completed, b.completed);
      if (b.scores && typeof b.scores === 'object') Object.assign(state.scores, b.scores);
      if (b.quizAttempts && typeof b.quizAttempts === 'object') Object.assign(state.quizAttempts, b.quizAttempts);
      if (b.mistakeSnapshots && typeof b.mistakeSnapshots === 'object') Object.assign(state.mistakeSnapshots, b.mistakeSnapshots);
      if (b.sm2State && typeof b.sm2State === 'object') Object.assign(state.sm2State, b.sm2State);
      if (b.notesText && typeof b.notesText === 'object') Object.assign(state.notesText, b.notesText);
      saveProgress();
      renderCurriculum($('searchBox').value);
      if (state.currentSession) {
        renderExercisesTab(state.currentSession);
        renderNotesAndScriptTab(state.currentSession);
      }
      renderMistakesTab();
      showToast('Progress backup restored and merged.', 'success');
    } catch (e) {
      showToast('Restore failed: ' + (e.message || e), 'error');
    }
  });

  window.TutorNative.on('appToast', function(evt) {
    showToast(evt.message || '', evt.level || 'info');
  });

  // =========================================================================
  // 6. High-DPI Vector Scratchpad (Normalized Coords + Smooth Quadratic Ink)
  // =========================================================================
  var drawingNow = false;

  function resizeDrawCanvas() {
    var r = drawCanvas.getBoundingClientRect();
    if (!r.width || !r.height) return;
    var dprLimit = state.powerProfile === 'saver' ? 1.5 : (state.powerProfile === 'studio' ? 2 : 1.75);
    var dpr = Math.min(window.devicePixelRatio || 1, dprLimit);
    var w = Math.round(r.width * dpr);
    var h = Math.round(r.height * dpr);
    if (drawCanvas.width !== w || drawCanvas.height !== h) {
      drawCanvas.width = w;
      drawCanvas.height = h;
    }
    redrawVectorScratchpad();
  }

  function redrawVectorScratchpad() {
    if (!drawCanvas.width || !drawCanvas.height) return;
    var w = drawCanvas.width;
    var h = drawCanvas.height;
    var scaleRef = w / 960;
    dCtx.clearRect(0, 0, w, h);
    dCtx.lineCap = 'round';
    dCtx.lineJoin = 'round';

    for (var s = 0; s < vectorStrokes.length; s++) {
      var stroke = vectorStrokes[s];
      var pts = stroke.points;
      if (!pts || !pts.length) continue;
      dCtx.strokeStyle = stroke.color;
      dCtx.fillStyle = stroke.color;
      dCtx.lineWidth = Math.max(1.5, stroke.width * scaleRef);
      if (pts.length === 1) {
        dCtx.beginPath();
        dCtx.arc(pts[0].x * w, pts[0].y * h, dCtx.lineWidth * 0.5, 0, Math.PI * 2);
        dCtx.fill();
        continue;
      }
      dCtx.beginPath();
      dCtx.moveTo(pts[0].x * w, pts[0].y * h);
      for (var i = 1; i < pts.length; i++) {
        var prev = pts[i - 1];
        var curr = pts[i];
        var midX = ((prev.x + curr.x) * 0.5) * w;
        var midY = ((prev.y + curr.y) * 0.5) * h;
        dCtx.quadraticCurveTo(prev.x * w, prev.y * h, midX, midY);
      }
      var last = pts[pts.length - 1];
      dCtx.lineTo(last.x * w, last.y * h);
      dCtx.stroke();
    }
  }

  drawCanvas.addEventListener('pointerdown', function(e) {
    if (!state.drawMode) return;
    resizeDrawCanvas();
    drawingNow = true;
    var r = drawCanvas.getBoundingClientRect();
    var nx = Math.max(0, Math.min(1, (e.clientX - r.left) / Math.max(1, r.width)));
    var ny = Math.max(0, Math.min(1, (e.clientY - r.top) / Math.max(1, r.height)));
    activeStroke = {
      color: state.drawColor,
      width: state.drawWidth,
      points: [{ x: nx, y: ny }]
    };
    vectorStrokes.push(activeStroke);
    redrawVectorScratchpad();
  });

  drawCanvas.addEventListener('pointermove', function(e) {
    if (!drawingNow || !state.drawMode || !activeStroke) return;
    var r = drawCanvas.getBoundingClientRect();
    var nx = Math.max(0, Math.min(1, (e.clientX - r.left) / Math.max(1, r.width)));
    var ny = Math.max(0, Math.min(1, (e.clientY - r.top) / Math.max(1, r.height)));
    var pts = activeStroke.points;
    var prev = pts[pts.length - 1];
    if (!prev || Math.hypot(nx - prev.x, ny - prev.y) > 0.002) {
      pts.push({ x: nx, y: ny });
      redrawVectorScratchpad();
    }
  });

  window.addEventListener('pointerup', function() {
    drawingNow = false;
    activeStroke = null;
  });

  // =========================================================================
  // 7. Hardware Back Hook & DOM Control Wiring
  // =========================================================================
  window.handleAndroidBack = function() {
    if (state.optionsOpen) {
      setOptionsOpen(false);
      return true;
    }
    if (document.fullscreenElement || document.webkitFullscreenElement) {
      if (document.exitFullscreen) document.exitFullscreen();
      else if (document.webkitExitFullscreen) document.webkitExitFullscreen();
      return true;
    }
    if ($('quizOverlay').classList.contains('open')) {
      $('quizOverlay').classList.remove('open');
      return true;
    }
    if (window.innerWidth <= 920 && !$('layout').classList.contains('sidebar-hidden')) {
      setSidebarOpen(false);
      return true;
    }
    return false;
  };

  $('btnToggleSidebar').onclick = function() {
    var hidden = $('layout').classList.contains('sidebar-hidden');
    setSidebarOpen(hidden);
  };
  $('sidebarBackdrop').onclick = function() { setSidebarOpen(false); };

  $('btnLoadCourse').onclick = function() { AndroidBridge.openCoursePicker(nextReqId('pick')); };
  $('btnEmptyLoad').onclick = function() { AndroidBridge.openCoursePicker(nextReqId('pick')); };

  $('btnFetchUrl').onclick = function() {
    var url = $('urlInput').value.trim();
    if (!url) { showToast('Enter a valid course JSON or ZIP URL.', 'warn'); return; }
    AndroidBridge.fetchCourseFromUrl(nextReqId('fetch'), url);
  };

  $('courseSwitcher').onchange = function(e) {
    if (e.target.value) requestCourseManifest(e.target.value);
  };

  $('searchBox').oninput = function(e) {
    var val = e.target.value;
    clearTimeout(searchDebounce);
    searchDebounce = setTimeout(function() { renderCurriculum(val); }, 180);
  };

  $('btnPlay').onclick = function() {
    if (!state.currentSession) return;
    if (state.playing) {
      state.playing = false;
      syncPlayButton('play'); setHudVisible(true, false);
      if (activePackAudio) {
        activePackAudio.pause();
        state.ttsPaused = true;
      } else if (state.voiceOn && activeUtteranceId && state.ttsBackendActive !== 'system') {
        clearSpeechTimers();
        state.ttsPaused = true;
        try { AndroidBridge.pauseSpeak(); } catch (e) { stopPlaybackSpeech(); }
      } else {
        stopPlaybackSpeech();
      }
    } else {
      if (state.ttsPaused && activePackAudio) {
        state.playing = true;
        state.ttsPaused = false;
        syncPlayButton('pause'); scheduleHudAutoHide();
        activePackAudio.play().catch(function(error) {
          showToast('Bundled audio resume failed: ' + String(error), 'error');
        });
      } else if (state.ttsPaused && activeUtteranceId && state.voiceOn && state.ttsBackendActive !== 'system') {
        state.playing = true;
        state.ttsPaused = false;
        syncPlayButton('pause'); scheduleHudAutoHide();
        try { AndroidBridge.resumeSpeak(); } catch (e) { playCurrentSegment(); }
      } else {
        if (segFraction >= 1 && state.sceneIdx >= state.currentSession.scenes.length - 1) {
          setPlaybackPosition(0, 0);
        }
        state.playing = true;
        syncPlayButton('pause'); scheduleHudAutoHide();
        playCurrentSegment();
      }
    }
    requestRedraw();
  };

  $('btnPrevScene').onclick = function() {
    if (!state.currentSession) return;
    setPlaybackPosition(Math.max(0, state.sceneIdx - 1), 0);
    if (state.playing) playCurrentSegment();
    scheduleHudAutoHide();
  };

  $('btnNextScene').onclick = function() {
    if (!state.currentSession) return;
    setPlaybackPosition(Math.min(state.currentSession.scenes.length - 1, state.sceneIdx + 1), 0);
    if (state.playing) playCurrentSegment();
    scheduleHudAutoHide();
  };

  $('btnPrevSession').onclick = function() { setOptionsOpen(false); requestSessionLoad(state.sessionIdx - 1, false, 0, 0); };
  $('btnNextSession').onclick = function() { setOptionsOpen(false); requestSessionLoad(state.sessionIdx + 1, false, 0, 0); };

  // YouTube-style tap on video surface toggles HUD overlay
  if ($('stageFrame')) {
    $('stageFrame').addEventListener('click', function(e) {
      if (state.playerLayout !== 'youtube' || state.drawMode) return;
      if (e.target.closest('button, select, input, .timeline-wrap, #quizOverlay, #drawToolbar, #playerOptionsSheet, #playerOptionsBackdrop')) {
        return;
      }
      var visible = $('playerShell').classList.contains('hud-visible');
      setHudVisible(!visible, true);
    });
  }

  if ($('btnPlayerOptions')) {
    $('btnPlayerOptions').onclick = function(e) {
      e.stopPropagation();
      setOptionsOpen(!state.optionsOpen);
    };
  }
  if ($('btnCloseOptions')) $('btnCloseOptions').onclick = function() { setOptionsOpen(false); };
  if ($('playerOptionsBackdrop')) $('playerOptionsBackdrop').onclick = function() { setOptionsOpen(false); };
  if ($('optRowSpeed')) $('optRowSpeed').onclick = function() { setDialDrawer('speed'); };
  if ($('optRowVolume')) $('optRowVolume').onclick = function() { setDialDrawer('volume'); };

  if ($('btnTogglePlayerLayout')) {
    $('btnTogglePlayerLayout').onclick = function() {
      setPlayerLayout(state.playerLayout === 'youtube' ? 'classic' : 'youtube', true);
    };
  }

  function toggleLabBar() {
    if (!state.hasLabSliders) return;
    state.labBarVisible = !state.labBarVisible;
    syncAuxPanels();
    requestRedraw();
  }
  if ($('btnQuickLab')) {
    $('btnQuickLab').onclick = function(e) {
      e.stopPropagation();
      toggleLabBar();
      scheduleHudAutoHide();
    };
  }
  if ($('btnToggleLabBar')) $('btnToggleLabBar').onclick = toggleLabBar;

  if ($('btnToggleAsrBar')) {
    $('btnToggleAsrBar').onclick = function() {
      state.asrBarVisible = !state.asrBarVisible;
      syncAuxPanels();
    };
  }

  document.addEventListener('keydown', function(e) {
    if (e.key === 'Escape' && state.optionsOpen) {
      setOptionsOpen(false);
    }
  });

  function createHorizontalScrollDial(opts) {
    var track = $(opts.trackId);
    var ruler = $(opts.rulerId);
    var valueEl = $(opts.valueId);
    if (!track || !ruler) return { setValue: function() {}, relayout: function() {} };

    var stepPx = opts.stepPx || 18;
    var steps = Math.round((opts.max - opts.min) / opts.step);
    var currentVal = opts.initial;
    var syncingScroll = false;
    var syncReleaseTimer = null;
    var dragActive = false;
    var dragStartX = 0;
    var dragStartScroll = 0;
    var padLeft = document.createElement('div');
    var padRight = document.createElement('div');
    padLeft.className = 'dial-pad';
    padRight.className = 'dial-pad';

    ruler.innerHTML = '';
    ruler.appendChild(padLeft);

    var tickNodes = [];
    for (var i = 0; i <= steps; i++) {
      var val = Number((opts.min + i * opts.step).toFixed(4));
      var tick = document.createElement('div');
      var isMajor = (i % opts.majorEvery === 0);
      tick.className = 'dial-tick' + (isMajor ? ' major' : '');
      tick.style.width = stepPx + 'px';
      tick.dataset.index = String(i);
      if (isMajor) {
        var lbl = document.createElement('span');
        lbl.className = 'dial-tick-lbl';
        lbl.textContent = opts.tickLabel(val);
        tick.appendChild(lbl);
      }
      var bar = document.createElement('span');
      bar.className = 'dial-tick-bar';
      tick.appendChild(bar);

      (function(targetVal) {
        tick.onclick = function() {
          setValue(targetVal, true, true);
        };
      })(val);

      tickNodes.push(tick);
      ruler.appendChild(tick);
    }
    ruler.appendChild(padRight);

    function updatePadding() {
      var w = track.clientWidth || 220;
      var pad = Math.max(24, Math.floor((w - stepPx) / 2));
      padLeft.style.width = pad + 'px';
      padRight.style.width = pad + 'px';
    }

    function highlightNearest(val) {
      var idx = Math.max(0, Math.min(steps, Math.round((val - opts.min) / opts.step)));
      for (var k = 0; k < tickNodes.length; k++) {
        tickNodes[k].classList.toggle('active-tick', k === idx);
      }
      if (valueEl) valueEl.textContent = opts.formatValue(val);
      track.setAttribute('aria-valuenow', String(opts.ariaValue ? opts.ariaValue(val) : val));
    }

    function valueToScrollLeft(val) {
      var idx = (val - opts.min) / opts.step;
      return Math.max(0, Math.min(steps * stepPx, Math.round(idx * stepPx)));
    }

    function scrollLeftToValue(sl) {
      var idx = Math.max(0, Math.min(steps, Math.round(sl / stepPx)));
      return Number((opts.min + idx * opts.step).toFixed(4));
    }

    function setValue(val, notify, smooth) {
      var clamped = Math.max(opts.min, Math.min(opts.max, Number(val)));
      var snapped = Number((opts.min + Math.round((clamped - opts.min) / opts.step) * opts.step).toFixed(4));
      var changed = Math.abs(snapped - currentVal) > 1e-5;
      currentVal = snapped;
      highlightNearest(snapped);
      updatePadding();
      syncingScroll = true;
      clearTimeout(syncReleaseTimer);
      var targetLeft = valueToScrollLeft(snapped);
      if (smooth && typeof track.scrollTo === 'function') {
        try { track.scrollTo({ left: targetLeft, behavior: 'smooth' }); } catch (e) { track.scrollLeft = targetLeft; }
      } else {
        track.scrollLeft = targetLeft;
      }
      syncReleaseTimer = setTimeout(function() { syncingScroll = false; }, smooth ? 240 : 60);
      if (notify && changed) opts.onChange(snapped);
    }

    track.addEventListener('scroll', function() {
      if (syncingScroll) return;
      var nextVal = scrollLeftToValue(track.scrollLeft);
      if (Math.abs(nextVal - currentVal) > 1e-5) {
        currentVal = nextVal;
        highlightNearest(nextVal);
        opts.onChange(nextVal);
      }
    }, { passive: true });

    track.addEventListener('wheel', function(e) {
      var delta = Math.abs(e.deltaX) > Math.abs(e.deltaY) ? e.deltaX : e.deltaY;
      if (!delta) return;
      e.preventDefault();
      var dir = delta > 0 ? 1 : -1;
      setValue(currentVal + dir * opts.step, true, false);
    }, { passive: false });

    track.addEventListener('pointerdown', function(e) {
      if (e.pointerType !== 'mouse') return;
      dragActive = true;
      dragStartX = e.clientX;
      dragStartScroll = track.scrollLeft;
      track.classList.add('dragging');
      if (track.setPointerCapture) { try { track.setPointerCapture(e.pointerId); } catch (err) {} }
    });

    track.addEventListener('pointermove', function(e) {
      if (!dragActive) return;
      track.scrollLeft = dragStartScroll - (e.clientX - dragStartX);
    });

    function endDrag() {
      if (!dragActive) return;
      dragActive = false;
      track.classList.remove('dragging');
    }
    track.addEventListener('pointerup', endDrag);
    track.addEventListener('pointercancel', endDrag);

    track.addEventListener('keydown', function(e) {
      if (e.key === 'ArrowRight' || e.key === 'ArrowUp') {
        e.preventDefault();
        setValue(currentVal + opts.step, true, false);
      } else if (e.key === 'ArrowLeft' || e.key === 'ArrowDown') {
        e.preventDefault();
        setValue(currentVal - opts.step, true, false);
      }
    });

    updatePadding();
    setValue(opts.initial, false, false);

    return {
      setValue: function(v, notify, smooth) { setValue(v, !!notify, !!smooth); },
      relayout: function() {
        updatePadding();
        syncingScroll = true;
        track.scrollLeft = valueToScrollLeft(currentVal);
        clearTimeout(syncReleaseTimer);
        syncReleaseTimer = setTimeout(function() { syncingScroll = false; }, 50);
      }
    };
  }

  var speedApplyDebounce = null;
  var speedDial = createHorizontalScrollDial({
    trackId: 'speedDialTrack',
    rulerId: 'speedDialRuler',
    valueId: 'speedDialValue',
    min: 0.5,
    max: 2.0,
    step: 0.05,
    majorEvery: 5,
    stepPx: 14,
    initial: state.speed,
    tickLabel: function(v) { return v.toFixed(2).replace(/0$/, '') + 'x'; },
    formatValue: function(v) { return v.toFixed(2) + 'x'; },
    onChange: function(nextSpeed) {
      state.speed = nextSpeed;
      syncOptionReadouts();
      updateTimelineAndCaptions();
      saveProgress();
      clearTimeout(speedApplyDebounce);
      speedApplyDebounce = setTimeout(function() {
        if (activeUtteranceId && state.voiceOn) {
          try { AndroidBridge.setPlaybackSpeed(state.speed); } catch (err) {}
          if (activePackAudio) activePackAudio.playbackRate = state.speed;
        } else if (state.playing) {
          playCurrentSegment();
        }
      }, 45);
    }
  });

  function syncMuteButton() {
    var btn = $('btnVolumeMute');
    if (!btn) return;
    var muted = state.volume <= 0.001;
    btn.textContent = muted ? 'Unmute' : 'Mute';
    btn.classList.toggle('active', muted);
  }

  var volumeDial = createHorizontalScrollDial({
    trackId: 'volumeDialTrack',
    rulerId: 'volumeDialRuler',
    valueId: 'volumeDialValue',
    min: 0.0,
    max: 1.0,
    step: 0.05,
    majorEvery: 5,
    stepPx: 14,
    initial: state.volume,
    tickLabel: function(v) { return Math.round(v * 100) + '%'; },
    formatValue: function(v) { return Math.round(v * 100) + '%'; },
    ariaValue: function(v) { return Math.round(v * 100); },
    onChange: function(nextVol) {
      state.volume = nextVol;
      if (nextVol > 0.01) state.lastNonZeroVolume = nextVol;
      syncMuteButton();
      syncOptionReadouts();
      saveProgress();
      try { AndroidBridge.setPlaybackVolume(state.volume); } catch (err) {}
      if (activePackAudio) activePackAudio.volume = state.volume;
    }
  });
  syncMuteButton();

  $('btnSpeedReset').onclick = function() {
    speedDial.setValue(1.0, true, true);
  };

  $('btnVolumeMute').onclick = function() {
    if (state.volume > 0.01) {
      state.lastNonZeroVolume = state.volume;
      volumeDial.setValue(0.0, true, true);
    } else {
      volumeDial.setValue(state.lastNonZeroVolume > 0.05 ? state.lastNonZeroVolume : 1.0, true, true);
    }
  };

  $('btnCram').onclick = function() {
    state.cramMode = !state.cramMode;
    $('btnCram').classList.toggle('active', state.cramMode);
    $('btnCram').setAttribute('aria-pressed', String(state.cramMode));
    $('btnCram').textContent = state.cramMode ? 'Cram: ON' : 'Cram: OFF';
    saveProgress();
    showToast(state.cramMode ? 'Cram Mode ON: formulas & traps only.' : 'Cram Mode OFF: full lesson narration.', 'info');
  };

  $('btnVoice').onclick = function() {
    state.voiceOn = !state.voiceOn;
    $('btnVoice').classList.toggle('active', state.voiceOn);
    $('btnVoice').textContent = state.voiceOn ? 'Voice: ON' : 'Voice: OFF';
    if (state.playing) {
      stopPlaybackSpeech();
      playCurrentSegment();
    } else {
      stopPlaybackSpeech();
    }
  };

  $('voiceEngineSelect').onchange = function(e) {
    state.voiceBackend = e.target.value === 'system' ? 'system' : 'piper';
    AndroidBridge.setVoiceBackend(state.voiceBackend);
    if (state.playing && state.voiceOn) playCurrentSegment();
  };

  $('btnCC').onclick = function() {
    state.captionsOn = !state.captionsOn;
    $('btnCC').classList.toggle('active', state.captionsOn);
    $('btnCC').setAttribute('aria-pressed', String(state.captionsOn));
    updateTimelineAndCaptions();
    requestRedraw();
    scheduleHudAutoHide();
  };

  $('btnStageTheme').onclick = function() {
    state.stageTheme = state.stageTheme === '3b1b_slate' ? 'academic_white' : '3b1b_slate';
    $('btnStageTheme').textContent = state.stageTheme === '3b1b_slate' ? 'Stage: Slate 3B1B' : 'Stage: Whiteboard';
    var swEl = document.querySelector('.stage-wrap');
    if (swEl) swEl.classList.toggle('slate-theme', state.stageTheme === '3b1b_slate');
    requestRedraw();
  };

  $('powerProfileSelect').onchange = function(e) {
    state.powerProfile = ['saver', 'balanced', 'studio'].indexOf(e.target.value) >= 0 ? e.target.value : 'balanced';
    AndroidBridge.setPowerProfile(state.powerProfile);
    if (window.ManimLiteEngine) window.ManimLiteEngine.invalidate();
    requestRedraw();
  };

  $('speakerSidSelect').onchange = function(e) {
    AndroidBridge.setSpeakerSid(parseInt(e.target.value, 10) || 0);
  };

  $('supertonicSteps').oninput = function(e) {
    var steps = parseInt(e.target.value, 10) || 5;
    $('supertonicStepsValue').textContent = String(steps);
    AndroidBridge.setSupertonicSteps(steps);
  };

  $('btnPrecacheLesson').onclick = function() {
    if (!state.currentSession) {
      showToast('Load a lesson before pre-rendering its audio.', 'warn');
      return;
    }
    var texts = [];
    (state.currentSession.scenes || []).forEach(function(scene) {
      getSceneSegments(scene).forEach(function(segment) {
        if (segment.text) texts.push(segment.text);
      });
    });
    var requestId = nextReqId('precache');
    state.pendingPrecacheRequestId = requestId;
    $('precacheProgressBox').classList.remove('hidden');
    $('precacheProgressMsg').textContent = 'Pre-rendering lesson audio\u2026';
    $('precacheProgressPct').textContent = '0%';
    $('precacheProgressFill').style.width = '0%';
    AndroidBridge.precacheLessonAsync(
      requestId,
      state.courseId,
      state.currentSession.id || '',
      JSON.stringify(texts),
      state.speed
    );
  };

  $('btnCancelPrecache').onclick = function() {
    AndroidBridge.cancelPrecache();
    $('precacheProgressMsg').textContent = 'Pre-render cancelled';
  };

  function setDrawMode(enabled) {
    state.drawMode = !!enabled;
    $('btnDraw').classList.toggle('active', state.drawMode);
    $('btnDraw').textContent = state.drawMode ? 'Draw: ON' : 'Draw';
    drawCanvas.classList.toggle('drawing', state.drawMode);
    $('drawToolbar').classList.toggle('visible', state.drawMode);
    $('playerShell').classList.toggle('draw-active', state.drawMode);
    if (state.drawMode) {
      setOptionsOpen(false);
      setHudVisible(false, false);
      resizeDrawCanvas();
    } else {
      setHudVisible(true, state.playing);
    }
  }

  $('btnDraw').onclick = function() {
    setDrawMode(!state.drawMode);
  };

  if ($('btnDoneDraw')) {
    $('btnDoneDraw').onclick = function() {
      setDrawMode(false);
    };
  }

  $('strokeWidthSelect').onchange = function(e) {
    state.drawWidth = parseFloat(e.target.value) || 4;
  };

  $('btnUndoDraw').onclick = function() {
    if (vectorStrokes.length) {
      vectorStrokes.pop();
      redrawVectorScratchpad();
    }
  };

  $('btnClearDraw').onclick = function() {
    vectorStrokes = [];
    activeStroke = null;
    redrawVectorScratchpad();
  };

  document.querySelectorAll('.swatch').forEach(function(sw) {
    sw.onclick = function() {
      document.querySelectorAll('.swatch').forEach(function(x) { x.classList.remove('selected'); });
      sw.classList.add('selected');
      state.drawColor = sw.dataset.color;
    };
  });

  $('btnFullscreen').onclick = function() {
    var shell = $('playerShell');
    if (document.fullscreenElement || document.webkitFullscreenElement) {
      if (document.exitFullscreen) document.exitFullscreen();
      else if (document.webkitExitFullscreen) document.webkitExitFullscreen();
    } else if (shell.requestFullscreen) {
      shell.requestFullscreen();
    } else if (shell.webkitRequestFullscreen) {
      shell.webkitRequestFullscreen();
    }
  };

  $('timelineWrap').onclick = function(e) {
    if (!state.currentSession || !state.currentSession.scenes.length) return;
    var r = $('timelineTrack').getBoundingClientRect();
    var frac = Math.max(0, Math.min(0.99999, (e.clientX - r.left) / Math.max(1, r.width)));
    var tl = computeSessionTimeline(state.currentSession);
    var targetSec = frac * tl.totalSec;
    var chosenScene = 0;
    for (var i = 0; i < tl.sceneStarts.length; i++) {
      if (targetSec >= tl.sceneStarts[i]) chosenScene = i;
    }
    var segs = getSceneSegments(state.currentSession.scenes[chosenScene]);
    var sceneFrac = (targetSec - tl.sceneStarts[chosenScene]) / Math.max(1, tl.sceneDurs[chosenScene]);
    var chosenSeg = Math.min(Math.max(0, segs.length - 1), Math.floor(sceneFrac * segs.length));
    setPlaybackPosition(chosenScene, chosenSeg);
    if (state.playing) playCurrentSegment();
    scheduleHudAutoHide();
  };

  $('btnModalResume').onclick = function() {
    $('quizOverlay').classList.remove('open');
    state.playing = true;
    syncPlayButton('pause'); scheduleHudAutoHide();
    playCurrentSegment();
  };
  $('btnModalClose').onclick = function() { $('quizOverlay').classList.remove('open'); };

  $('btnMarkDone').onclick = function() {
    if (!state.currentSession) return;
    var id = state.currentSession.id;
    state.completed[id] = !state.completed[id];
    updateMarkDoneButton();
    saveProgress();
    renderCurriculum($('searchBox').value);
  };

  $('btnAsrMic').onclick = function() {
    if (state.asrListening) {
      AndroidBridge.stopAsrListening(state.asrReqId || nextReqId('asr'));
    } else {
      state.asrReqId = nextReqId('asr');
      AndroidBridge.startAsrListening(state.asrReqId, $('asrModeSelect').value);
    }
  };

  $('btnTestPiper').onclick = function() {
    stopLessonForSideAudio();
    testUtteranceId = nextReqId('test');
    AndroidBridge.speak(
      testUtteranceId,
      state.courseId,
      'VOICE_TEST',
      0,
      0,
      'Hello! Your offline Piper neural tutor voice is active and synchronized.',
      state.speed
    );
  };

  $('btnImportVoice').onclick = function() {
    AndroidBridge.openPiperVoicePicker(nextReqId('voice'));
  };

  $('btnClearPiperCache').onclick = function() {
    AndroidBridge.clearPiperCacheAsync(nextReqId('cache'));
  };

  function pushPiperTuning() {
    var threads = parseInt($('piperThreadsSelect').value || '2', 10) || 2;
    var pauseMs = parseInt($('piperPauseSelect').value || '280', 10) || 280;
    AndroidBridge.setPiperTuning(threads, pauseMs);
  }
  $('piperThreadsSelect').onchange = pushPiperTuning;
  $('piperPauseSelect').onchange = pushPiperTuning;

  $('btnExportProgress').onclick = function() {
    var backup = JSON.stringify({
      schema_version: 1,
      courseId: state.courseId,
      completed: state.completed,
      scores: state.scores,
      quizAttempts: state.quizAttempts,
      mistakeSnapshots: state.mistakeSnapshots,
      sm2State: state.sm2State,
      notesText: state.notesText,
      sessionIdx: state.sessionIdx,
      sceneIdx: state.sceneIdx,
      segIdx: state.segIdx
    }, null, 2);
    AndroidBridge.exportProgressAsync(nextReqId('exp'), state.courseId, backup);
  };

  $('btnImportProgress').onclick = function() {
    AndroidBridge.importProgressAsync(nextReqId('imp'));
  };

  document.querySelectorAll('.tab-btn').forEach(function(tb) {
    tb.onclick = function() {
      document.querySelectorAll('.tab-btn').forEach(function(x) { x.classList.remove('active'); });
      document.querySelectorAll('.tab-panel').forEach(function(x) { x.classList.remove('active'); });
      tb.classList.add('active');
      $(tb.dataset.tab).classList.add('active');
      requestRedraw();
    };
  });

  document.addEventListener('visibilitychange', function() {
    if (document.hidden) {
      if (frameHandle !== null) { cancelAnimationFrame(frameHandle); frameHandle = null; }
      if (idleTimer !== null) { clearTimeout(idleTimer); idleTimer = null; }
    } else {
      lastFrame = performance.now();
      requestRedraw();
    }
  });

  window.addEventListener('resize', function() {
    resizeDrawCanvas();
    speedDial.relayout();
    volumeDial.relayout();
    if (window.innerWidth > 920) $('sidebarBackdrop').classList.remove('visible');
    requestRedraw();
  });

  // =========================================================================
  // 8. Bootstrap Handshake
  // =========================================================================
  if (window.innerWidth <= 920) setSidebarOpen(false);
  var savedLayout = 'youtube';
  try { savedLayout = localStorage.getItem('tutor_player_layout') || 'youtube'; } catch (e) {}
  setPlayerLayout(savedLayout, false);
  syncOptionReadouts();
  try {
    var boot = JSON.parse(AndroidBridge.onUiReady() || '{}');
    if (boot.piper) renderPiperInfo(boot.piper);
    if (boot.asr) {
      renderAsrUi({
        state: boot.asr.ready ? 'ready' : 'unavailable',
        modelName: boot.asr.modelName || 'Not installed',
        rmsLevel: 0
      });
    }
    if (boot.nativeError) showToast(boot.nativeError, 'error');
  } catch (e) {
    showToast('Startup handshake warning: ' + e, 'warn');
  }
  AndroidBridge.listCoursesAsync(nextReqId('cat'));
  scheduleTick();
})();
