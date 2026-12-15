# Setting up the build machine

The image is built on a self-hosted GitHub Actions runner. The source tree and the compiler cache
stay on its disk, so only the first build is slow.

## Hardware

- **Disk:** 400 GB free on an SSD: about 300 GB for the tree and its build output, plus 50 GB of
  ccache. A hard disk works but makes every build hours longer.
- **RAM:** 32 GB at least, 64 GB is comfortable. Below 64 GB add swap or zram so the
  link steps (Soong, metalava, R8) don't get killed: `RAM + swap >= 64 GB`.
- **CPU:** any number of cores; the build scales with them.
- Don't let the machine suspend while a build runs (the first one takes hours).

## 1. A user for builds

The runner runs as an ordinary user with no sudo rights: CI jobs run as that user.

```sh
sudo useradd -m -s /bin/bash builder
```

Everything below that isn't `sudo` runs as `builder` (`sudo -iu builder`).

## 2. Build dependencies

Arch / CachyOS:

```sh
yay -S lineageos-devel python-setuptools python-mako python-yaml   # AUR, pulls repo, ccache, …
sudo pacman -S --needed git-lfs zip wget github-cli android-tools
```

Debian / Ubuntu:

```sh
sudo apt install bc bison build-essential ccache curl flex g++-multilib gcc-multilib git git-lfs \
    gnupg gperf imagemagick lib32readline-dev lib32z1-dev libelf-dev liblz4-tool libsdl1.2-dev \
    libssl-dev libxml2 libxml2-utils lzop pngcrush rsync schedtool squashfs-tools xsltproc zip \
    zlib1g-dev lib32ncurses5-dev libncurses5 libncurses5-dev python3-setuptools python3-mako \
    python3-yaml wget repo gh android-sdk-libsparse-utils
```

`simg2img` (`android-tools` / `android-sdk-libsparse-utils`) is only used if the build ever
produces sparse images.

## 3. Git, ccache, and where the tree lives

As `builder`:

```sh
git config --global user.name "recess builder"    # repo and `git am` need an identity
git config --global user.email "builder@localhost"
git lfs install
ccache -M 50G
```

The tree defaults to `~builder/android/lineage-24.0` and the zips to `~builder/android/dist`. To
put them on another disk, set `BUILD_ROOT` and `DIST_DIR` in the runner's `.env` (step 5).

## 4. Check a build by hand first

The first sync downloads ~100 GB and the first build takes hours; running them by hand shows
missing packages before CI gets involved. This needs the fork's branch to exist (README, step 1).

```sh
git clone https://github.com/recess-games/android-image.git
cd android-image
./scripts/sync.sh && ./scripts/build.sh && ./scripts/package.sh
```

The zips end up in `~/android/dist/latest/`. To try them on the desktop, copy them over and
install them as in the README ("Testing a build by hand").

## 5. Register the runner

On GitHub, in the image repo: **Settings → Actions → Runners → New self-hosted runner**, Linux
x64. Run the download commands it shows as `builder` in `~/actions-runner`, then configure with
our label:

```sh
cd ~/actions-runner
./config.sh --url https://github.com/recess-games/android-image --token <token from the page> \
    --name builder --labels android-build --unattended
```

Optional `.env` in `~/actions-runner` (read by the runner at start):

```sh
BUILD_ROOT=/mnt/build/lineage-24.0
DIST_DIR=/mnt/build/dist
```

Run it as a service, started at boot:

```sh
sudo ./svc.sh install builder
sudo ./svc.sh start
```
