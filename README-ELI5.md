# LatchKey — in plain words

**A safe door between your AI assistant and your phone's files.**

## The problem (in one breath)

Your AI assistant lives in a little sandbox on your phone. It can
talk, think, and write notes — but it can't see most of your photos,
documents, and downloads. That's *by design*: the sandbox keeps your
stuff private. But it also means your assistant can't actually help
you find, read, or organize your own files.

## What LatchKey does

LatchKey is a small app you install on your phone. When you start it,
it opens a **locked door** between your assistant and your files:

- **Your assistant knocks correctly.** It carries a special key that
  only works after *you* approve it in the app. No approval, no entry.
- **Everything through the door is sealed.** Files travel in locked
  packets only your assistant and your phone can open — not readable
  by anything snooping in between.
- **You stay in charge.** You can kick any assistant out at any time
  (revoke its key), and it immediately stops working.

That's it. No rooting your phone. No computer needed. Nothing is
sent to the internet unless you explicitly turn on the optional
Wi-Fi or Bluetooth features.

## Setting it up (about two minutes)

1. **Install** the app (download link in the Releases tab).
2. **Grant** it permission to see your files, then tap **Start server**.
3. **Pair your assistant:** tap **Pair assistant** in the app. It
   copies a one-time link (good for 2 minutes). Your assistant uses
   that link once to get its own key.
4. Done. Your assistant can now list, read, search, and organize
   your files — and you can watch (or stop) everything it does in
   the app's activity log.

After that first pairing, you're set for the day: a fresh key is
made automatically each morning, so closing and reopening your
assistant never needs re-pairing. If the day ever ends, it just
makes a new one on its own.

## Good to know

- **Your files never leave your phone** unless you turn on Wi-Fi or
  Bluetooth sharing yourself (both off by default).
- **The starter kit is public; the toolbox is not.** Anyone can
  download the small "how to connect" kit — that's the point. The
  bigger tool collection only opens after you've paired.
- **Health check:** the app has a built-in diagnostic. Green = all
  good. Yellow usually just means an optional feature (like
  Bluetooth sharing) is off.

## Downloads & safety

Every release includes a checksum file so you can verify your
download wasn't tampered with, plus the full source code. LatchKey
is free and open-source (Apache-2.0) — you may use, modify, and
share it, including commercially, with attribution.

**Made by:** Droid Spectre (Aetherix) — with AI assistance from
OpenCode/Muse Spark, reviewed and directed by a human.
Knowledge from the Aether.
