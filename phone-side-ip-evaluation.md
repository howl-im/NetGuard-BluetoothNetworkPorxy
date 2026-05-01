# 手机端 IP 解析与 NetGuard 复用方案评估

日期：2026-04-27

## 结论

手机端不需要 `VpnService`，前提是手机只代理手表流量。手机端可以作为普通 SDK 接收蓝牙/LE CoC/RFCOMM 帧，解析会话或 IP 包后建立真实公网 `Socket`，再把响应回传给手表。

当前 MVP 仍建议优先采用 Stream 模式：手表端用 Android `VpnService/TUN + NetGuard JNI + local SOCKS5` 把流量转换为 `CONNECT/DATA/CLOSE`，手机端只做 TCP Socket 代理。这条路径复杂度最低，也最适合先验证蓝牙链路、会话生命周期和断线恢复。

## 方案 A：Stream 模式

数据路径：

```text
watch TUN -> NetGuard TCP state machine -> local SOCKS5
-> ProxyFrame CONNECT/DATA/CLOSE -> phone Socket(host, port)
```

手机端职责：

- 接收 `CONNECT` 后创建真实 `Socket(host, port)`。
- 双向转发 `DATA`。
- 在 EOF、异常或超时时发送 `CLOSE`。
- 不需要手机端 `VpnService`。
- 通常不需要集成 NetGuard。

优点是实现简单，TCP ACK、窗口、重传等复杂状态主要留在手表端 NetGuard/JNI 内处理。缺点是依赖 Android/Wear OS 的 VPN/TUN 能力，不适合直接迁移到 RTOS 手表。

## 方案 B：Packet 模式

数据路径：

```text
watch IP packet capture -> ProxyFrame IP_PACKET
-> phone packet-to-socket engine -> phone Socket(host, port)
-> synthesize response packet -> watch packet injection
```

手机端职责：

- 接收手表发来的原始 IP 包。
- 解析 TCP/UDP/ICMP、会话五元组、状态和超时。
- 将 IP/TCP/UDP 会话映射到真实手机 `Socket`。
- 将手机 Socket 响应重新转换为手表可接收的包或等价回包。

这个模式可以在手机 SDK 内复用或改造 NetGuard 的 IP/TCP/UDP 解析、会话管理和 SOCKS5 相关代码，但输入源应从 `tun fd` 改为蓝牙/LE CoC 帧。仍然不需要手机端 `VpnService`，因为数据包来源不是手机系统网络，而是手表。

优点是更适合 RTOS 手表：手表只需提供虚拟 netif、网络驱动 shim、socket hook 或应用 SDK，把流量导出到手机。缺点是手机端要承担 packet-to-socket 网关复杂度，必须谨慎处理 TCP seq/ack、窗口、FIN/RST、重传、分片、校验和、UDP 超时等细节。建议复用成熟逻辑，不手写完整 TCP 栈。

## NetGuard 复用边界

NetGuard 可以复用，但要分层：

- Stream 模式：NetGuard 主要在手表端使用；手机端不需要 NetGuard。
- Packet 模式：手机 SDK 可以复用 NetGuard 的 native 解析和会话逻辑，但不启动 `VpnService`。
- 只有代理手机本机 App 流量时，手机端才需要 `VpnService`。本项目目标不是代理手机本机流量。

NetGuard 原始代码不是纯库，包含 `ServiceSinkhole`、TUN fd、Android 生命周期和同设备转发假设。若集成到手机 SDK，需要把输入输出抽象为：

```text
TUN read/write
-> FrameTransport read/write
```

## 建议路线

1. MVP 保持 Stream 模式，先完成 Android 手表到 Android 手机的 TCP 代理链路。
2. `proxy-core` 同时预留两类帧：
   - `CONNECT/DATA/CLOSE`：Stream 模式。
   - `IP_PACKET/PACKET_CLOSE/LINK_STATUS`：Packet 模式。
3. 后续 RTOS 手表或 iPhone LE CoC 场景需要时，再实现 `PacketProxyEngine`。
4. 手机端 SDK 始终保持无 `VpnService` 设计，除非项目目标扩展到代理手机本机流量。
