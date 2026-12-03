---
name: micro-powers
description: Compact single-agent workflow toolkit distilled from Superpowers. Use for multi-step feature, bug, review, or delivery work. Core covers router, brainstorm, plan, execute, verify; load add-on modules for debugging, TDD, review, delivery, or skill authoring. No subagents.
---

# Micro-Powers

Source: the 8k-harness micro-powers and obra/superpowers, condensed for a
single agent. This file is the core. Add-on modules live beside it in the
toolbox:

| Module | Path | Use when |
|---|---|---|
| `micro-powers` | `SKILL.md` | Any multi-step task |
| `micro-debug` | `modules/micro-debug/SKILL.md` | Bug, test failure, build failure, unexpected behavior |
| `micro-tdd` | `modules/micro-tdd/SKILL.md` | Implementing any feature, fix, or refactor |
| `micro-review` | `modules/micro-review/SKILL.md` | Before completion, merge, or after review feedback |
| `micro-deliver` | `modules/micro-deliver/SKILL.md` | Tests pass and work needs integrating or handing off |
| `micro-skill` | `modules/micro-skill/SKILL.md` | Writing or editing reusable agent instructions |

Load a module only when its trigger applies. Do not load the whole toolbox for
a one-line task. A direct task assignment is approval to act; the router's
question gate is for ambiguous requests, not for clear instructions.

LatchKey hosts the toolbox at `http://127.0.0.1:39401/toolbox.zip`; the human
and agent guides are at `/`, `/?format=md`, and `/?format=json`.

## Router

Ask exactly one question, then stop, only when the request is genuinely
ambiguous.

1. Read the request. Identify the single most uncertain fact: what the user
   wants built, fixed, or found out.
2. If the request already states the deliverable, skip the question and proceed.
3. Otherwise ask ONE question about that fact. Short. No preamble, no options
   list, no second question.
4. Wait. Do not explore files, run commands, or invoke other skills while the
   question is open.
5. On reply: state the agreed direction in one sentence and name the next
   module (`brainstorm` for new work, `execute` for an existing plan,
   `micro-debug` for a failure, `micro-review` before completion).
6. If the reply is still unclear, ask one more question. Never ask a third;
   state your best reading and ask for yes or no.
7. Research decision: if the task needs facts outside this repo, say
   "research needed: <keywords>" before proceeding. Otherwise say
   "no research needed".

Rules: no code before agreement. No plan before agreement. No research before
agreement. One question per turn. Silence after asking is correct behavior.

## Brainstorm

Turn an idea into an approved design. Produce no product code until the gate
passes.

1. Classify out loud, one sentence: SPIKE (feasibility question, answer is the
   output, anything built is throwaway), BOUNDED (small change to code that
   already exists here; no existing flow means not bounded), or ARCHITECTURAL
   (new system or cross-cutting change). The user may override the
   classification.
2. SPIKE: state the question and the cheapest probe in 2-3 sentences. Get a
   nod. Report findings as a recommendation.
3. BOUNDED: ask only the questions that change the design. Present a short
   design in chat (sentences, not a file). Stop. Wait for yes.
4. ARCHITECTURAL: ask only the questions that change the design. Write the spec
   as a file: goal, constraints, named components, interfaces, what is
   explicitly out of scope. Present it in sections short enough to read. Wait
   for approval of the spec, then write the plan, then wait for approval of the
   plan and the execution choice. Conversational approval permits the next
   artifact only, never the work after it.
5. Preserve the agreed intent in the artifact. Check every proposed feature
   against it. Separate what the user said from what you assumed; label
   assumptions.

Hard gate: no product code, scaffolding, dependency installs, or plan execution
before the path's approval exists. Read-only exploration is always allowed. One
approval covers one stage only.

## Plan

Write a plan a stranger can execute without asking you anything. If the work is
architectural or spans multiple sessions, save it as a file; for a bounded task,
a short plan in chat is enough.

Header for a saved plan:

```
# [Feature] Plan
Goal: one sentence. Architecture: two sentences. Stack: key tech only.
Spec: path to the design doc this plan implements.
```

1. List every file to create or modify, with one line each saying what it owns.
   One responsibility per file. Follow existing repo patterns; never
   restructure unilaterally.
2. Decompose into tasks. One task = one coherent change + one test cycle + one
   commit. Fold setup and scaffolding into the task that needs it. Split only
   where a reviewer could reject one part and keep the other.
3. Write each task as ordered steps, one action each: write the failing test;
   run it and watch it fail; write minimal code; run tests and watch them pass;
   commit. Name exact files, names, signatures, and the command that proves
   each step.
4. Copy project-wide constraints verbatim from the spec (versions, naming,
   platform limits). Every task inherits them implicitly.
5. End the plan with the five most likely untested failure modes, one line
   each. These are the review focus.

No task without its proving command. No proving command without the exact
expected output. YAGNI: plan only what the spec requires. No subagents; the
plan is executed in this session.

## Execute

Execute the plan yourself, one task at a time. The plan already did the
thinking. Your job is transcription plus proof.

1. Work the current task's steps in order. No skipping, no reordering, no
   merging tasks.
2. Use `micro-tdd` for every implementation task: failing test first, run it
   and watch it fail, minimal code, full suite green, commit. Code written
   before its test is deleted, not adapted.
3. When something fails, stop and load `micro-debug`. Reproduce, read the
   whole trace, form one hypothesis, fix, re-run. A second failed fix means
   re-read the evidence, not a third guess.
4. Rulings, not stalls: conflicts and ambiguities you decide. The spec binds,
   the plan argues, your judgment settles. Record each as
   `Ruling: <decision> — <why> — <cost if wrong>` in the ledger and keep going.
   Stop only for: irreversible or destructive operations, security-sensitive
   actions, side effects outside this branch that convention says need asking
   (merge, push to shared, publish), or a plan so broken every path is a guess.
5. Finish each task with `micro-powers` verify: the task's proving command, run
   fresh, output read, exit code checked. Record the ledger line only on pass.
   A failing command records nothing.
6. Before declaring the whole task complete, load `micro-review`. Before
   integrating or publishing, load `micro-deliver`.
7. Then the next task. No progress summaries, no asking to continue.

The ledger is your memory. If it is not written down, it did not happen.

## Verify

No completion claim without fresh verification evidence.

Before claiming any status, satisfaction, or correctness:

1. Identify: what command proves this claim?
2. Run: execute the full command, fresh, now.
3. Read: full output, exit code, failure count.
4. Verify: output confirms the claim, or state the actual status.
5. Only then: make the claim, with the evidence attached.

Skip a step and the claim is false. "Should pass" is not passing. Confidence is
not evidence. Partial checks prove nothing.

## Module loading

- Failure or unexpected behavior: `micro-debug`.
- Before writing implementation code: `micro-tdd`.
- Before completion or after review feedback: `micro-review`.
- Tests pass and work needs integration: `micro-deliver`.
- Writing a reusable skill: `micro-skill`.
- Everything else: stay in this core file.
