# Setting up a build machine

Images are built in a Debian 13 container, on a machine that's also a GitHub Actions runner. The
source and the compiler cache stay on its disk, so later builds are faster.

## What it needs

- **Disk:** 400 GB free, on an SSD
- **Memory:** 64 GB, counting swap
- **Podman and distrobox**, on any Linux distribution

The first build downloads about 100 GB and takes hours. Don't let the machine sleep meanwhile.

## 1. The container

Use a separate user for builds, here `builder`. As that user:

```sh
distrobox create -n android-build -i docker.io/library/debian:13
distrobox enter android-build
git clone https://github.com/recess-games/android-image.git ~/android-image
~/android-image/scripts/container-setup.sh
```

Everything below also runs in the container.

## 2. Git and the compiler cache

```sh
git config --global user.name "builder"
git config --global user.email "builder@localhost"
git lfs install
ccache -M 50G
```

The source goes to `~/android/lineage-24.0` and the images to `~/android/dist`. To use other
folders, set `BUILD_ROOT` and `DIST_DIR`.

## 3. Signing keys

```sh
~/android-image/scripts/make-keys.sh
```

**Back up `~/.android-certs` somewhere private, and never publish it.** Images signed with other
keys can't use existing Android data. To only try a build, skip this step and set
`ALLOW_TEST_KEYS=1`. Never publish an image built that way.

## 4. A first build by hand

```sh
cd ~/android-image
./scripts/sync.sh && ./scripts/build.sh && ./scripts/package.sh
```

## 5. The runner

In the repository on GitHub, open **Settings → Actions → Runners → New self-hosted runner**, and
follow its download steps in `~/actions-runner`. Then:

```sh
cd ~/actions-runner
./config.sh --url https://github.com/recess-games/android-image --token TOKEN \
    --name builder --labels android-build --unattended
./run.sh
```

If you use other folders, put them in `~/actions-runner/.env`:

```sh
BUILD_ROOT=/mnt/build/lineage-24.0
DIST_DIR=/mnt/build/dist
```

To start the runner with the machine, make a service outside the container that runs
`distrobox enter -n android-build -- ~/actions-runner/run.sh`.

The runner and a build by hand use the same source folder: **never run both at once**. The
repository is public, so only start workflows by hand, and never let one run for pull requests.
