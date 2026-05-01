# 系统设计：Android/Wear 蓝牙代理网关 MVP

## 1. 范围

第一阶段只实现 Android/Wear 手表到 Android 手机的 TCP 代理链路。手表端负责拦截应用流量，手机端负责访问公网。手机端不使用 `VpnService`，不代理手机本机 App 流量。

当前 MVP 使用 Stream mode：

```text
watch app traffic
-> Android VpnService/TUN
-> NetGuard JNI TCP state machine
-> local SOCKS5
-> ProxyFrame over RFCOMM
-> phone TCP Socket
-> internet
```

不在第一阶段实现 RTOS 手表、iPhone LE CoC、UDP、DNS/SNI 解析、会话恢复和 Packet mode。

## 2. 关键约束

- `NetGuard-master/` 当前阶段只读，不修改其 Java、JNI、Gradle、资源或文档文件。
- 新增模块放在仓库根目录，和 `NetGuard-master/` 平级。
- 包名前缀统一使用 `com.netguard.bluetooth.proxy`。
- Android 工程使用本机已有环境：Gradle 8.9、AGP 8.1.1、compileSdk 35、targetSdk 35、minSdk 22、NDK 25.2.9519653、CMake 3.22.1。
- `watch-service` 允许在自己的 CMake 中直接引用 `NetGuard-master/app/src/main/jni/netguard/` 源文件。
- `proxy-core` 必须传输无关，不能依赖 Android `BluetoothSocket`、`VpnService` 或平台 UI。

## 3. 系统组件

```text
proxy-core
  ProxyFrame / FrameCodec / FrameTransport contract

watch-service
  WatchProxyService
  WatchBridgeController
  RfcommFrameTransport
  LocalSocks5Bridge
  WatchVpnHost
  NetGuard JNI integration

phone-sdk
  PhoneProxyClient
  RfcommFrameTransport
  RemoteTcpSessionManager
  RemoteTcpSession

sample-host
  minimal Android phone app for pairing, connection, and status
```

## 4. 启动流程

1. 用户在手机 `sample-host` 中选择手表并启动代理。
2. 手机 `PhoneProxyClient` 主动连接手表 RFCOMM 服务。
3. 手表 `WatchProxyService` 已处于前台服务状态并等待 RFCOMM accept。
4. RFCOMM 建立后，手表启动 `LocalSocks5Bridge`。
5. 手表启动 `WatchVpnHost`，建立 VPN/TUN，并配置 NetGuard JNI SOCKS5 出口为 `127.0.0.1:<localSocksPort>`。
6. 手表 App 的 TCP 流量进入 TUN，NetGuard JNI 转发到本地 SOCKS5。
7. `LocalSocks5Bridge` 将 SOCKS5 CONNECT 和流数据转换为 `ProxyFrame`。
8. 手机 `RemoteTcpSessionManager` 创建真实 TCP Socket 并双向转发数据。

## 5. TCP 会话流程

```text
watch LocalSocks5Bridge          phone RemoteTcpSessionManager
          | CONNECT(host,port,sessionId) |
          |----------------------------->|
          |       CONNECT_OK/FAIL        |
          |<-----------------------------|
          | DATA(sessionId,payload)      |
          |----------------------------->|
          | DATA(sessionId,payload)      |
          |<-----------------------------|
          | CLOSE(sessionId,reason)      |
          |<---------------------------->|
```

手机端只处理 `CONNECT/DATA/CLOSE` 级别的字节流，不解析手表 IP 包，也不需要 `VpnService`。

## 6. 断线与恢复

蓝牙断开时：

1. 双端 `FrameTransport` 抛出断线事件。
2. 手表关闭所有本地 SOCKS5 会话。
3. 手表停止 VPN/TUN 和 NetGuard JNI native 会话。
4. 手表继续保留 RFCOMM listener。
5. 手机按固定间隔重试连接。
6. 重连后重新启动 VPN/TUN，新 TCP 会话重新建立。

第一阶段不恢复已断开的 TCP 会话。

## 7. 后续兼容原则

iPhone 后续通过 LE CoC 实现新的 `FrameTransport`，复用 `ProxyFrame`。RTOS 手表后续优先走 Packet mode，手表侧只做 IP 包捕获/注入，手机端实现 `PacketProxyEngine`。这两条路线不影响第一阶段 Stream mode。

## 8. 主要风险

- NetGuard JNI 与新 `WatchVpnHost` 的集成可能暴露原代码对 `ServiceSinkhole` 的隐含依赖。
- RFCOMM 带宽和延迟会限制大流量场景。
- Android 前台服务、VPN 权限和蓝牙权限需要按系统版本处理。
- 断线清理不完整会造成本地 socket、线程或 JNI session 泄漏。
