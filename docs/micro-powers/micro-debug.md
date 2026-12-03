---
name: micro-debug
description: Systematic single-agent debugging. Use for any bug, failing test, build failure, or unexpected behavior before proposing a fix. Root cause first, then one minimal fix, then proof.
---

# Micro-Debug

Source: compressed from the 8k-harness and Superpowers systematic-debugging
skill. Single agent, no subagents.

## Iron law

No fix without a root cause. A symptom patch is not a fix.

If you have not reproduced the failure and identified why it happens, you may
not edit production code.

## Phase 1: Investigate

Do all of this before proposing a change.

1. Read the complete error, stack trace, exit code, and surrounding log. Do not
   skip warnings or earlier errors.
2. Reproduce reliably. Record the exact command, input, and environment. If it
   is intermittent, gather more evidence; do not guess.
3. Check what changed: recent edits, dependencies, config, device state, data,
   timeouts. Compare a working case with the failing case.
4. In a multi-component system, instrument each boundary: input, output, state,
   error. Find which component first produces the wrong value.
5. State the failure in one sentence: "X happens when Y, because Z changes
   before W."

If the failure is a race or timing issue, replace fixed sleeps with
condition-based waiting: poll the actual predicate with a timeout and a clear
failure message. Never make a test pass by sleeping longer.

## Phase 2: Hypothesize

Write exactly one hypothesis:

- Cause: what is wrong.
- Evidence: what observation supports it.
- Test: the smallest command or check that would prove it false.

Run that test. If the hypothesis is false, return to Phase 1 with the new
evidence. Do not stack a second guess on the first.

## Phase 3: Fix minimally

Change the smallest thing that addresses the root cause. Do not refactor
unrelated code, add speculative fallbacks, or hide the error. If the fix needs
a guard, put it at the boundary that owns the invalid state.

For a bug fix, add a regression test that fails on the old code and passes on
the new code. If the project has no test harness, record the exact command and
before/after output.

## Phase 4: Verify

1. Original symptom: run the original failing command; it must pass.
2. Regression: run the new test and watch it pass.
3. Full suite: run the project's full test command.
4. Adjacent behavior: check the nearest callers and the error path.
5. Report: root cause, evidence, fix, and fresh command output.

## Stop rules

- Two failed fixes means stop and re-read the evidence. A third guess is
  thrashing.
- Do not suppress an error to make output clean.
- Do not change a test to match broken behavior unless the test is proven wrong.
- If the bug is security-sensitive, stop and report it instead of exploiting it.

## Output

Keep the final report short:

```
Root cause: ...
Evidence: ...
Fix: ...
Verification: <command> -> <result>
Residual risk: ...
```
