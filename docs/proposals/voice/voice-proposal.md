# Proposal: voice latency fixes (innovator)

Evidence: Fa's debug bar chunk=25707 ms, audio=42720 ms. Cause by code reading (ai-agent/index.html on main, nothing run on a phone):
fallback hops with 4.5/9 s timeouts (L1623, L1629, L1639), previews ranked first (L310-315), 5-minute failure memory (L1615),
merged sentence queue (L1528, sqFeed L1536-1540).

`voice-logic.js` holds the three fixes as pure functions. `voice-logic.test.js` has 15 Node tests (run: `node --test docs/proposals/voice`; all pass locally, Node only, no browser).

Fixes
1. rankModels: stable models before previews, then newest version.
2. FailureMemory: 30 minutes instead of 5. usable() never returns an empty list.
3. tryModels: total cap 8 s, hop timeout clipped to the time left, one clear Arabic message when all fail.
4. SentenceQueue: first clip starts at 8+ chars on a comma or sentence end, later clips 14+, spoken one at a time (no q.splice(0).join(' ')).

What these tests do NOT cover (needs the integrator, in index.html or Kotlin)
- Wiring: replace listGModels sort (L312), GBAD window (L1615) and the loop in chatGeminiInner (L1618-1639), sqPump (L1528), sqFeed (L1536). A browser or emulator test must check the real fetch/abort behavior.
- NativeTts chunked synthesis (NativeTts.java L268-316): first audio still waits for one full chunk. Smaller first chunk is a Kotlin/Java change; speed on the phone is unmeasured.
- "Invalid audio buffer size" (NativeTts L285-288) and Gemini Live failure: not addressed. Live cause is UNKNOWN until Fa sends the glerr= line.
- Real model availability: ranking cannot make Google's servers less busy.
