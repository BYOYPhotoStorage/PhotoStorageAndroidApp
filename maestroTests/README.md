# Maestro E2E Tests

This folder contains [Maestro](https://maestro.mobile.dev/) UI flows for the PhotoStorage Android app.

## Prerequisites

- An Android device or emulator connected and unlocked.
- Maestro CLI 2.x (requires Java 17+).

## Installing Maestro

```bash
curl -fsSL "https://get.maestro.mobile.dev" | bash
```

Maestro is installed to `~/.maestro/bin`. Add it to your PATH:

```bash
export PATH="$PATH":"$HOME/.maestro/bin"
```

> **Note:** The system Java on this Mac is Java 13, which is too old for Maestro 2.0+.
> A Temurin JDK 17 was downloaded to `~/.jdks/jdk-17.0.19+10/Contents/Home`.
> Before running Maestro, set:
>
> ```bash
> export JAVA_HOME="$HOME/.jdks/jdk-17.0.19+10/Contents/Home"
> ```

## Running a flow

From the `photoStorageApp` directory:

```bash
export JAVA_HOME="$HOME/.jdks/jdk-17.0.19+10/Contents/Home"
export PATH="$PATH":"$HOME/.maestro/bin"
maestro test maestroTests/login-with-test0307.yaml
```

## Available flows

- `login-with-test0307.yaml` — clears app data, launches PhotoStorage, and logs in
  using the built-in `test0307` bucket shortcut.

## Troubleshooting

- **Black screenshots / assertions fail:** Make sure the device screen is on and
  unlocked. Maestro cannot interact with the lock screen.
- **"Allow" permission dialog not found:** The dialog text can vary by OEM/Android
  version. If it fails, update the flow to match the button text shown on your
  device, or grant the `READ_MEDIA_IMAGES` permission via adb before running the
  test.
