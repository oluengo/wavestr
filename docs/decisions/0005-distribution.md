# 0005 · Distribution: GitHub Releases, Obtainium and Zapstore

*Status: accepted · 27 Oct 2026*

## Decision

Signed APK published on GitHub Releases when tagging `v*`. Obtainium and Zapstore pick it up from there. No Google Play or F-Droid for now.

No separate test channel. Until 28 Dec 2026 there was one, as in Usus: a `beta` branch with its own app and pre-release. It was retired that day, as in Usus and Tansu; everything goes through `main`.

## Reason

- Same approach as Usus.
- Zapstore suits a Nostr app.
- Android Auto works outside Play by turning on "Unknown sources" in its developer settings (a one-time step; explained in the app).

## What would change it

If frictionless Android Auto becomes important, Play is the way.
