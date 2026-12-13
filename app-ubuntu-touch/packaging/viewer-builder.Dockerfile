# Builds viewer/ (the formatted-message helper) for the phone. Ubuntu Touch 24.04-2.x ships Qt 6.10 and
# QtWebEngine 6.11; building against 24.04's Qt 6.4 keeps the helper on the API floor of both.
FROM arm64v8/ubuntu@sha256:b44ffd8afd8ddbe91a08120a3aba4d4d105c17ccfadd835beb5097da5d196d65
ENV DEBIAN_FRONTEND=noninteractive
RUN apt-get update && apt-get install -y --no-install-recommends build-essential cmake qt6-base-dev \
    qt6-declarative-dev qt6-webengine-dev qt6-webengine-dev-tools && rm -rf /var/lib/apt/lists/*
RUN dpkg-query -W > /BUILD-PACKAGES.txt
