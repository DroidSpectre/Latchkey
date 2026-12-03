---
name: micro-skill
description: Optional guide for writing or editing an agent skill. Use when creating reusable process documentation, not for normal feature work. Single agent: test the skill manually with pressure prompts; do not require subagents.
---

# Micro-Skill

Source: compressed from the 8k-harness and Superpowers writing-skills skill.
Single agent, no subagents required.

## When to write a skill

Create one when a technique is reusable across projects and not obvious from
the code or existing docs. Do not create one for a one-off fix, a standard
practice already well documented, or project-specific conventions that belong
in the project instructions file.

## Treat it like TDD

1. Write a realistic prompt that a fresh agent could fail.
2. Run it without the skill and record the failure.
3. Write the smallest skill that addresses that failure.
4. Re-run the prompt with the skill; the behavior must change.
5. Refactor loopholes, then re-test.

If you did not observe a baseline failure, you do not know whether the skill
teaches the right thing.

## Structure

Use YAML frontmatter that a runtime can discover:

```yaml
---
name: short-name
description: When to use this skill and what it does, in one or two lines.
---
```

Then include:

- the core rule or iron law;
- when to use and when not to use;
- a short procedure;
- one concrete example or command shape;
- red flags or rationalizations to reject;
- an output or verification format.

Keep it imperative and testable. Delete narrative history and duplicated
background. A skill is a reference, not a story.

## Pressure testing without subagents

Use a fresh agent session, a clean temporary project, and a prompt that creates
temptation to skip the rule (time pressure, "simple" task, prior failed fix).
Run the same prompt with and without the skill. Compare behavior, not just
whether the agent says it read the file.

If you cannot run a fresh session, use a manual checklist and state the
limitation. Do not claim behavioral validation you did not perform.

## Packaging

- Put each skill in its own directory as `SKILL.md`.
- Keep names and descriptions stable; they are the discovery surface.
- Do not include secrets, private paths, or tokens.
- Version the skill when its rules change.
- Keep it small enough to load on demand; split unrelated procedures into
  separate modules rather than one large file.
