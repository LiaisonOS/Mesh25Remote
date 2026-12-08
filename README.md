# Mesh25 Remote

Android companion to the desktop Mesh25 station. It connects over the network
to a station running **Station ▸ Remote access…** and shows, live, what that
station sees: the roster, the rooms and DMs, positions and the busy state.
**Watch-only** (phase 1 of PLAN-socket-protocol.md) — it cannot transmit.

## Build

Open this folder in Android Studio and let it sync (it fetches Gradle 8.9, the
Android SDK components and the dependencies on first open). Then Run on a
connected device, or Build ▸ Build APK.

- Kotlin + Jetpack Compose, OkHttp WebSocket.
- minSdk 26 (Android 8.0), targetSdk 35.
- Package `com.liaisonos.mesh25remote`.

## Use

1. On the Mesh25 station: Station ▸ Remote access… → enable, note the IP, port
   (default 25250) and token.
2. In the app: enter the station IP, port and token, tap Connect.
3. The roster and traffic appear and update live. On the LAN use the station's
   LAN IP; from elsewhere, forward the port on the station's router (phase 2
   of the plan) — the app is the same either way.

## Protocol

WebSocket, one JSON object per text frame. The app sends only the hello
`{t:hello, role:head, proto:1, token:…}`; everything else it receives
(welcome, snapshot, line, roster, busy, msg). See the desktop repo's
PLAN-socket-protocol.md.
