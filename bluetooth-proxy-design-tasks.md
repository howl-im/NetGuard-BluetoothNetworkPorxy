# 蓝牙手表/手机代理网关设计与任务清单

## 1. 目标

基于 NetGuard 的 VPN/TUN、会话管理、SOCKS5 转发和 PCAP 调试能力，在手表端拦截应用网络流量，通过蓝牙 RFCOMM 发送到手机端，由手机访问公网并将响应回传给手表。

当前落地优先级以 `bluetooth-watch-phone-architecture.md` 为准：**MVP 只做 TCP**，先走 `TUN -> JNI SOCKS5 -> 本地 SOCKS5 桥 -> 蓝牙帧 -> 手机 TCP Socket`，暂不直接跨设备传输 raw IP 包。`Readme.md` 中的 UDP、DNS/SNI 感知、会话恢复作为后续阶段。

## 2. 当前代码基础

- Android 工程根目录：`NetGuard-master/`
- 主要 VPN 服务：`NetGuard-master/app/src/main/java/eu/faircode/netguard/ServiceSinkhole.java`
- JNI 入口：`app/src/main/jni/netguard/netguard.c`
- TUN 事件循环：`app/src/main/jni/netguard/session.c`
- TUN 读包与 IP 分发：`app/src/main/jni/netguard/ip.c`
- TCP 状态机和 SOCKS5 支持：`app/src/main/jni/netguard/tcp.c`
- UDP/DNS/PCAP 后续可复用：`udp.c`、`dns.c`、`pcap.c`

当前仓库仍是单 `:app` 模块；架构文档中的 `proxy-core`、`watch-service`、`phone-sdk`、`sample-host` 是目标模块边界，需要在仓库根目录新增，和 `NetGuard-master/` 平级。

## 3. 当前阶段约束

`NetGuard-master/` 是第三方开源代码目录，当前阶段必须作为只读上游代码处理：不修改其中的 Java、JNI、Gradle、资源或文档文件。需要复用 NetGuard 能力时，可以在新增模块中阅读、适配、复制必要代码、封装独立接口，或在新增模块的 CMake 中直接引用 `NetGuard-master/app/src/main/jni/netguard/` 下的源码文件参与编译。直接引用源码不等于修改上游目录；仍需保留原版权和许可证信息。新增模块优先放在仓库根目录的独立工程/模块中，暂不通过修改 `NetGuard-master/settings.gradle` 接入。

JNI 复用建议：

- 新增模块的 `CMakeLists.txt` 可以用相对路径列出 NetGuard JNI 源文件，例如 `${CMAKE_CURRENT_LIST_DIR}/../../../../NetGuard-master/app/src/main/jni/netguard/tcp.c`。
- `include_directories` 可以指向 `NetGuard-master/app/src/main/jni/netguard/`。
- 若需要改动 native 行为，优先在新增模块中增加 wrapper/adapter 源文件；不要直接改 NetGuard 的 `.c`、`.h` 文件。

Android 工程生成约束：

- 生成新 Android 工程前，必须先按当前机器已安装环境选择版本，避免触发 Android Studio、Gradle、SDK、NDK 或 CMake 的额外下载。
- 当前环境快照：Android SDK 为 `C:\Users\Administrator\AppData\Local\Android\Sdk`，Java 为 Android Studio JBR `21.0.10`。
- 已安装 SDK platform：`android-35`、`android-36.1`；MVP 优先使用 `compileSdk 35`、`targetSdk 35`，与现有 NetGuard 配置一致。
- 已安装 NDK：`25.2.9519653`；已安装 CMake：`3.22.1`。
- 已缓存 Gradle wrapper：`8.9`；已缓存 Android Gradle Plugin：`8.1.1`、`8.13.2`。新根工程优先使用 `Gradle 8.9 + AGP 8.1.1`，避免下载并保持与 `NetGuard-master` 一致。
- 不显式指定未安装的 `buildToolsVersion`；让 AGP 使用本机已安装 build-tools。

## 4. 目标模块划分

建议目录布局：

```text
NetGuard-BluetoothNetworkPorxy/
  NetGuard-master/          # 只读上游 NetGuard 源码
  proxy-core/               # 共享协议、配置、帧编解码
  watch-service/            # 手表端蓝牙监听、SOCKS5 桥、VPN host
  phone-sdk/                # Android 手机端蓝牙客户端和 TCP 代理 SDK
  sample-host/              # Android 手机端示例宿主 App
  ios/phone-ios-sdk/        # 后续 iPhone LE CoC 实现，不纳入 Android Gradle
  rtos/watch-rtos-port/     # 后续 RTOS 手表适配，不纳入 Android Gradle
  settings.gradle           # 新增根工程，仅 include 新模块
  build.gradle              # 新增根工程公共 Gradle 配置
  gradle.properties         # 新增根工程配置
```

根目录新增的 `settings.gradle` 只管理 `proxy-core`、`watch-service`、`phone-sdk`、`sample-host`，不修改也不依赖 `NetGuard-master/settings.gradle`。`ios/phone-ios-sdk/` 是后续 Swift/iOS 工程目录，`rtos/watch-rtos-port/` 是后续 NuttX/FreeRTOS 适配目录，二者都不放入 Android Gradle。若 `watch-service` 需要复用 NetGuard JNI，直接在 `watch-service/src/main/cpp/CMakeLists.txt` 中用相对路径引用 `../../../../NetGuard-master/app/src/main/jni/netguard/*.c` 和头文件。

### proxy-core

共享协议和配置模块，不依赖 Android UI。

- `ProxyFrame`：蓝牙传输帧，至少支持 `CONNECT`、`CONNECT_OK`、`CONNECT_FAIL`、`DATA`、`CLOSE`、`PING`、`PONG`
- `FrameTransport`：传输抽象，只暴露帧读写和连接状态，不绑定 RFCOMM、BLE 或平台 API
- `WatchProxyConfig`：UUID、服务名、本地 SOCKS5 端口、重连间隔、帧大小限制
- `WatchProxyServiceContract`：手表蓝牙服务启动/停止 action
- `WatchVpnServiceContract`：VPN 启停 action，包含 `EXTRA_START_VPN_NOW`

### watch-service

手表端运行，负责蓝牙监听、连接生命周期和本地 SOCKS5 桥。

- `WatchProxyService`：前台服务，持有通知，启动监听
- `WatchBridgeController`：打开 `BluetoothServerSocket`，循环 `accept()`
- `RfcommFrameTransport`：Android MVP 的 RFCOMM 帧传输实现
- `LeCocFrameTransport`：后续 iPhone 兼容路径的 LE CoC 帧传输实现
- `LocalSocks5Bridge`：监听 `127.0.0.1:<port>`，把 SOCKS5 TCP 会话转换成 `ProxyFrame`

### phone-sdk

Android 手机端 SDK，由宿主 App 集成。

- `PhoneProxyClient`：主动连接手表 RFCOMM 服务，失败后定时重试
- `RemoteTcpSession`：手机侧真实 TCP Socket，会话 ID 到 Socket 的映射
- `PhoneProxySdk`：对宿主暴露 `startClient(...)`、`stopClient()`

### sample-host

最小 Android 手机宿主 App，用于选择手表、授权蓝牙、启动 `PhoneProxyClient`、查看连接状态。

## 5. 核心数据流

1. 手机端启动 `PhoneProxyClient`，主动连接手表蓝牙 RFCOMM 服务。
2. 手表端 `WatchProxyService` 接受连接后启动 `LocalSocks5Bridge`。
3. `WatchProxyService` 通知新增的手表 VPN host 进入真正 VPN 启动阶段。
4. 手表 VPN host 复用 NetGuard 的 `ServiceSinkhole`/JNI SOCKS5 思路，建立 VPN/TUN，并配置 native TCP 出口到 `127.0.0.1:<localPort>`。
5. 手表 App 发起 TCP 连接后，NetGuard native TCP 状态机把流量转到本地 SOCKS5。
6. `LocalSocks5Bridge` 创建 session ID，发送 `CONNECT` 到手机。
7. 手机创建真实 TCP Socket，返回 `CONNECT_OK` 或 `CONNECT_FAIL`。
8. 双端通过 `DATA` 帧交换字节流，任一侧关闭时发送 `CLOSE`。

## 6. 帧协议草案

建议使用定长头 + 变长 payload，所有多字节字段使用 big-endian。

```text
magic(2) version(1) type(1) flags(1) headerLen(1)
sessionId(8) sequence(4) payloadLength(4)
targetType(1) targetPort(2) targetHostLength(1) targetHost(n)
payload(payloadLength)
```

MVP 可简化：`CONNECT` 携带目标 host/port，`DATA` 只携带 sessionId 和 payload，`CLOSE` 携带关闭原因。必须限制单帧大小，并对大 payload 做分片。

## 7. 生命周期策略

- 蓝牙未连接时，手表只启动蓝牙监听，不启动 VPN，避免把网络流量导入不可用隧道。
- 蓝牙连接成功后再激活 VPN/TUN。
- 蓝牙断开时，关闭所有 SOCKS/TCP 会话，停止 VPN，手表回到系统默认网络。
- 手表继续监听 RFCOMM，手机每 5 秒重试连接。
- MVP 不做会话恢复；重连后新建 TCP 会话。

## 8. iPhone LE CoC 后续方案

后续 iPhone 端计划使用 BLE LE Credit-Based L2CAP Channels（LE CoC），因此当前设计必须保持协议层和传输层解耦：

- 手表端仍负责 VPN/TUN、IP/TCP 解析和本地 SOCKS5 桥接。
- `proxy-core` 只定义 `ProxyFrame`、编解码、会话状态和错误码，不引用 Android `BluetoothSocket` 或 iOS CoreBluetooth 类型。
- Android MVP 传输实现为 RFCOMM；iPhone 传输实现为 LE CoC。
- iOS 侧新增 `ios/phone-ios-sdk/`，接收同一套 `ProxyFrame` 后用 iOS 网络 API 建立真实 TCP 连接。
- 首选角色：手表作为 BLE Peripheral/GATT server/L2CAP listener 暴露 PSM，iPhone 作为 Central 扫描、连接、读取 PSM 并打开 LE CoC channel，保持“手机主动连接手表”的流程。
- LE CoC 需要 GATT 辅助发现 PSM；如果目标 Wear OS 设备不支持 BLE Peripheral 或 LE CoC listener，再评估由 iPhone 发布 PSM、手表主动连接的反向角色。
- LE CoC 帧层必须支持 MTU/SDU 分片、流控、重组、超时和断线恢复通知。
- iPhone 后台限制较强，第一版 iOS 支持只承诺用户前台启动或系统允许的短时后台处理，不承诺长期后台全流量代理。

## 9. RTOS 手表后续方案

如果后续手表不是 Android/Wear OS，而是 NuttX、FreeRTOS 等 RTOS，当前 Android MVP 的 `VpnService/TUN + NetGuard JNI` 手表实现不能直接复用。但整体架构仍可保留：`ProxyFrame`、`FrameTransport`、手机端 TCP 代理和 iPhone LE CoC 路线都可以继续使用，必须替换的是手表侧“流量入口”。

RTOS 路线分两档：

- 透明代理模式：RTOS 必须能控制网络栈或网卡驱动，在 IP 层拿到所有出站流量。可通过虚拟 netif、网络驱动 shim、lwIP/NuttX socket hook 或等价机制，把 TCP/UDP 流量转成 `ProxyFrame`。这是最接近 Android VPN 模式的方案，但移植成本最高。
- 应用 SDK 模式：如果无法拦截全系统流量，让手表 App 主动使用代理 SDK 或 socket wrapper 发起网络请求。此模式最容易落地，但不是全局透明代理。

RTOS 适配原则：

- `proxy-core` 的协议规范必须能被 C/C++ 实现，不依赖 Java/Kotlin、Android Binder 或 Android 蓝牙 API。
- 手表侧抽象为 `WatchTrafficSource -> ProxyFrame -> FrameTransport`，其中 `WatchTrafficSource` 在 Android 上是 VPN/TUN/NetGuard，在 RTOS 上是虚拟 netif、socket hook 或 App SDK。
- 蓝牙传输优先复用 `FrameTransport` 语义；RTOS 可实现 LE CoC、BLE GATT 分片、串口、SPI 或厂商链路。
- RTOS 第一阶段只承诺 TCP；UDP、DNS、QUIC 和会话恢复放到后续。
- 如果目标 RTOS 没有可控网络栈或 socket hook，只能选择应用 SDK 模式，不能承诺系统级透明代理。

## 10. 任务清单

### 阶段 0：工程准备

- [ ] 将 `NetGuard-master/` 标记为当前阶段只读上游目录
- [ ] 在仓库根目录新增独立工程/模块：`proxy-core`、`watch-service`、`phone-sdk`、`sample-host`
- [ ] 在仓库根目录新增 `settings.gradle`，只 include 新模块，不 include 或修改 `NetGuard-master`
- [ ] 预留 `ios/phone-ios-sdk/` 作为后续 iPhone LE CoC 实现目录，不纳入 Android Gradle
- [ ] 预留 `rtos/watch-rtos-port/` 作为后续 NuttX/FreeRTOS 手表适配目录，不纳入 Android Gradle
- [ ] 不修改 `NetGuard-master/settings.gradle`、`build.gradle` 或 `app/` 代码
- [ ] 新增模块的 CMake 可直接引用 `NetGuard-master/app/src/main/jni/netguard/` 源文件和头文件
- [ ] 生成根工程时使用本机已缓存的 `Gradle 8.9 + AGP 8.1.1`、`compileSdk 35`、`ndkVersion 25.2.9519653`、`CMake 3.22.1`
- [ ] 不引入需要新下载的 Gradle、AGP、SDK platform、NDK 或 CMake 版本
- [ ] 统一 minSdk、namespace、Java 版本和 AndroidX 配置
- [ ] 增加本地 debug 构建说明，避免 `keystore.properties` 阻塞开发

### 阶段 1：共享协议

- [ ] 定义 `ProxyFrame`、帧类型枚举、编码/解码器
- [ ] 定义平台无关 `FrameTransport` 接口，避免 `proxy-core` 绑定 RFCOMM
- [ ] 增加粘包、拆包、非法长度、未知类型的单元测试
- [ ] 定义 session ID 生成策略，建议使用单调递增 `long`
- [ ] 定义错误码：连接失败、目标不可达、协议错误、蓝牙断开

### 阶段 2：手表端蓝牙服务

- [ ] 实现 `WatchProxyService` 前台服务和通知
- [ ] 实现 `WatchBridgeController.accept()` 循环
- [ ] Android MVP 先实现 `RfcommFrameTransport`
- [ ] 为后续 iPhone 路线预留 `LeCocFrameTransport` 接口和连接状态模型
- [ ] 实现连接断开回调，确保 socket、线程、会话表全部释放
- [ ] 接入 Android 12+ 蓝牙权限：`BLUETOOTH_CONNECT`、`BLUETOOTH_SCAN`

### 阶段 3：本地 SOCKS5 桥

- [ ] 实现 `LocalSocks5Bridge` 监听 `127.0.0.1:<port>`
- [ ] 支持 SOCKS5 no-auth 握手和 TCP CONNECT
- [ ] 将 CONNECT 请求转换为 `ProxyFrame.CONNECT`
- [ ] 将 Socket 输入流转换为 `DATA` 帧
- [ ] 将手机回传 `DATA` 写回本地 SOCKS5 client
- [ ] 在关闭、异常、超时时发送 `CLOSE`

### 阶段 4：手机端 TCP 代理

- [ ] 实现 `PhoneProxyClient` 蓝牙连接与重试
- [ ] 实现 `RemoteTcpSession` 会话表
- [ ] `CONNECT` 后创建真实 `Socket(host, port)`
- [ ] 远端 Socket 读线程回传 `DATA`
- [ ] 任一方向 EOF 或异常时关闭会话并发送 `CLOSE`
- [ ] 增加连接状态回调给宿主 App

### 阶段 5：新增模块接入 NetGuard 能力

- [ ] 在新增 `watch-service` 中实现 VPN host，不直接改 `NetGuard-master` 的 `ServiceSinkhole`
- [ ] 复用或迁移 `ServiceSinkhole`、JNI SOCKS5、TUN 启动相关代码时保留版权和许可证头
- [ ] 对 JNI 优先采用 CMake 外部源码引用；只有需要独立修改时才复制到新增模块
- [ ] 增加 bootstrap 模式：外部启动只启动 `WatchProxyService`
- [ ] 增加内部启动参数，例如 `EXTRA_START_VPN_NOW`
- [ ] 蓝牙连接成功后配置 native SOCKS5 出口到 `127.0.0.1:<localPort>`
- [ ] 蓝牙断开时发送 stop，停止 VPN/TUN 和 native 会话
- [ ] 保持 NetGuard 原有 `onDestroy`、watchdog、通知清理逻辑不被破坏

### 阶段 6：验证

- [ ] 手表端打开普通 HTTP/HTTPS TCP 请求可通过手机联网
- [ ] 手机断开蓝牙后，手表 VPN 停止并恢复默认网络
- [ ] 手机重新连接后，手表 VPN 自动重新激活
- [ ] 大响应体可正确分片传输
- [ ] 连续打开/关闭 100 个 TCP 会话无线程或 socket 泄漏
- [ ] 使用 PCAP、Logcat、蓝牙 HCI Snoop 对比请求路径

### 阶段 7：后续增强

- [ ] UDP 支持：基于 session 超时和 `DATA` 帧转发 UDP payload
- [ ] DNS 感知：复用 `dns.c` 记录域名到 IP 映射
- [ ] SNI 解析：仅用于路由/日志，不解密 TLS
- [ ] 心跳和链路质量统计：RTT、吞吐、断线次数
- [ ] 会话恢复：仅在确认蓝牙重连时序稳定后设计
- [ ] iPhone LE CoC：实现 PSM 发现、L2CAP channel 打开、分片重组和流控
- [ ] RTOS 手表：评估目标系统是否支持虚拟 netif、socket hook 或 App SDK 模式
- [ ] RTOS 手表：用 C/C++ 实现 `ProxyFrame` 编解码和 `FrameTransport`
- [ ] Wi-Fi P2P 或局域网备用隧道评估

## 11. MVP 验收标准

- 手表端 VPN 只在蓝牙连接成功后启动。
- 手机端可代理手表 TCP 流量访问公网。
- 蓝牙断开不会导致手表网络长期不可用。
- 重连后无需重启 App 即可重新建立代理链路。
- 日志能按 session ID 串起手表 SOCKS5、蓝牙帧和手机 TCP Socket。
