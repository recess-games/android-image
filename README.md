# Recess Android image

The Android 17 image used by Recess, a Google Play Games client for Linux: WayDroid-ATV's LineageOS 24.0 build
(`lineage_waydroid_x86_64`, GApps system image, mainline vendor image) with our forks in place of
their projects. Built on a self-hosted runner, published as GitHub releases, and served to
Waydroid through an OTA channel on GitHub Pages.

| File | What it does |
|---|---|
| `config.env` | branch, lunch target, image kinds, paths on the build machine |
| `manifests/90-recess.xml` | swaps WayDroid-ATV's projects for our forks |
| `patches/` | our patches, laid out like WayDroid-ATV's patch folder: one at the same path replaces theirs, a new one is added |
| `vendor/recess/` | what Recess adds to Android: see below |
| `scripts/sync.sh` | repo init/sync, WayDroid-ATV's manifests, our patches then theirs, `pinned-manifest.xml` |
| `scripts/container-setup.sh` | installs the build's packages in a Debian 13 container |
| `scripts/mesa-tools.sh` | builds the two host tools Mesa needs; run by `build.sh` |
| `scripts/make-keys.sh` | makes the image's signing keys, once |
| `scripts/build.sh` | `m systemimage vendorimage` |
| `scripts/package.sh` | the two zips, `SHA256SUMS`, the pinned manifest, in `$DIST_DIR/<stamp>/` |
| `scripts/mesa-source.sh` | sets Mesa's version and compiler; run by `sync.sh` and `mesa.sh` |
| `scripts/mesa.sh` | builds only Mesa, for `dev.sh mesa` |
| `scripts/dev.sh` | tries a change on this PC without building an image |
| `scripts/ota.py` | adds a release to the channel's JSON files |
| `.github/workflows/build.yml` | the CI job: started by hand, optionally publishes |
| `docs/runner-setup.md` | setting up the build machine |

## Forks

| Path | Fork | Branch | Based on |
|---|---|---|---|
| `hardware/waydroid` | `recess-games/android_hardware_waydroid` | `recess/lineage-23.0` | WayDroid-ATV `lineage-23.0` |

Mesa is WayDroid-ATV's branch taken to a newer release, and compiled with an older Clang than the
rest: with the tree's own, it hangs some AMD GPUs. `config.env` sets both and says why.

Everything else follows WayDroid-ATV's branch heads at sync time. A release's
`pinned-manifest.xml` records every project's exact revision.

## What Recess adds

`vendor/recess/recess.mk` lists it, and a one-line patch makes the device inherit it:

- `recess-standin`, the system_server stand-in for the official framework's services
  (`standin/`), and the config value that starts it (`overlay/`). It also answers Recess on the
  host, over TCP port 50052 (`HostLink.java`), so Recess needs no adb;
- the default settings: setup complete, the screen never sleeps (`overlay/`);
- `RecessPermissions`, the Battlestar permissions (`permissions/`); it also keeps both setup
  wizards out of the image;
- the boot script, permission and sysconfig files (`etc/`);
- the properties for PCS, adb and the game windows;
- `ro.recess.image`, the version Recess checks.

Google's PCS APK and its two jars aren't here: `recess android setup` downloads them from Google
and puts them, with the user's adb key if there is one, in Waydroid's overlay folder.

## Trying a change without an image

`scripts/dev.sh`, on the PC that runs Waydroid, replaces single files of the installed image
through Waydroid's overlay folder. `dev.sh standin` compiles the stand-in there in seconds;
`dev.sh mesa` installs a Mesa built alone, with `scripts/mesa.sh [BRANCH]` on the build machine;
`dev.sh push FILE PATH` installs any other file. Restart the session to see the change, and
`dev.sh clear` before installing a new image: replaced files stay on top of any image. What it
needs is at the top of the script.

## Signing keys

`scripts/make-keys.sh` makes them in `$KEYS_DIR` (`~/.android-certs`) on the build machine.
**Back that folder up** somewhere private: an image signed with other keys can't use existing
Android data. `build.sh` refuses to build without them unless `ALLOW_TEST_KEYS=1` is set.

## First-time setup

1. **Fork** `WayDroid-ATV/android_hardware_waydroid` into the `recess-games` organisation, and create the branch
   `recess/lineage-23.0` from `lineage-23.0`. Until it has our changes it builds the stock
   composer and task service, which is the first thing to check.
2. **Create this repo** as `recess-games/android-image` (public: Waydroid downloads the releases without signing in) and
   push it.
3. **Set up the build machine:** [docs/runner-setup.md](docs/runner-setup.md).
4. **Make the signing keys** on it: `scripts/make-keys.sh`.

## Building

**Actions → Build image → Run workflow.** Leave *publish* off to only build: the zips stay on the
build machine in `$DIST_DIR/latest/`. With *publish* on, the job also creates the release
`lineage-24.0-<date>-<time>` and adds it to the OTA channel, which Waydroid installs on its
next start.

## Using the channel

```sh
sudo waydroid init -f \
    -c https://recess-games.github.io/android-image/system \
    -v https://recess-games.github.io/android-image/vendor \
    -s GAPPS
```

## Testing a build by hand

Without publishing: copy the zips from the build machine, then

```sh
sudo waydroid session stop
sudo mkdir -p /etc/waydroid-extra/images
sudo unzip -o lineage-24.0-*-system.zip -d /etc/waydroid-extra/images
sudo unzip -o lineage-24.0-*-vendor.zip -d /etc/waydroid-extra/images
sudo waydroid init -f
```

Remove `/etc/waydroid-extra/images` afterwards: while it exists, Waydroid ignores its OTA channel.

## Licence

What's in this repository is under the [Apache License 2.0](LICENSE), like most of Android. Each
file in `patches/` follows the licence of the project it patches. The built images also contain
other projects' code and Google's apps, under their own licences.
