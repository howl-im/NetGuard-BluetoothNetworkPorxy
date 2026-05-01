# 模块设计：Android/Wear 蓝牙代理网关 MVP

## 1. 目录布局

```text
NetGuard-BluetoothNetworkPorxy/
  NetGuard-master/              # 只读上游源码
  proxy-core/                   # Java library, transport-neutral
  watch-service/                # Android library/app component for watch
  phone-sdk/                    # Android library for phone host app
  sample-host/                  # Android phone sample app
  docs/
  settings.gradle
  build.gradle
  gradle.properties
```

根目录 Gradle 工程只 include 新模块：

```groovy
include ':proxy-core', ':watch-service', ':phone-sdk', ':sample-host'
```

不要 include 或修改 `NetGuard-master/settings.gradle`。

## 2. 依赖关系

```text
sample-host -> phone-sdk -> proxy-core
watch-service -> proxy-core
watch-service -> NetGuard JNI sources via CMake path reference
```

`proxy-core` 不能依赖 Android 蓝牙、VPN、UI 或 JNI。`phone-sdk` 不能依赖 `watch-service`。`watch-service` 不能依赖 `phone-sdk`。

## 3. proxy-core

Namespace/package：`com.netguard.bluetooth.proxy.core`

职责：

- 定义 `ProxyFrame` 数据模型。
- 定义 `FrameType`、`CloseReason`、`ProxyError`。
- 实现 `FrameCodec` 二进制编解码。
- 定义 `FrameTransport` 接口。
- 提供 session ID 生成器和帧大小限制常量。

不做：

- 不使用 Android `BluetoothSocket`。
- 不使用 `VpnService`。
- 不创建真实网络 `Socket`。
- 不引用 NetGuard JNI。

## 4. watch-service

Namespace/package：`com.netguard.bluetooth.proxy.watch`

职责：

- 作为手表端前台服务运行。
- 监听 RFCOMM 连接。
- 管理蓝牙连接生命周期。
- 运行本地 SOCKS5 bridge。
- 启动/停止 VPN host。
- 通过 CMake 引用 NetGuard JNI 源码。

建议包结构：

```text
com.netguard.bluetooth.proxy.watch.service
com.netguard.bluetooth.proxy.watch.bluetooth
com.netguard.bluetooth.proxy.watch.socks
com.netguard.bluetooth.proxy.watch.vpn
com.netguard.bluetooth.proxy.watch.nativebridge
```

关键类：

- `WatchProxyService`
- `WatchBridgeController`
- `RfcommServer`
- `RfcommFrameTransport`
- `LocalSocks5Bridge`
- `LocalSocksSession`
- `WatchVpnHost`
- `NetGuardNative`

## 5. phone-sdk

Namespace/package：`com.netguard.bluetooth.proxy.phone`

职责：

- 主动连接手表 RFCOMM 服务。
- 维护 RFCOMM transport。
- 接收 `CONNECT/DATA/CLOSE`。
- 为每个 session 创建真实 TCP Socket。
- 向宿主 App 暴露连接状态。

建议包结构：

```text
com.netguard.bluetooth.proxy.phone.client
com.netguard.bluetooth.proxy.phone.bluetooth
com.netguard.bluetooth.proxy.phone.tcp
```

关键类：

- `PhoneProxyClient`
- `PhoneProxyConfig`
- `PhoneProxyListener`
- `RfcommClient`
- `RfcommFrameTransport`
- `RemoteTcpSessionManager`
- `RemoteTcpSession`

## 6. sample-host

Namespace/package：`com.netguard.bluetooth.proxy.sample`

职责：

- 提供最小 Android 手机宿主 App。
- 请求蓝牙权限。
- 列出已配对设备。
- 启动/停止 `PhoneProxyClient`。
- 展示连接状态、session 数、错误信息。

第一阶段不做复杂 UI，只做调试可用。

## 7. CMake/JNI 集成

`watch-service/src/main/cpp/CMakeLists.txt` 可以直接引用 NetGuard JNI：

```cmake
set(NETGUARD_JNI_DIR
    ${CMAKE_CURRENT_LIST_DIR}/../../../../NetGuard-master/app/src/main/jni/netguard)

add_library(netguard-proxy SHARED
    ${NETGUARD_JNI_DIR}/netguard.c
    ${NETGUARD_JNI_DIR}/session.c
    ${NETGUARD_JNI_DIR}/ip.c
    ${NETGUARD_JNI_DIR}/tcp.c
    ${NETGUARD_JNI_DIR}/udp.c
    ${NETGUARD_JNI_DIR}/icmp.c
    ${NETGUARD_JNI_DIR}/dns.c
    ${NETGUARD_JNI_DIR}/dhcp.c
    ${NETGUARD_JNI_DIR}/pcap.c
    ${NETGUARD_JNI_DIR}/tls.c
    ${NETGUARD_JNI_DIR}/util.c
    native_adapter.c)

include_directories(${NETGUARD_JNI_DIR})
```

如果需要改变 native 行为，优先在 `native_adapter.c` 中做适配，不直接改 `NetGuard-master` 文件。

## 8. Android 权限

watch-service：

- `android.permission.BLUETOOTH_CONNECT`
- `android.permission.BLUETOOTH_SCAN`，如需要发现设备
- `android.permission.FOREGROUND_SERVICE`
- `android.permission.POST_NOTIFICATIONS`，Android 13+
- VPN 用户授权，由 `VpnService.prepare()` 触发

sample-host/phone-sdk：

- `android.permission.BLUETOOTH_CONNECT`
- `android.permission.BLUETOOTH_SCAN`
- `android.permission.INTERNET`

## 9. 构建基线

- Gradle wrapper：8.9
- Android Gradle Plugin：8.1.1
- compileSdk：35
- targetSdk：35
- minSdk：22
- Java：1.8 source/target for Android modules
- NDK：25.2.9519653
- CMake：3.22.1
