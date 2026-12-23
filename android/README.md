# SpotSight for Android

## How it keeps up

- The **finder** looks at every other camera frame, about 15 a second. Things are followed from frame to
  frame, so a box doesn't flicker when one frame misses it. On Auto, a phone that can't manage the standard
  finder moves to the light one.
- The **specialists** run on a thread of their own, on half the cores, one thing at a time: new things first,
  and the biggest of those. Their answers are averaged over several looks, and a thing whose name has settled
  is only looked at again every few seconds. A specialist that isn't ticked never runs on the live picture.
- Tapping something asks whichever models could help with that one thing, ticked or not. Number plates are the
  exception: they're never read unless they're ticked.
- With nothing in view for a few seconds, or when the phone gets hot, it looks less often.
- The **speed test** (offered at first launch) tries each model on this phone's processors, checks the answers
  are still right, and keeps the fastest.

## Tests

- `core/src/test`: the menus and ticks, following things, naming, and the real models on the test pictures.
- `app/src/androidTest`: on an emulator in CI: every model on the device, each screen, a photo through to being
  kept, and that no plate is read unless plates are ticked. Screenshots are saved.

CI (`.github/workflows/android.yml`) runs both on every push to `main` or `next`. From `main` it also publishes
the arm64 app as a GitHub release. The last run's logs, results and screenshots are on the
[`android-ci`](https://github.com/N-Dev/SpotSight/tree/android-ci) branch.

## Signing key

Android only installs an update over an app signed with the same key. Every build is signed with
`keystore/spotsight.jks` (password `spotsight-sideload`), which is in this public repository so that CI can use
it. That means **anyone could sign an app that installs over SpotSight** on a phone that has it, so only install
SpotSight from this repository's releases.

To use a private key instead, make one and put it in the repository's secrets; the workflow then uses it:

```
keytool -genkeypair -keystore private.jks -alias spotsight -keyalg RSA -keysize 3072 -validity 36500
base64 -w0 private.jks     # -> secret SPOTSIGHT_KEYSTORE_BASE64
```

with `SPOTSIGHT_KEYSTORE_PASSWORD` (and `SPOTSIGHT_KEY_ALIAS`, `SPOTSIGHT_KEY_PASSWORD` if they differ). Phones that
already have SpotSight must uninstall it once after the change, which deletes what they've kept.
