# 详细设计：Android/Wear + Android Phone MVP

## 1. 设计边界

第一阶段实现 Android/Wear 手表 + Android 手机，传输使用 RFCOMM，协议使用 Stream mode。RTOS、iPhone LE CoC、Packet mode、UDP 和会话恢复只保留扩展点。

## 2. proxy-core 详细设计

### ProxyFrame

```java
public final class ProxyFrame {
    public final int version;
    public final FrameType type;
    public final int flags;
    public final long sessionId;
    public final long sequence;
    public final byte[] payload;
}
```

要求：

- `payload` 不可为 null，空 payload 使用 `byte[0]`。
- `sessionId == 0` 只允许用于 `HELLO/HELLO_ACK/PING/PONG`。
- `sequence` 按 session 单调递增。

### FrameCodec

职责：

- `encode(ProxyFrame frame, OutputStream out)`
- `decode(InputStream in)`
- 校验 magic、version、headerLength、payloadLength。
- 对输入流短读进行循环读取。

异常：

- `FrameParseException`
- `FrameSizeException`
- `UnsupportedVersionException`

### FrameTransport

```java
public interface FrameTransport extends Closeable {
    void start(FrameHandler handler);
    void send(ProxyFrame frame) throws IOException;
    boolean isOpen();
}
```

`FrameHandler`：

```java
void onFrame(ProxyFrame frame);
void onClosed(Throwable cause);
```

实现必须保证同一 transport 上的 `send()` 串行写入。

## 3. watch-service 详细设计

### WatchProxyService

前台服务，职责：

- 创建通知。
- 启动 `WatchBridgeController`。
- 在 transport connected 时启动 `LocalSocks5Bridge` 和 `WatchVpnHost`。
- 在 disconnected 时关闭 SOCKS5、VPN、所有 session。

状态：

```text
STOPPED
LISTENING
CONNECTED
VPN_STARTING
VPN_RUNNING
STOPPING
```

### WatchBridgeController

职责：

- 创建 `BluetoothServerSocket`。
- 在后台线程阻塞 `accept()`。
- 成功后包装为 `RfcommFrameTransport`。
- 断开后回到 accept 循环。

线程：

- `AcceptThread`：只负责 accept。
- `FrameReadThread`：由 transport 持有。
- `FrameWriteExecutor`：单线程写帧。

### RfcommFrameTransport

输入：

- `BluetoothSocket`
- `FrameCodec`

职责：

- 从 socket input stream decode frame。
- 将 send 请求排队到单线程 writer。
- socket EOF、IOException 或协议错误时触发 `onClosed()`。

关闭顺序：

1. 标记 closed。
2. 停止 reader。
3. 清空 writer queue。
4. 关闭 input/output/socket。
5. 回调 `onClosed()`，只回调一次。

### LocalSocks5Bridge

职责：

- 监听 `127.0.0.1:<localPort>`。
- 支持 SOCKS5 no-auth。
- 支持 TCP CONNECT。
- 为每个 accepted socket 创建 `LocalSocksSession`。

限制：

- 第一阶段不支持 UDP ASSOCIATE。
- 第一阶段不支持用户名密码认证。
- 最大并发 session 默认 64，可配置。

### LocalSocksSession

流程：

1. 读取 SOCKS5 greeting。
2. 回复 no-auth。
3. 读取 CONNECT host/port。
4. 分配 sessionId。
5. 发送 `CONNECT` frame。
6. 等待 `CONNECT_OK` 或 `CONNECT_FAIL`。
7. 成功后启动 socket-to-frame reader。
8. 收到远端 `DATA` 时写回本地 socket。
9. 任一方向 EOF 时发送 `CLOSE` 并清理。

超时：

- SOCKS5 握手：10 秒。
- CONNECT 响应：15 秒。
- 空闲 session：第一阶段默认不主动关闭，依赖 TCP EOF 和 transport 断开。

### WatchVpnHost

职责：

- 请求/检查 VPN 授权。
- 建立 TUN。
- 配置 NetGuard JNI socks5 出口为 `127.0.0.1:<localPort>`。
- 启动 native run loop。
- 停止时关闭 TUN 和 native context。

实现约束：

- 不修改 `NetGuard-master/`。
- CMake 直接引用 NetGuard JNI 源文件。
- 如需新增 JNI 方法，放在 `watch-service/src/main/cpp/native_adapter.c`。

## 4. phone-sdk 详细设计

### PhoneProxyClient

公开 API：

```java
void start(BluetoothDevice device, PhoneProxyListener listener);
void stop();
boolean isRunning();
```

职责：

- 创建 RFCOMM client socket。
- 连接失败后每 5 秒重试。
- 连接成功后创建 `RfcommFrameTransport`。
- 处理 HELLO handshake。
- 将 frames 分发给 `RemoteTcpSessionManager`。

状态：

```text
STOPPED
CONNECTING
CONNECTED
RETRY_WAIT
STOPPING
```

### RemoteTcpSessionManager

职责：

- 维护 `Map<Long, RemoteTcpSession>`。
- 处理 `CONNECT`、`DATA`、`CLOSE`。
- transport 断开时关闭全部 session。
- 限制最大 session 数，默认 64。

异常策略：

- CONNECT 失败发送 `CONNECT_FAIL`。
- 已关闭 session 收到 DATA，发送 `CLOSE(PROTOCOL_ERROR)`。
- transport 关闭时不再发送 frame，只清理本地 socket。

### RemoteTcpSession

流程：

1. 根据 CONNECT payload 创建 `Socket`。
2. 设置 connect timeout 15 秒。
3. 成功发送 `CONNECT_OK`。
4. 启动 remote socket reader。
5. 从手机 socket 读取数据后发送 `DATA`。
6. 收到 watch `DATA` 后写入手机 socket。
7. EOF 或异常时发送 `CLOSE`。

线程：

- 每个 session 一个 reader task。
- 写 socket 操作在 session 内串行化。
- 后续可替换为 NIO selector；第一阶段优先简单可靠。

## 5. sample-host 详细设计

页面能力：

- 显示已配对蓝牙设备。
- 选择目标手表。
- Start/Stop proxy。
- 显示状态：connecting、connected、retrying、stopped。
- 显示 active sessions、last error、bytes in/out。

sample-host 只用于调试，不承诺产品 UI。

## 6. 资源清理

必须满足：

- service stop 关闭 transport、SOCKS bridge、VPN host。
- transport close 关闭全部 sessions。
- session close 幂等。
- writer 线程退出前不再接受新 frame。
- native context 停止后不可重复使用。

## 7. 测试计划

proxy-core 单元测试：

- frame encode/decode round trip。
- short read。
- invalid magic。
- oversized payload。
- unknown type。

watch-service 本地测试：

- SOCKS5 greeting。
- CONNECT payload 编码。
- LocalSocksSession close 幂等。

phone-sdk 本地测试：

- CONNECT 创建 socket 失败时返回 CONNECT_FAIL。
- DATA 转发顺序。
- CLOSE 清理 session map。

设备验证：

- 手表端启动后未连接蓝牙时不启动 VPN。
- 手机连接后手表 VPN 启动。
- 浏览 HTTP/HTTPS 可通过手机访问。
- 断开蓝牙后 VPN 停止。
- 重连后新连接可用。
- 连续 100 个短 TCP 会话无线程和 socket 泄漏。

## 8. 第一阶段不做

- UDP ASSOCIATE。
- Packet mode。
- iPhone LE CoC。
- RTOS watch port。
- 断线后 TCP 会话恢复。
- 加密应用层 payload。
- 复杂 UI。
