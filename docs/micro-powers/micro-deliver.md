---
name: micro-deliver
description: Finish and deliver a single-agent change. Use when implementation is complete, tests pass, and you need to decide how to integrate, publish, or hand off the work.
---

# Micro-Deliver

Source: compressed from the 8k-harness and Superpowers worktree/finishing
skills. Single agent, no subagents.

## Step 1: Verify

Run the full project test suite, not only the new test. Read the full output and
exit code. If anything fails, stop and fix it; do not present delivery options.

Then run the task's proving command and check the artifact:

- expected files exist and are non-empty;
- hashes or signatures match where applicable;
- no secrets, debug files, or unrelated files are included;
- documentation and version references are consistent.

## Step 2: Detect the workspace

If the project uses git:

```sh
git status
git rev-parse --show-toplevel
git branch --show-current
git diff --stat
```

If it is not a git repository, skip worktree and merge steps. Present the
changed files and verification evidence instead.

## Step 3: Decide integration

Ask the user only when integration is genuinely their choice. Otherwise use the
project's established workflow.

For git work, the normal options are:

1. Merge back to the base branch locally.
2. Push and create a pull request.
3. Keep the branch as-is for later.

Do not merge, push, publish, tag, or delete a branch without explicit approval.

## Step 4: Clean up

- Remove temporary files and generated debris that are not part of the artifact.
- Keep the source archive, release archive, and checksums if this is a release.
- Confirm the final diff contains only intended changes.
- Re-run the fast verification after cleanup.

## Step 5: Report

Give the user:

```
What changed: ...
Verification: <command> -> <result>
Artifact: <path or URL> (size/hash if relevant)
Integration: <chosen option or none>
Residual risk: ...
```

No completion claim without fresh evidence. "Should work" is not delivery.
