# secrets/ — signing material (gitignored)

This directory holds the release-signing material and is **not committed**
except this README. Layout mirrors `~/projects/frontend/pocket_weibo/secrets/`:

```
keystore.properties     storeFile=pocketgallery.keystore  (relative to this dir)
                        storePassword=…
                        keyAlias=pocketgallery
                        keyPassword=…
pocketgallery.keystore  the keystore itself (generated 2026-11-14)
```

`app/build.gradle.kts` resolves `storeFile` relative to the properties file's
directory; `scripts/build-release.sh` refuses to produce a signed APK if these
are missing.

Lost keystore = no in-place upgrades on the phone. Back this directory up
outside git.
