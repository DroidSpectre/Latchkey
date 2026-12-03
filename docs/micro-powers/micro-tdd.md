---
name: micro-tdd
description: Test-driven development for a single agent. Use before implementing any feature, bug fix, refactor, or behavior change. Failing test first, minimal code, refactor only while green.
---

# Micro-TDD

Source: compressed from the 8k-harness and Superpowers TDD skill. Single agent,
no subagents.

## Iron law

No production code without a failing test first.

If you wrote code before the test, delete it and start again. Do not keep it as
a reference and do not adapt it while writing the test. Implement fresh from the
test.

## Red-green-refactor

1. RED: write one test for one behavior.
2. Run it. Watch it fail for the expected reason, not a typo or import error.
3. GREEN: write the minimum code that makes it pass.
4. Run the test and the full suite. All must pass.
5. REFACTOR: remove duplication and improve names only while the suite is green.
6. Next behavior.

If the test passes before the implementation, the test is wrong or the behavior
already exists. Stop and fix the test.

## Test quality

A good test is:

- about one behavior, described by its name;
- deterministic, with no real clock, network, or ordering dependence;
- independent of other tests;
- fast enough to run constantly;
- testing the public behavior, not private implementation details;
- failing with a useful message.

Prefer a real object or a small fake over a mock. Mock only a boundary you do not
control, and assert the interaction only when the interaction is the contract.

Do not write tests that simply restate the implementation. A test should fail if
the behavior breaks.

## Bug fixes

Reproduce the bug with a failing test before fixing it. The test must fail on the
current code and pass after the fix. This is the regression proof.

## Refactoring

Refactor only from green. Keep behavior unchanged, run the suite after each small
step, and do not mix refactoring with new behavior in one step.

## Exceptions

Ask the user before skipping TDD for throwaway prototypes, generated code, or
configuration-only changes. "Just this once" is not a reason.

## Output

For each cycle, be able to state:

```
Behavior: ...
Failing test: <name> -> failed because ...
Minimal change: ...
Green: <command> -> pass
Refactor: <command> -> pass
```
