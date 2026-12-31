# Roboto for the desktop (JVM) target

Android draws Bolt's text in Roboto, its system sans-serif. A JVM desktop has no such guarantee: Compose maps
`FontFamily.SansSerif` on Linux to Noto Sans, then DejaVu Sans, which is what Ubuntu Touch has, and DejaVu has no Medium
weight. The JVM target therefore bundles Roboto so the app reads as Thunderbird Android does.

- Files: `Roboto-Regular.ttf` (400), `Roboto-Medium.ttf` (500), `Roboto-Bold.ttf` (700), unmodified.
- Source: Roboto v2 by Google (https://github.com/google/roboto), as packaged by Debian in `fonts-roboto-unhinted`
  2:0~20170802-6 (`RobotoTTF/`).
- Copyright 2015 Google Inc. Licensed under the Apache License, Version 2.0: see `LICENSE-Roboto.txt`.
- SHA-256: Regular `797e35f7f5d6020a5c6ea13b42ecd668bcfb3bbc4baa0e74773527e5b6cb3174`, Medium
  `7984aafeaf437899ce89b251d2875fc5048cb7d290152eac070239cca7ff726c`, Bold
  `36f3709dea3e3ce3c6aedc058079e55980825f898f1e901d091c73c40de8bab1`.

There is no SemiBold (600) file: Compose resolves 600 to the nearest heavier weight, Bold, so `labelLarge` (buttons)
draws a little heavier than on Android, where Roboto Medium stands in for 600.
