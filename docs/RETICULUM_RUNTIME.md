# Starling network runtime

Starling uses one embedded [LXMF-rs](https://github.com/FreeTAKTeam/LXMF-rs)
client per active node. `SdkReticulumNode` owns the TCP interfaces, verified
LXMF inbox, announcements and outgoing Links. `RrcSession` implements RRC v1
over an identified `rrc.hub` Link. Leaving the hub keeps direct messages
available; stopping the node releases the native client and its event collector.

## Build

The gitlink at `vendor/LXMF-rs` pins the [SDK fork](https://github.com/Sidpatchy/LXMF-rs)
including its Rust workspace. Run `git submodule update --init vendor/LXMF-rs`
after checkout or a pin change. Gradle substitutes the included
`wrappers/kotlin-mobile` build for the SDK coordinate in the version catalog.
For local wrapper development, pass `-PlxmfRsDir=../LXMF-rs` to Gradle.

Use a JDK 25 Gradle runtime, JDK 21 toolchain, Rust stable, CMake, Android SDK
platform `android-37.0` and `gobley-uniffi-bindgen` 0.3.7 on `PATH` (or set
`GOBLEY_BINDGEN` to its executable). Gradle generates UniFFI bindings from the
host library. `-PreleaseHost=true` builds a smaller optimized host library.

```sh
cargo install gobley-uniffi-bindgen --version 0.3.7 --locked
./gradlew -PreleaseHost=true :composeApp:desktopTest :composeApp:createDistributable
```

The desktop JAR bundles the host-specific library for JNA. Build desktop
distributions on the target OS and architecture. Desktop tests include two
independent Starling nodes connected through a loopback byte relay with IFAC.

For Android, set `ANDROID_HOME`, then install NDK r28c and both Rust targets:

```sh
sdkmanager 'platforms;android-37.0' 'build-tools;37.0.0' 'ndk;28.2.13676358'
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/28.2.13676358"
rustup target add aarch64-linux-android x86_64-linux-android
cargo install cargo-ndk --version 4.1.2 --locked
./gradlew -PreleaseHost=true :androidApp:assembleRelease
```

Android keeps the node and chat repository in the application process across
activity recreation. A foreground service runs while connected. The APK needs
both `liblxmf_kotlin.so` and JNA's `libjnidispatch.so` for each ABI.
See [iOS host](../iosApp/README.md) for macOS/Xcode instructions.

## Live mode and migration

1. Turn off Local preview. Create an identity or import a standard 64-byte
   private key in Identity. An existing `reticulum/starling_identity` is read
   in place. A missing or corrupt file is never regenerated on startup.
2. Add a TCP peer in Network settings. Supply both IFAC fields for a protected
   interface. Start the node. “Running” means local startup completed; this
   SDK does not report individual TCP socket state.
3. Share the **LXMF delivery address**, distinct from the public identity hash.
   Use Announce to refresh paths. Signed opportunistic text messages require
   a reachable destination. “Sent” means dispatched, not proof of delivery.
4. To use rooms, configure a network with its `rrc.hub` destination hash.
   Starling waits for WELCOME and JOINED before sending room messages.

The embedded SDK currently supports TCP/IFAC only. Saved radio and Bluetooth
preferences remain in chat state but are inactive. Users of the old shared
instance mode can switch to the embedded node in Network settings. The daemon
APIs do not provide the app-owned identities and application Links used here.
Announcements omit nicknames; live nearby discovery is unavailable. Nicknames
are sent in RRC. Chat history persists in Starling, but the SDK has no durable
inbox, Resource reassembly or delivery-proof tracking.
