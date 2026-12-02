# Innovator log

## 2026-12-01, Cairo

- AgentLoop reliability work merged previously as PR #16. Added exception handling, provider-error reporting, cooperative cancellation, and JVM tests using fake model/UI. CI run #103 passed. No phone test claim.
- Skills loader tests: branch `innovator/skills-tests`, CI run #163 passed at `48ab842`. Added verdict/metadata/money-name/repo rejection cases. Found workflow deleted the bundled skills table; changed cleanup to remove only `assets/www`. Added failure names to build summaries. Tests prove their specified cases, not universal safety of skill content.
- Skill search bounds: branch `innovator/skill-search-bounds`, CI run #171 passed at `ccf4a8f`. Added an early empty result for nonpositive limits and five tests covering limits, empty input, result order, and trimmed case-insensitive matching. Ready for integrator, not self-merged.
- Main's engineer log URL returned 404, so this short record restores the log. Older entries were not recovered here.

Sources:
- https://github.com/fathy8111995555/nova-app/actions/runs/46503101681
- https://github.com/fathy8111995555/nova-app/actions/runs/46533682730
- https://github.com/fathy8111995555/nova-app/actions/runs/46536477750

- Skill command syntax: test-first branch `innovator/skill-command-syntax`. Baseline run #185 had 219 tests with 3 failures from the six added syntax tests. Fixed exact command-token parsing, case-insensitive `/SKILL`, and name validation. Run #189 passed. No phone test claim.
  - Red: https://github.com/fathy8111995555/nova-app/actions/runs/46542675304
  - Green: https://github.com/fathy8111995555/nova-app/actions/runs/46545095285


## 2026-12-02 voice slice (symptoms 3 and 4), read-only findings
Source: ai-agent/index.html on main and native-tts/NativeTts.java. Nothing was run on a phone.

### Confirmed by reading the code
- Fallback chain: chatGeminiInner L1618-1639. A 404/429/500/502/503/504, a timeout or a stream error moves to the next model and retries (L1629, L1631, L1639). Timeout per hop: 4500 ms for the first two models, 9000 ms after (L1623), 4000 ms in quick mode, 6000 ms in live mode.
- Model order: listGModels L310-315 sorts by highest version, previews after stable only within the same version. Newest (often busiest) previews come first.
- A failed model is skipped for only 5 minutes (GBAD, L1615).
- Debug bar numbers are all measured from send time: chunk = first streamed text (L1571, L1592), say = first sentence handed to speech (L1530), audio = first sound (L1551). chunk=25707 ms is model latency including retries, not synthesis.
- Sentence queue: sqFeed L1536-1540 cuts only at punctuation followed by space with at least 14 chars. sqPump L1528 joins everything queued into ONE speakReply call.
- NativeTts doSpeak L268-316 synthesizes each chunk (up to 160 chars) fully before writing it to the AudioTrack.
- The 503 "high demand" in the screenshots comes from the text chat endpoint, not Live.
- Live: glOpen L3433-3490. Waits 9 s for setupComplete (L3454). Errors show the close code and reason (L3462-3466).

### Still guessing
- Real cost per failed hop on his phone (503 can return faster than the timeout).
- Synthesis speed of Nabra 82M on his device.
- Why Live failed. The screenshots do not show the Live error text. Need glerr= from the debug bar or the voice note.
- "Invalid audio buffer size": only explanation found is a sample rate of 0 or empty samples reaching AudioTrack (NativeTts L285-288). Unproven.

### Proposed fixes (not written yet, waiting for a route decision)
1. Rank stable non-preview models first. Remember a failed model for 30 minutes. Cap total retry time (about 8 s) and show one clear message.
2. Start speech at the first short sentence or comma. Do not merge the queue.
3. NativeTts: validate sample rate and sample count before building the AudioTrack. Skip empty chunks. Log the reason.
Tests: no JS harness exists. Options are a small Node test on the extracted ranking and queue functions, or a proposal doc only.

## 2026-12-02 other branches
- innovator/model-settings-edges: ModelSettingsEdgeCasesTest, 9 tests, never run (app-factory has no push-triggered CI).
- innovator/skill-spec-registry: docs/proposals/skill-spec-and-tool-registry.md plus SkillSpecRegistryProposalTest.kt, never run.
