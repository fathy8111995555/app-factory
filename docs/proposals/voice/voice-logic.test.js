'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const { rankModels, FailureMemory, tryModels, SentenceQueue } = require('./voice-logic.js');

test('stable models rank before newer previews', () => {
  const r = rankModels(['gemini-3.8-flash-preview', 'gemini-2.5-flash', 'gemini-3-flash-preview', 'gemini-2.0-flash']);
  assert.deepEqual(r, ['gemini-2.5-flash', 'gemini-2.0-flash', 'gemini-3.8-flash-preview', 'gemini-3-flash-preview']);
});
test('within stable, higher version first; ties by name', () => {
  assert.deepEqual(rankModels(['gemini-2.5-flash-b', 'gemini-2.5-flash-a', 'gemini-3-flash']), ['gemini-3-flash', 'gemini-2.5-flash-a', 'gemini-2.5-flash-b']);
});
test('rankModels does not mutate its input', () => {
  const a = ['b-preview', 'a']; rankModels(a); assert.deepEqual(a, ['b-preview', 'a']);
});

test('failure memory: bad for 30 min, usable again after', () => {
  const m = new FailureMemory(); m.mark('x', 1000);
  assert.equal(m.isBad('x', 1000 + 29 * 60000), true);
  assert.equal(m.isBad('x', 1000 + 30 * 60000), false);
  assert.equal(m.isBad('never', 5), false);
});
test('usable() skips bad models but never returns an empty list', () => {
  const m = new FailureMemory(); m.mark('a', 0);
  assert.deepEqual(m.usable(['a', 'b'], 10), ['b']);
  m.mark('b', 0);
  assert.deepEqual(m.usable(['a', 'b'], 10), ['a', 'b']);
});

function clock(start = 0) { let t = start; return { now: () => t, tick: (ms) => { t += ms; } }; }

test('first working model wins; failed ones are remembered', async () => {
  const c = clock(), mem = new FailureMemory();
  const call = async (m) => { c.tick(1000); return m === 'c' ? { ok: true } : { ok: false, status: 503 }; };
  const r = await tryModels({ models: ['a', 'b', 'c', 'd'], memory: mem, now: c.now, call });
  assert.equal(r.ok, true); assert.equal(r.model, 'c');
  assert.deepEqual(r.steps.map(s => s.model), ['a', 'b']);
  assert.equal(mem.isBad('a', c.now()), true); assert.equal(mem.isBad('c', c.now()), false);
});
test('total cap: stops starting new hops after 8 s, with one clear message', async () => {
  const c = clock(), mem = new FailureMemory(); const tried = [];
  const call = async (m) => { tried.push(m); c.tick(4500); return { ok: false, status: 503 }; };
  const r = await tryModels({ models: ['a', 'b', 'c', 'd', 'e'], memory: mem, now: c.now, call });
  assert.equal(r.ok, false);
  assert.deepEqual(tried, ['a', 'b']);            // 2 hops of 4.5 s = 9 s, third never starts
  assert.ok(r.elapsedMs <= 9000);
  assert.match(r.message, /جوجل زحمة/);
});
test('hop timeout is clipped to the time left in the budget', async () => {
  const c = clock(), mem = new FailureMemory(); const given = [];
  const call = async (m, ms) => { given.push(ms); c.tick(ms); return { ok: false }; };
  await tryModels({ models: ['a', 'b', 'c'], memory: mem, now: c.now, call });
  assert.deepEqual(given, [4500, 3500]);
});
test('a thrown call counts as a failed hop, not a crash', async () => {
  const c = clock(), mem = new FailureMemory();
  const call = async (m) => { c.tick(100); if (m === 'a') throw new Error('net'); return { ok: true }; };
  const r = await tryModels({ models: ['a', 'b'], memory: mem, now: c.now, call });
  assert.equal(r.model, 'b');
});
test('models marked bad on an earlier reply are skipped on the next one', async () => {
  const c = clock(), mem = new FailureMemory(); mem.mark('a', 0); const tried = [];
  const call = async (m) => { tried.push(m); return { ok: true }; };
  await tryModels({ models: ['a', 'b'], memory: mem, now: () => 1000, call });
  assert.deepEqual(tried, ['b']);
});

test('queue: first short clause starts speech early (>= 8 chars at a comma)', () => {
  const spoken = []; const q = new SentenceQueue(t => spoken.push(t));
  q.feed('أهلا يا فتحي، '); q.feed('عامل إيه النهارده؟ ');
  assert.equal(spoken[0], 'أهلا يا فتحي،');
});
test('queue: text shorter than 8 chars does not start a clip', () => {
  const spoken = []; const q = new SentenceQueue(t => spoken.push(t));
  q.feed('أيوه، '); assert.equal(spoken.length, 0);
});
test('queue: clips are spoken one at a time and never merged', () => {
  const spoken = []; const q = new SentenceQueue(t => spoken.push(t));
  q.feed('الجملة الأولى هنا. '); q.feed('الجملة التانية هنا. '); q.feed('الجملة التالتة هنا. ');
  assert.deepEqual(spoken, ['الجملة الأولى هنا.']);
  q.clipDone(); assert.deepEqual(spoken, ['الجملة الأولى هنا.', 'الجملة التانية هنا.']);
  q.clipDone(); assert.equal(spoken.length, 3);
});
test('queue: later clips need 14 chars, so short fragments do not make tiny clips', () => {
  const spoken = []; const q = new SentenceQueue(t => spoken.push(t));
  q.feed('أهلا يا فتحي، '); q.clipDone();
  q.feed('تمام، '); assert.equal(spoken.length, 1);
});
test('queue: finish flushes the unpunctuated tail', () => {
  const spoken = []; const q = new SentenceQueue(t => spoken.push(t));
  q.feed('كلام من غير نقطة في الآخر'); assert.equal(spoken.length, 0);
  q.finish(); assert.deepEqual(spoken, ['كلام من غير نقطة في الآخر']);
});
