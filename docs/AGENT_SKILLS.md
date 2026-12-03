# Agent skills: micro-powers v2, 8k-harness, and Superpowers

Status: evaluation for the `2.4.2+36` discovery/toolbox build. This note
records what was inspected, what was actually run, and what ships in LatchKey.

## Question

The 8k-harness distilled Superpowers into five small "micro-powers" for a
sub-1B model with an 8k context. LatchKey now targets cloud agents (OpenCode,
AnyClaw, and similar) and has no need for a local model runtime. The question
is what to bundle in `toolbox.zip`:

- the old five-file micro-powers;
- a modular, single-agent toolkit close to Superpowers coverage;
- the full Superpowers plugin; or
- the 8k harness loop and scripts.

User constraints: no subagents, no cloud service shipped by LatchKey, and the
8k context limit is no longer binding (API/context cost still matters).

## What each thing is

| Thing | Size | What it is |
|---|---:|---|
| Original micro-powers | 5,939 bytes (~1,455 tokens) | Five short instruction files: router, brainstorm, plan, execute, verify |
| Micro-powers v2 | 20,144 bytes (~5,039 tokens) | Core plus five optional modules; single-agent; no subagents |
| 8k harness scripts | 1,478 lines across shell/Python | `loop.sh`, `task-brief`, `task-done`, gate, condense, ledger, thermal |
| 8k design report | 17 pages / ~30 KB | Architecture and rationale; explicitly says the design is unvalidated |
| Superpowers skills | 138,578 chars in 14 `SKILL.md` files (~34.6k tokens); 491,516 chars across all files (~122.9k tokens) | Full methodology library with subagent dispatch, worktrees, review loops, and writing skills |

The original `42,531`-token figure in the previous version of this note was
wrong. The corrected measurements above are from the available plugin copy at
`/root/.codex/.tmp/plugins/plugins/superpowers`; the shared
`/sdcard/Download/superpowers-main` tree is currently an incomplete checkout
with no visible `SKILL.md` files.

## Micro-powers v2

The v2 suite is a deliberate single-agent adaptation, not a copy of
Superpowers:

| Part | Bytes | Tokens (ceil/4) | Purpose |
|---|---:|---:|---|
| `micro-powers/SKILL.md` (core) | 7,911 | ~1,978 | Router, brainstorm, plan, execute, verify |
| `micro-powers/modules/micro-debug/SKILL.md` | 2,938 | ~735 | Root-cause debugging; no guessing |
| `micro-powers/modules/micro-tdd/SKILL.md` | 2,269 | ~568 | Failing test first, minimal code, green |
| `micro-powers/modules/micro-review/SKILL.md` | 2,623 | ~656 | Self-review and review reception |
| `micro-powers/modules/micro-deliver/SKILL.md` | 1,998 | ~500 | Integrate, publish, or hand off |
| `micro-powers/modules/micro-skill/SKILL.md` | 2,405 | ~602 | Optional skill authoring; manual pressure tests |

Design choices:

- **No subagents.** `micro-review` is a self-review plus user review, not an
  independent fresh-context reviewer. `micro-skill` tests skills manually with
  pressure prompts instead of dispatching test agents.
- **No worktrees or orchestration.** One agent, one working tree, one task at a
  time.
- **Load on demand.** The core covers the normal path. A module is loaded only
  when its trigger applies, keeping the common prompt cost near 2k tokens.
- **Direct tasks are approval.** The router's one-question gate is only for
  ambiguous requests; a clear task assignment proceeds without a question.
- **No model runtime.** The skill is static Markdown; the agent provides the
  model and tools.

The suite ships inside `toolbox.zip` with `micro-powers.json`, which gives the
manifest generator each module's path, description, and token estimate.

## What was actually tested

1. The original micro-powers and v2 files were read directly and token counts
   were computed from the content with frontmatter stripped (`ceil(bytes/4)`).
2. The 8k harness unit tests were run:
   - `tests/test_gate.py` — pass.
   - `tests/test_pmi.py` — pass.
   - `tests/test_textrank.py` — pass.
   - `tests/stage1.py` through `stage4.py` — fail: they hardcode
     `/root/harness-8k/...` paths that do not exist in this environment.
3. The harness `progress.md` contains one completed task (micro-powers
   measurement). The design report's own status line says no component has
   been implemented or benchmarked; the later files do not change that for the
   end-to-end loop.
4. The original `docs/MICRO_POWERS.md` was copied into a temporary opencode
   skill directory and loaded with:
   `opencode run --pure --auto -m opencode/deepseek-v4.1-flash-free`.
   It returned `MICRO-FINAL LOADED` for the original five-part skill.
5. The v2 core was copied as `.opencode/skills/micro-powers/SKILL.md` and
   loaded the same way. It returned `CORE-LOADED micro-powers`.
6. The five v2 modules were copied as separate
   `.opencode/skills/<name>/SKILL.md` directories and loaded one at a time. All
   five returned `MODULE-LOADED <name>`: `micro-debug`, `micro-tdd`,
   `micro-review`, `micro-deliver`, `micro-skill`.
7. The generated `micro-powers.json` and `toolbox.zip` are checked by
   `tests/selftest.mjs`: exact file list, per-file `SHA256SUMS`, manifest
   version, and byte-for-byte canonical copies.

## What works, and what does not

**Works:**

- All six v2 skills are loadable as opencode skills with YAML frontmatter.
- The core is useful for multi-step work; `micro-debug` and `micro-tdd` cover
  the two highest-value loops; `micro-review` and `micro-deliver` close the
  task without inventing a subagent.
- `verify` is evidence-first: run the proving command, read the output, check
  the exit code, then claim success.
- The total suite is about 5k tokens, roughly one-seventh of the measured
  Superpowers `SKILL.md` corpus, and the core alone is about 2k.

**Does not work (or is not proven):**

- The full 8k harness is not a drop-in LatchKey asset. `loop.sh` expects a
  local OpenAI-compatible completion endpoint (`llama-server`), git, a
  workspace, and a model that emits one `TEST`/`CODE`/`DONE` block per call.
  LatchKey does not ship a model runtime or a git worktree.
- The harness tests that exercise the staged workflow are path-bound and fail.
  The unit tests that pass cover gate scoring, PMI, and TextRank, not the
  end-to-end loop.
- The design report itself labels the end-to-end capability claims
  unvalidated. Bundling it would add unproven control flow and Python/shell
  execution surface to an app whose discovery routes are deliberately static.
- The `router` rule "ask exactly one question and stop" is wrong for a direct
  task assignment. The v2 core states the direct-assignment exception
  explicitly.
- The v2 suite does not reproduce Superpowers' independent review, subagent
  dispatch, or worktree isolation. Those are deliberate omissions, not
  oversights.

## Superpowers comparison

Superpowers is a full methodology library, not a bootstrap payload:

- 34.6k tokens of `SKILL.md` prose across 14 files, before any task
  context; 122.9k tokens across all files.
- Subagent dispatch, git worktrees, review loops, and skill-authoring
  meta-skills. The user explicitly ruled out subagents.
- It is distributed for multiple harnesses and is not currently in this
  opencode's available skill list.

Shipping it inside the APK would add a large prose tax and a plugin-style
maintenance surface. The v2 suite keeps the useful single-agent workflows
(brainstorm, plan, execute, verify, debug, TDD, review, deliver) while omitting
the orchestration layer.

## Recommendation

1. **Ship micro-powers v2** as the only skill suite in `toolbox.zip`:
   `micro-powers/SKILL.md` plus five optional modules and
   `micro-powers.json`. It is static, has no runtime dependencies, and all six
   skills were verified loadable in opencode 1.19.0.
2. **Do not ship the 8k harness loop, scripts, or design report** in the APK.
   Keep them as research artifacts. They are unvalidated end to end, depend on
   a local model and git, and would make the discovery surface larger and less
   trustworthy.
3. **Do not ship Superpowers** in the APK. Keep the full library in the
   developer environment; the v2 suite is the supported bridge.
4. If the 8k harness is used later, run it outside LatchKey against a real
   `llama-server` and fix the stage tests to use relative paths before making
   any capability claim. The current useful, tested subset is the instruction
   layer.

## Maintenance note

The micro-powers source is pinned by content in `docs/MICRO_POWERS.md` and
`docs/micro-powers/*.md`. The discovery generator derives the toolbox copy and
token estimates from those files. If the source changes, regenerate
`assets/site/`, re-run the opencode load test, re-run `tests/selftest.mjs`, and
bump the LatchKey version. Do not silently change the served skill without
recording the change.
