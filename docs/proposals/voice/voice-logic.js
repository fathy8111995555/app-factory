'use strict';
// Pure logic proposed for ai-agent/index.html (voice latency fixes). No DOM, no network, injected clock.
// Mirrors: listGModels ranking (L310-315), GBAD failure memory (L1615), fallback loop (L1618-1639),
// sentence queue (sqFeed/sqPump, L1528-1540).

function ver(n) { var m = /gemini-(\d+(?:\.\d+)?)/.exec(n); return m ? parseFloat(m[1]) : 0; }

// Stable (non-preview) models first, then newest version, then name. Today: newest version first, preview only breaks ties.
function rankModels(list) {
  return list.slice().sort(function (x, y) {
    var px = /preview/.test(x) ? 1 : 0, py = /preview/.test(y) ? 1 : 0;
    if (px !== py) return px - py;
    var d = ver(y) - ver(x);
    if (d !== 0) return d;
    return x < y ? -1 : x > y ? 1 : 0;
  });
}

// Failure memory. Today the window is 300000 ms (5 min). Proposed 1800000 ms (30 min).
var BAD_WINDOW_MS = 30 * 60 * 1000;
function FailureMemory(windowMs) { this.w = windowMs || BAD_WINDOW_MS; this.t = {}; }
FailureMemory.prototype.mark = function (m, now) { this.t[m] = now; };
FailureMemory.prototype.isBad = function (m, now) { return this.t[m] !== undefined && now - this.t[m] < this.w; };
FailureMemory.prototype.usable = function (models, now) {
  var self = this, ok = models.filter(function (m) { return !self.isBad(m, now); });
  return ok.length ? ok : models; // never end with an empty list
};

// Try models in order until one works or the total budget is spent.
// call(model, hopTimeoutMs) -> Promise resolving {ok:true,...} or {ok:false,status}. Hops that hit the cap are not started.
async function tryModels(opts) {
  var models = opts.memory.usable(opts.models, opts.now()), start = opts.now(), steps = [];
  var cap = opts.capMs == null ? 8000 : opts.capMs, hop = opts.hopMs == null ? 4500 : opts.hopMs;
  for (var i = 0; i < models.length; i++) {
    var left = cap - (opts.now() - start);
    if (left <= 0) break;
    var r;
    try { r = await opts.call(models[i], Math.min(hop, left)); } catch (e) { r = { ok: false, status: 'error' }; }
    if (r && r.ok) return { ok: true, model: models[i], result: r, steps: steps };
    opts.memory.mark(models[i], opts.now());
    steps.push({ model: models[i], status: r && r.status });
  }
  return { ok: false, steps: steps, elapsedMs: opts.now() - start, message: failureMessage(steps) };
}
function failureMessage(steps) {
  // One clear message in Egyptian Arabic, no per-hop spam.
  return 'جوجل زحمة دلوقتي (جربت ' + steps.length + ' موديل). جرب تاني بعد شوية.';
}

// Sentence queue. First clip starts early (>= 8 chars at . ! ? ؟ … newline , ، followed by space),
// later clips need >= 14 chars like today. Clips are spoken one at a time, never merged.
function SentenceQueue(speak) {
  this.speak = speak; this.buf = ''; this.q = []; this.speaking = false; this.started = false;
}
SentenceQueue.prototype.feed = function (txt) {
  this.buf += txt;
  var min = this.started || this.q.length ? 14 : 8;
  var re = /[.!?\u061F\u2026\n,\u060C]+(?=\s)/g, m, cut = -1;
  while ((m = re.exec(this.buf))) { var e = m.index + m[0].length; if (e >= min) { cut = e; break; } }
  if (cut > 0) {
    var s = this.buf.slice(0, cut).trim(); this.buf = this.buf.slice(cut);
    if (s) { this.q.push(s); this.pump(); }
    this.feed('');
  }
};
SentenceQueue.prototype.pump = function () {
  if (this.speaking || !this.q.length) return;
  this.speaking = true; this.started = true;
  this.speak(this.q.shift()); // one clip, not q.splice(0).join(' ')
};
SentenceQueue.prototype.clipDone = function () { this.speaking = false; this.pump(); };
SentenceQueue.prototype.finish = function () {
  var rest = this.buf.trim(); this.buf = ''; if (rest) this.q.push(rest); this.pump();
};

module.exports = { rankModels, FailureMemory, tryModels, failureMessage, SentenceQueue, BAD_WINDOW_MS };
