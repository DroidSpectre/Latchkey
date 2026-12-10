# 03 — SSH keys: generate (agent), register (you), verify (both)

SSH is the recommended push channel: no expiring token, works headless,
and the private key never leaves the agent host.

## Step 1 — Agent generates (you watch)

Standard per-host key (one per agent machine/user, named by purpose so
you can revoke precisely):

```bash
ssh-keygen -t ed25519 -f ~/.ssh/id_ed25519_github \
  -C "opencode-$(hostname)@<your-github-user>" -N ""   # passphrase optional; add one for shared hosts
chmod 600 ~/.ssh/id_ed25519_github
chmod 644 ~/.ssh/id_ed25519_github.pub
ls -l ~/.ssh/
ssh-keygen -lf ~/.ssh/id_ed25519_github.pub             # fingerprint, e.g. SHA256:...
cat ~/.ssh/id_ed25519_github.pub                        # THE LINE YOU REGISTER
```

Rules:

- **Ed25519** (modern, compact). RSA-4096 only for legacy compatibility.
- Dedicated filename (`id_ed25519_github`) so `~/.ssh/config` can pin it
  with `IdentitiesOnly yes` and multiple agent hosts stay distinguishable.
- Empty passphrase is acceptable *only* on a single-user agent host you
  trust; otherwise set one and run `ssh-add`. **Never** paste the
  passphrase or private key into chat.

## Step 2 — You register the public key

1. Copy the **entire** `.pub` line (`ssh-ed25519 AAAA… comment`).
2. On github.com: avatar → **Settings → SSH and GPG keys → New SSH key**.
3. Title: something recognizable, e.g. `opencode-latchkey@<host>`.
   Key type: **Authentication key**. Paste → **Add SSH key** → confirm.
4. (Optional, belt-and-braces) Also add the same key as a *signing* key
   if you want commit/tag verification — GitHub treats auth/signing as
   separate entries; uploading twice is normal.

You have now authorized that one host to act as you over SSH. Anyone
with the private key file has the same power — protect the host.

## Step 3 — Verify (agent proves, you confirm fingerprint)

```bash
# ~/.ssh/config (agent writes; you skim it)
cat > ~/.ssh/config <<'EOF'
Host github.com
  HostName github.com
  User git
  IdentityFile ~/.ssh/id_ed25519_github
  IdentitiesOnly yes
  StrictHostKeyChecking accept-new
EOF
chmod 600 ~/.ssh/config

ssh -G github.com | grep -E '^(hostname|user|identityfile)'
ssh -T git@github.com
# Expect: Hi <your-user>! You've successfully authenticated, but GitHub
# does not provide shell access.   (exit code 1 here is NORMAL)
git ls-remote git@github.com:<owner>/<repo>.git HEAD
```

Compare the SHA256 fingerprint from `ssh-keygen -lf` with what GitHub
shows for the key. Mismatch = wrong key registered; stop and fix.

## Step 4 — Use SSH remotes (not HTTPS-with-password)

```bash
git remote add origin git@github.com:<owner>/<repo>.git
# or migrate an HTTPS remote:
git remote set-url origin git@github.com:<owner>/<repo>.git
git fetch origin && git push origin main
```

Remove legacy HTTPS rewrites that would silently downgrade SSH:

```bash
git config --global --unset url."https://github.com/".insteadOf 2>/dev/null || true
git config --global --list | grep -i insteadof || echo "no rewrites"
```

## Rotation & revocation

- **Suspect host/key:** GitHub → Settings → SSH keys → Remove. Then
  generate a fresh keypair on the host and re-register. Revoking on
  GitHub takes effect immediately, even if the private key survives.
- **Routine rotation:** generate new key, register, verify, remove old.
- **Host decommissioned:** remove its key entry the same day.
- Never reuse one private key across unrelated machines/users.
