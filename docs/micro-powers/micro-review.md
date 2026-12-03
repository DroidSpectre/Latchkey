---
name: micro-review
description: Single-agent code review and review reception. Use before declaring a task complete, before merging, or when receiving review feedback. No subagents: review your own diff and verify feedback before implementing it.
---

# Micro-Review

Source: compressed from the 8k-harness and Superpowers requesting/receiving
code review skills. Single agent, no subagents.

## Review your own diff

Before asking the user to review, inspect the full change:

```sh
git status
git diff --stat
git diff
```

If the project is not a git repository, list every changed file and compare it
with the task's stated scope.

Check:

- The change matches the requested behavior, not a nearby behavior.
- Every new branch has a test or a documented reason it cannot.
- Error paths, empty inputs, permissions, and partial failures are handled.
- No secrets, tokens, credentials, or personal data are added.
- No debug prints, temporary files, commented-out code, or unrelated changes.
- Names and interfaces fit the existing code.
- Documentation and version files are updated where required.
- The proving command was run fresh and its output matches the claim.

## Review severity

Classify findings before acting:

- BLOCKER: wrong behavior, security issue, data loss, or broken build/test.
- IMPORTANT: missing test, incomplete edge case, misleading interface, or
  maintainability defect that will cause rework.
- MINOR: style, naming, or optional cleanup.

Fix blockers and important issues before completing. Do not bury them in a
summary.

## Receiving review

When the user or an external reviewer sends feedback:

1. Read all of it without reacting.
2. Restate the technical requirement in your own words.
3. Verify it against the code and the actual behavior.
4. Evaluate whether it is correct for this codebase.
5. Ask about any unclear item before implementing anything.
6. Implement one item at a time, with a test or proof.

Do not say "You're absolutely right" or "Great point." Do not implement a
suggestion before understanding it. Push back with technical reasoning when the
review is wrong, and show the evidence.

If feedback items are related, do not partially implement the clear ones and
leave the unclear ones for later. Ask first.

## Review request format

If the user asks for a review, give them a compact package:

```
Scope: <files and behavior>
Intent: <one sentence>
Proving command: <command> -> <result>
Known risks: <one to three items>
Questions: <only real uncertainties>
```

Do not paste the whole session history. Give the reviewer what they need to
evaluate the change.
