# Recess Android image

The Android 17 image used by Recess, a Google Play Games client for Linux: WayDroid-ATV's LineageOS 24.0 build
(`lineage_waydroid_x86_64`, GApps system image, mainline vendor image) with our forks in place of
their projects. Built on a self-hosted runner, published as GitHub releases, and served to
Waydroid through an OTA channel on GitHub Pages.

| File | What it does |
|---|---|
| `config.env` | branch, lunch target, image kinds, paths on the build machine |
| `manifests/90-recess.xml` | swaps WayDroid-ATV's projects for our forks |
| `scripts/sync.sh` | repo init/sync, WayDroid-ATV's manifests and patches, `pinned-manifest.xml` |
| `scripts/build.sh` | `m systemimage vendorimage` |
| `scripts/package.sh` | the two zips, `SHA256SUMS`, the pinned manifest, in `$DIST_DIR/<stamp>/` |
| `scripts/ota.py` | adds a release to the channel's JSON files |
| `.github/workflows/build.yml` | the CI job: started by hand, optionally publishes |
| `docs/runner-setup.md` | setting up the build machine |

## Forks

| Path | Fork | Branch | Based on |
|---|---|---|---|
| `hardware/waydroid` | `recess-games/android_hardware_waydroid` | `recess/lineage-23.0` | WayDroid-ATV `lineage-23.0` |

Everything else follows WayDroid-ATV's branch heads at sync time. A release's
`pinned-manifest.xml` records every project's exact revision.

## First-time setup

1. **Fork** `WayDroid-ATV/android_hardware_waydroid` into the `recess-games` organisation, and create the branch
   `recess/lineage-23.0` from `lineage-23.0`. Until it has our changes it builds the stock
   composer and task service, which is the first thing to check.
2. **Create this repo** as `recess-games/android-image` (public: Waydroid downloads the releases without signing in) and
   push it.
3. **Set up the build machine:** [docs/runner-setup.md](docs/runner-setup.md).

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
