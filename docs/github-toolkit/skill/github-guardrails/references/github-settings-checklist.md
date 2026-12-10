# GitHub Settings Checklist (human-operated; agent verifies, never assumes)

Repo: Settings → Branches / Rulesets / Security. Do these in the browser; the agent
only reads results back (`gh api`, `git ls-remote`) and reports.

## Branch protection (classic) or ruleset targeting `main`

- [ ] Require a pull request before merging (recommended for shared repos)
- [ ] Require status checks before merging — name the exact check(s); checks must pass
- [ ] Require branches to be up to date before merging (strict) if checks are required
- [ ] **Block force pushes** (default ON in rulesets; classic: leave *Allow force pushes* OFF)
- [ ] Block deletions; require linear history if the project wants it
- [ ] Temporarily allow force-push **only** for an approved stale-repo replace (Gate 4),
      then re-enable. Note the toggle time window in the approval record.

## Push protection & secret scanning

- [ ] Settings → Code security → Secret scanning: ON; **Push protection: ON**
      (repo-level requires GitHub Secret Protection; user-level push protection for
      public repos is default-on but does not alert on bypass — enable repo-level too)
- [ ] Ruleset option *Require secret scanning alerts are resolved* (public preview)
      where available — blocks merge while head-commit alerts are open
- [ ] `.gitignore` committed covering keystores, credentials, `.env*`, signing keys

## Repository basics after a replace

- [ ] Default branch = intended branch (Settings → Branches → Default branch)
- [ ] Stale duplicate branches deleted (`git push origin :<stale>` only with Gate 4)
- [ ] Description/topics updated; README points at the current Release
- [ ] Releases: created from the approved tag; assets checksum-verified before upload

## What the agent may do vs must ask

| Action | Agent may | Needs human in UI |
|---|---|---|
| Read protection/ruleset state (`gh api repos/.../branches/...`) | yes | — |
| Toggle protection, allow force-push, change default branch | no (report only) | **yes** |
| Enable push protection | no | **yes** |
| Create/edit Releases via `gh release` (authed) | yes, after Gate 4 + checksum proof | approves Gate 4 |
