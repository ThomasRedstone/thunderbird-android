# Builds viewer/ (the formatted-message helper) for the phone against the 24.04-2.x framework's own Qt
# (6.10, QtWebEngine 6.11): click-review rejects binaries built on another Qt. This is the clickable SDK
# image, cross-compiling to arm64 with its aarch64 toolchain; the Qt host tools run natively.
FROM clickable/amd64-ut24.04-2.x-arm64@sha256:d68597928961c4b7e2155645451fc79e2bcafac1df31694ee69ad8f05706555e
ENV DEBIAN_FRONTEND=noninteractive
RUN apt-get update && apt-get install -y --no-install-recommends qt6-webengine-dev:arm64 qt6-base-dev-tools \
    qt6-declarative-dev-tools && rm -rf /var/lib/apt/lists/*
RUN dpkg-query -W > /BUILD-PACKAGES.txt
