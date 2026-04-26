# Bluetooth Watch/Phone Proxy Architecture

## Scope

This document describes the current multi-module Bluetooth proxy design:

- `watch-service`: watch-side Bluetooth listener + deferred VPN/TUN host
- `phone-sdk`: phone-side Bluetooth client + remote TCP proxy
- `proxy-core`: shared config, contracts, and frame protocol
- `app`: transitional integration/debug implementation
- `sample-host`: minimal host app for `phone-sdk`

The current MVP is **TCP-only**. UDP, DNS proxying, session resume, and reconnect-aware flow recovery are not implemented yet.

## Module Responsibilities

### `proxy-core`

- `ProxyFrame`: session protocol carried over Bluetooth RFCOMM
- `WatchProxyConfig`: shared watch/phone peer UUID/port config
- `WatchProxyServiceContract`: start/stop contract for the watch Bluetooth listener
- `WatchVpnServiceContract`: start/stop contract for the watch VPN host

### `watch-service`

- `WatchProxyService`: foreground service that listens for Bluetooth RFCOMM connections
- `WatchBridgeController`: owns `BluetoothServerSocket.accept()`, transport lifecycle, and reconnect-ready listener state
- `LocalSocks5Bridge`: local `127.0.0.1:<port>` SOCKS5 bridge used by native NetGuard code
- `ServiceSinkhole`: lightweight `VpnService`/JNI host

### `phone-sdk`

- `PhoneProxyClient`: actively connects to the watch RFCOMM service
- `BluetoothFrameTransport`: Bluetooth frame transport
- Remote TCP session fan-out: converts `ProxyFrame.CONNECT/DATA/CLOSE` to real TCP sockets

## High-Level Data Path

After Bluetooth is connected and VPN is active:

`watch app traffic -> TUN -> JNI socks5(127.0.0.1:localPort) -> LocalSocks5Bridge -> ProxyFrame over Bluetooth RFCOMM -> PhoneProxyClient -> remote TCP socket`

Bluetooth transports framed proxy sessions, not raw IP packets.

## Startup Order

### Watch Side

1. External caller sends `WatchVpnServiceContract.ACTION_START` to `eu.faircode.netguard.ServiceSinkhole`.
2. `ServiceSinkhole` runs in **bootstrap mode** by default:
   - does **not** call `establishVpn()`
   - does **not** start JNI/TUN
   - starts `WatchProxyService` and returns
3. `WatchProxyService` starts `WatchBridgeController`.
4. `WatchBridgeController` opens `BluetoothServerSocket` and blocks in `accept()`.
5. At this stage the watch stays on the **system default network path**. No VPN is active yet.
6. When the phone connects successfully:
   - Bluetooth transport becomes active
   - local SOCKS bridge is started
   - `WatchProxyService` triggers an **internal** `ACTION_START` with `EXTRA_START_VPN_NOW=true`
7. `ServiceSinkhole` now performs the real network activation:
   - `establishVpn()`
   - `jni_socks5(127.0.0.1, localPort, ...)`
   - `jni_start(...)`
   - tunnel thread runs `jni_run(...)`

### Phone Side

1. Host app starts `PhoneProxyClient` through `PhoneProxySdk.startClient(...)`.
2. `PhoneProxyClient` immediately tries `BluetoothSocket.connect(...)` to the watch.
3. If the connection fails, it retries every 5 seconds.

## Connection Sequence

### Bluetooth Link

1. Watch listener is already waiting in `accept()`.
2. Phone initiates RFCOMM connection.
3. Watch accepts the socket.
4. Both sides start frame reader threads.
5. Watch then starts VPN/TUN activation.

### One TCP Flow

1. App on the watch opens a TCP connection.
2. After VPN activation, traffic is routed into TUN.
3. Native NetGuard code forwards the TCP flow to local SOCKS5.
4. `LocalSocks5Bridge` allocates a session ID and sends `ProxyFrame.CONNECT`.
5. Phone creates a real TCP socket to the target host/port.
6. Phone replies with `CONNECT_OK` or `CONNECT_FAIL`.
7. Both sides exchange `DATA` frames until either side sends `CLOSE`.

## Disconnect and Recovery

When Bluetooth disconnects:

1. Watch transport closes.
2. Watch-side SOCKS sessions are closed.
3. `WatchProxyService` stops the VPN host by sending `ACTION_STOP` to `ServiceSinkhole`.
4. The watch returns to the system default network path.
5. The Bluetooth listener stays alive and continues waiting in `accept()`.
6. The phone client keeps retrying every 5 seconds.
7. On the next successful Bluetooth connection, the watch re-activates VPN/TUN.

## Transitional Note

`app/ServiceTunnelProxy` still exists as an integration/debug path during migration. The long-term module boundary is:

- watch production path: `watch-service`
- phone production path: `phone-sdk`
- shared protocol/config: `proxy-core`
