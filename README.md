# Recess Android image

The Android 17 image for [Recess](https://github.com/recess-games/recess), which plays Android
games from Google Play on Linux. It's [WayDroid-ATV](https://github.com/WayDroid-ATV)'s
LineageOS 24.0 for Waydroid, with the changes Recess needs.

## Use it

```sh
waydroid session stop
sudo waydroid init -f -s GAPPS \
    -c https://recess-games.github.io/android-image/system \
    -v https://recess-games.github.io/android-image/vendor
```

Then set up Recess, as its README explains. Android data made with another image won't work with
this one. `sudo waydroid upgrade` gets later releases.

## What's different

- **Recess's service** (`vendor/recess/standin/`) runs inside Android's system server. It provides
  the system services that Google's Play Client Service expects, and tells Recess which games are
  installed and running.
- **Game windows:** our
  [fork of Waydroid's composer](https://github.com/recess-games/android_hardware_waydroid) opens
  one window per game, fullscreen or not.
- **Controllers** work, and can be connected at any time. Waydroid normally hides every input device
  from Android.
- **Mesa** is newer, and built with an older compiler: with Android's own, it hangs some AMD GPUs.
- **Settings:** no setup wizard, no lock screen, and a screen that never sleeps.

Google's Play Client Service isn't in the image. `recess android setup` downloads it from Google.

## What's in this repository

| Path | What's in it |
|---|---|
| `config.env` | versions, image types and paths |
| `manifests/` | the projects we replace with our own |
| `patches/` | our patches, applied with WayDroid-ATV's |
| `vendor/recess/` | everything we add to Android |
| `scripts/` | syncing, building, testing and publishing |
| `.github/workflows/` | the build and publish jobs |

Everything else comes from WayDroid-ATV's latest source at build time. The `pinned-manifest.xml`
in each release lists the exact versions.

## Try a change

`scripts/dev.sh` replaces single files on the PC that runs Waydroid, without building an image:

| Command | What it does |
|---|---|
| `dev.sh standin` | build and install Recess's service, in seconds |
| `dev.sh mesa` | install the Mesa that `scripts/mesa.sh` built |
| `dev.sh push FILE PATH` | install any other file |
| `dev.sh clear` | remove all of it |

Restart Waydroid's session to see a change. **Run `dev.sh clear` before installing another image**,
or the replaced files stay on top of it. The top of the script lists what it needs.

When Recess depends on a change, raise `ro.recess.image` in `vendor/recess/recess.mk`, and
`MIN_IMAGE` in Recess.

## Build and publish

[Set up a build machine](docs/runner-setup.md) first. Then, on GitHub:

1. Run **Actions → Build image**. The result stays on the build machine, in
   `$DIST_DIR/<date>-<time>/`.
2. Test it: copy the two zips to a PC with Waydroid, and run this in their folder:

   ```sh
   waydroid session stop
   sudo mkdir -p /etc/waydroid-extra/images
   sudo unzip -o '*.zip' -d /etc/waydroid-extra/images
   sudo waydroid init -f
   ```

   Delete `/etc/waydroid-extra/images` afterwards. While it exists, Waydroid ignores published
   images.
3. Run **Actions → Publish image** with the build's `<date>-<time>`. It creates a release and
   offers it to everyone who uses the image.

## Licence

What's in this repository is under the [Apache License 2.0](LICENSE), like most of Android. Each
file in `patches/` follows the licence of the project it patches. The built images also contain
other projects' code and Google's apps, under their own licences.
