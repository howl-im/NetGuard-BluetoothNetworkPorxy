# Device Test Plan

## Current Scope

The current MVP validates TCP traffic and UDP/53 DNS. General UDP and QUIC are not part of this pass. Fixed IP targets still help isolate TCP failures; domain TLS targets validate the DNS-over-phone path plus the existing TCP/TLS proxy path.

## Apps

- `watch-service`: starts RFCOMM, local SOCKS, and VPN/TUN on the watch.
- `sample-host`: connects from Android phone to watch and opens real TCP sockets.
- `watch-traffic-test`: separate watch app that behaves like a third-party app and sends fixed IP TCP requests through the active VPN.

## Build

```powershell
.\gradlew.bat assembleDebug
```

Install:

```powershell
adb -s <watch_serial> install -r watch-service\build\outputs\apk\debug\watch-service-debug.apk
adb -s <watch_serial> install -r watch-traffic-test\build\outputs\apk\debug\watch-traffic-test-debug.apk
adb -s <phone_serial> install -r sample-host\build\outputs\apk\debug\sample-host-debug.apk
```

## Real App Traffic Test

1. Pair watch and phone in system Bluetooth settings.
2. On the watch, open `Watch Proxy`, grant Bluetooth and VPN permissions.
3. Choose a VPN route mode:
   - `Proxy Traffic Test App`: only routes `com.netguard.bluetooth.proxy.watchtest`.
   - `Proxy Package`: routes the package name in the package field.
   - `Proxy All Apps`: routes every app through the watch VPN.
4. Tap `Start Listener`.
5. On the phone, open `Proxy Sample`, select the watch, then tap `Start`.
6. Optional: on the phone, tap `Test Phone TLS Bing CN` or `Test Phone TLS QQ`.
   These tests bypass the watch and prove the phone can reach the fixed-IP TLS target.
7. Wait until the watch shows `VPN_RUNNING`.
8. Open `Traffic Test` on the watch.
9. Tap `Test TCP HTTP`, then `Test TCP TLS Bing CN` or `Test TCP TLS QQ`.
10. Tap `Test Domain TLS Bing` to verify DNS is resolved through the phone and the follow-up TCP/TLS connection also succeeds.
11. If TLS still fails, tap `Test TCP TLS CF SNI` and `Test TCP TLS Raw IP` to compare the old `1.1.1.1:443` path.
12. Tap `Run 50 HTTP Requests`, `Run 50 TLS Requests`, `Run 50 Mixed Requests`, and `Run 20 Domain TLS Requests`.
13. Confirm failures stay at `0` for Bing/QQ TLS targets and review average latency.

If you change the route mode while the VPN is already running, tap `Start VPN`
again to restart the VPN with the new allowlist. `Proxy All Apps` is useful for
exploration, but the MVP still supports TCP only, so real apps that require DNS,
UDP, or QUIC may still fail until the next phase.

When `watch-traffic-test` is installed, the watch VPN is restricted to
`com.netguard.bluetooth.proxy.watchtest` so background system traffic does not
enter the RFCOMM proxy during this test. For TLS failures, collect both watch
and phone logs and filter for:

```text
WatchVpnService
LocalSocksSession
LocalDnsBridge
NetGuard.JNI
RemoteDnsResolver
RemoteTcpSession
RemoteTcpSessionManager
PhoneProxyClient
```

## Disconnect/Reconnect Test

1. Keep `Traffic Test` open and run `Run 50 Mixed Requests` plus `Run 20 Domain TLS Requests` once.
2. Turn off Bluetooth on the phone.
3. Confirm watch status returns to `LISTENING` and VPN stops.
4. Turn Bluetooth back on and start the phone client again.
5. Confirm watch status returns to `VPN_RUNNING`.
6. Run `Run 50 Mixed Requests` and `Run 20 Domain TLS Requests` again.
7. Repeat 10 cycles and watch connection/disconnect counters.
8. Filter logs for `LocalSocks5Bridge`, `RemoteTcpSessionManager`, `PhoneProxyClient`, and `WatchProxyService`.
   Each disconnect should close the active SOCKS and TCP sessions before the next reconnect.
