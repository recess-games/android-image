#!/usr/bin/env bash
# Install everything the build takes from the machine. Run once inside a Debian 13 container, as the
# build user (needs sudo). Older distros lack what Mesa asks for: spirv-tools >= 2024.1, glslang >= 12.2.
set -euo pipefail
export DEBIAN_FRONTEND=noninteractive

sudo apt-get update -qq
sudo apt-get install -y -qq bc bison build-essential byacc ccache curl flex g++-multilib gcc-multilib git git-lfs \
    gnupg gperf imagemagick lib32readline-dev lib32z1-dev libelf-dev lz4 libssl-dev libxml2-dev libxml2-utils \
    lzop pngcrush rsync schedtool squashfs-tools xsltproc zip unzip zlib1g-dev lib32ncurses-dev libncurses-dev \
    python3 python-is-python3 python3-setuptools python3-mako python3-yaml python3-packaging python3-protobuf \
    wget android-sdk-libsparse-utils openssl ca-certificates libicu76
# Mesa, and the host tools scripts/mesa-tools.sh builds.
sudo apt-get install -y -qq meson ninja-build pkg-config glslang-tools spirv-tools cbindgen bindgen \
    llvm-19-dev libclang-19-dev libclang-cpp19-dev clang-19 libclc-19-dev libllvmspirvlib-19-dev llvm-spirv-19 \
    libdrm-dev libexpat1-dev libzstd-dev zstd

# Mesa's NVIDIA driver needs Rust with Android's targets, which only rustup has. Debian's own rustc
# (pulled in as a recommended package) has to go: Mesa's makefile looks in /usr/bin first.
sudo apt-get remove -y -qq rustc cargo
[ -x ~/.cargo/bin/rustup ] || curl -fsSL https://sh.rustup.rs | sh -s -- -y -q --profile minimal --no-modify-path
~/.cargo/bin/rustup target add x86_64-linux-android i686-linux-android
sudo ln -sf ~/.cargo/bin/rustc ~/.cargo/bin/cargo /usr/local/bin/

# GitHub's CLI and Google's repo, from their own sources.
sudo install -d -m 755 /etc/apt/keyrings
curl -fsSL https://cli.github.com/packages/githubcli-archive-keyring.gpg |
    sudo tee /etc/apt/keyrings/githubcli-archive-keyring.gpg >/dev/null
echo "deb [arch=amd64 signed-by=/etc/apt/keyrings/githubcli-archive-keyring.gpg] https://cli.github.com/packages stable main" |
    sudo tee /etc/apt/sources.list.d/github-cli.list >/dev/null
sudo apt-get update -qq
sudo apt-get install -y -qq gh
sudo curl -fsSL https://storage.googleapis.com/git-repo-downloads/repo -o /usr/local/bin/repo
sudo chmod 755 /usr/local/bin/repo
