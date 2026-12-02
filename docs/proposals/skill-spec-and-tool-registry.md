# Proposal: skill spec + tool registry (innovator, JVM-tested)

Status: proposal only. Nothing in app/src/main changes. Reference code and tests:
`app/src/test/java/com/builder/htmlapp/engine/SkillSpecRegistryProposalTest.kt`.

## What exists today
- `SkillCommands` (engine) already holds audited skills as inert rows: name, pinned commit, license, verdict. It re-validates every row and drops money-looking ones. Skill text is never run.
- `ai-agent/index.html` has a hardcoded `TOOLS` list and a read-only set `NV_RO`. `RiskGate`, `AppPolicy` and `ProductionActionGate` decide every action.
- So the gap is small: there is no declared link between a skill, its tools and its permissions.

## What a JSON spec can and cannot do
A spec declares a capability. It creates no function. A tool runs only if app code registered a tool with that exact name. The registry reports `unbound()` tools (declared, not implemented) and refuses to run them. Loading new code from a JSON file or from the network is not proposed: it needs a signed update path and is a separate decision.

## Spec fields (all required except verification for read-only skills)
id, name, version (x.y.z), category, description, module (must be inside `com.builder.htmlapp`), tools[], permissions[], execution{mode: local|assist, requires_confirmation, requires_network}, verification[].
The agent field from the ChatGPT draft is left out: the repo has one brain, so it would be an unused field.

## Rules the validator enforces (each has a test)
1. Unknown top-level or execution fields are rejected, so no script or URL rides along.
2. Permissions come from a closed list. Unknown ones (for example PAY) are rejected. No money permission exists.
3. Any mutating permission (TAP, TYPE_TEXT, OPEN_APP, WRITE_NOTES) needs requires_confirmation=true and at least one verification step.
4. requires_network must match the NETWORK permission.
5. Money-looking ids, names, descriptions or tools are rejected (same words as SkillCommands, plus RiskGate).
6. Duplicate spec ids and duplicate tool ownership are rejected.

## Registry rules (each has a test)
- A tool cannot register unless a spec declares it.
- Arguments are checked for required names before execution.
- Money in any argument is refused, even for read-only tools.
- A confirmation-required tool returns NeedsConfirmation and does not run until confirmed.
- Text that came from a page or file (Origin.PAGE_OR_FILE) can never trigger a mutating tool, even if confirmed. This is the "page text is data" rule made executable.

## What the tests do not prove
They run on the JVM with fake tools. They say nothing about Accessibility Service behavior, Android background limits, or a real planner. `execute` is a plain function here; the real interface would be `suspend`.

## Suggested path
1. Review the field list and the closed permission set. 2. If accepted, move the validator and registry into app/src/main (integrator's lane) with the same tests. 3. Add one spec per existing tool group, starting with the read-only ones in NV_RO. 4. Only then think about a planner layer.
## Skip for now
Dynamic code loading, Room migration, WorkManager planner. None is needed to make skills declared and checked.
