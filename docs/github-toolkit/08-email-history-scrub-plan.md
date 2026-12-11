# Email history scrub plan — per-repo (documented, NOT executed)

> Dec 2026 audit: `Droid_Spectre@proton.me` appears as author/committer email
> in old Termux-era commits (web-upload identity, pre-noreply). Current trees
> are clean everywhere except SpectreGen transcripts (already scrubbed,
> pushed `5a5cb6b`). This plan covers the *commit-history* residue only.
> **Nothing here executes without its own Gate 4 APPROVE per repo.**

## Affected repos (verified by full clone + `git log --all`)

| Repo | Proton-identity commits | Format | Notes |
|---|---|---|---|
| `aetherix` | 7 | author=committer=proton | all commits web-upload era |
| `Aetherix-HF` | 7 | 3× author=proton/committer=noreply@github.com, 4× both=proton | has signed-tagged releases `v0.3.x` — tags peel to old SHAs |
| `Tav-search` | 7 | 5× both, 2× author | — |
| `Perplexitor` | 5 | mixed | Release `v0.1-alpha` exists |
| `my_speed_x` | 5 | mixed | prerelease `v06-alpha` exists |
| `Latchkey` | 4 | author=proton, committer=noreply@github.com | **many signed-annotated tags + Releases** — highest churn |
| `PerGen` | 4 | mixed | — |
| `Aetherix-Datasets` | 3 | mixed | — |
| `Aetherix-LatchKey` | 2 | mixed | redirect repo (points at Latchkey) |
| `My_Termux_Projects` | 2 | mixed | — |
| `My_Clock_2` | 1 | mixed | initial commit |
| `profiler` | 1 | mixed | initial commit |
| `tav-v3` | 1 | mixed | initial commit |
| `ts1` | 1 | mixed | initial commit |

Clean (commit metadata): `BionicShell`, `Sojourner`, `Aetherix-Hello`,
`SpectreGen` (metadata clean; dataset bytes scrubbed Dec 2026).

## Per-repo procedure (when approved)

Follow `github-guardrails` Gates 1–6 exactly. Sketch per repo:

1. **Gate 0/1:** fresh fetch; record `origin/main` SHA; confirm no remote-only
   commits; note current tags/Releases that peel to rewritten SHAs.
2. **Backup:** `git clone --mirror <url> /tmp/<repo>-pre-scrub.git`; record it
   in the Gate 4 block.
3. **Rewrite (fresh clone only):**
   `git filter-repo --email-callback` mapping
   `Droid_Spectre@proton.me → DroidSpectre@users.noreply.github.com`
   (author + committer). Preserve names; relay domain only.
4. **Verify:** `git log --all --format='%ae|%ce' | sort -u` shows relay-only;
   tree diff vs pre-rewrite tip is empty (`git diff <old-tip>..<new-tip>` —
   trees must be identical, only metadata changed).
5. **Gate 4 plan** naming: every tag that moves (tag OID changes even when
   target tree identical — re-create annotated tags at new SHAs, re-sign
   SSH), every Release whose assets were built from old SHAs (APKs usually
   unaffected — bytes identical; Release *notes* SHA references may stale).
6. **Push shape:** `--force-with-lease` (never bare `-f`); tags pushed
   explicitly; then Gate 6 `ls-remote` verification.
7. **Post-push:** old commits remain reachable by SHA/forks until GitHub
   purges (sensitive-data path only) — disclose in the plan. Update
   `allowed_signers`/verifier baselines if tag OIDs are pinned anywhere.

## Risk tiers (recommended order if pursued)

- **Tier A — low churn:** `profiler`, `tav-v3`, `ts1`, `My_Clock_2`,
  `aetherix` (no/minimal Release linkage; small histories).
- **Tier B — medium:** `Tav-search`, `PerGen`, `Aetherix-Datasets`,
  `My_Termux_Projects`, `Aetherix-LatchKey` (redirect repo — cheap, but
  verify the redirect target still resolves).
- **Tier C — high churn (defer):** `Latchkey`, `Aetherix-HF`, `Perplexitor`,
  `my_speed_x` — signed tags + public Releases. Rewrite invalidates tag
  OIDs and signed-tag history; requires re-tag + re-sign + Release-note
  audit per tag. Marginal privacy gain vs churn is lowest here because
  these are also the most-forked/cloned (old SHAs persist regardless).

## Honest limitations

- Rewrite does **not** erase the address from the internet: forks, clones,
  mirrors, and GitHub's own SHA-addressable object store retain it until
  purge. It stops *new* scrapers reading `main` history.
- The address is already known to at least one marketer (Agensi outreach,
  Dec 8 2026). For a Proton address, spam risk is absorbed by aliases/
  filters; rotation to a fresh alias is the alternative to rewriting.
- Decision default: **accept-and-monitor** unless the address's association
  with the Aetherix brand becomes a problem. This document exists so the
  procedure is ready, not so it must run.
