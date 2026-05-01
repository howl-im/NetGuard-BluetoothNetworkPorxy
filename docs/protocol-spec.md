# 协议规格：ProxyFrame Stream Mode

## 1. 目标

`ProxyFrame` 是手表和手机之间的传输层无关协议。第一阶段只定义 Stream mode，用于 TCP 字节流代理。协议必须能运行在 Android RFCOMM，后续也能运行在 iPhone LE CoC、BLE GATT 分片或 RTOS 自定义链路上。

## 2. 字节序与版本

- 所有多字节整数使用 big-endian。
- 字符串使用 UTF-8。
- 第一阶段协议版本为 `1`。
- 接收端遇到未知版本必须关闭连接并报告 `PROTOCOL_VERSION_UNSUPPORTED`。

## 3. 帧头

固定头长度为 24 字节：

```text
0   magic          uint16   fixed 0x4E47
2   version        uint8    current 1
3   type           uint8    FrameType
4   flags          uint16   bit flags
6   headerLength   uint16   fixed header + extension header
8   sessionId      uint64   0 for connection-level frames
16  sequence       uint32   monotonically increasing per session
20  payloadLength  uint32   bytes after headerLength
```

`headerLength` 允许后续扩展。第一阶段接收端必须接受 `headerLength == 24`。如果 `headerLength > 24`，可以跳过未知扩展头。

## 4. FrameType

```text
0x01 HELLO
0x02 HELLO_ACK
0x03 CONNECT
0x04 CONNECT_OK
0x05 CONNECT_FAIL
0x06 DATA
0x07 CLOSE
0x08 PING
0x09 PONG
0x0A WINDOW_UPDATE
```

预留但第一阶段不实现：

```text
0x20 IP_PACKET
0x21 PACKET_CLOSE
0x22 LINK_STATUS
```

## 5. 连接握手

RFCOMM socket 建立后，主动连接方发送 `HELLO`。

`HELLO` payload：

```text
minVersion      uint8
maxVersion      uint8
maxFrameSize    uint32
features        uint32
deviceRole      uint8    1=watch, 2=phone
```

`HELLO_ACK` payload：

```text
selectedVersion uint8
maxFrameSize    uint32
features        uint32
```

第一阶段 features：

```text
bit 0 STREAM_MODE
bit 1 WINDOW_UPDATE
bit 2 PING
```

## 6. CONNECT

`CONNECT` 由手表发送给手机，用于建立远端 TCP 连接。

Payload：

```text
addressType     uint8    1=IPv4, 2=IPv6, 3=domain
port            uint16
hostLength      uint16
hostBytes       byte[hostLength]
```

`sessionId` 必须非 0，并在当前 transport 连接内唯一。

## 7. CONNECT_OK

`CONNECT_OK` 由手机发送给手表，表示真实 TCP Socket 已建立。

Payload：

```text
receiveWindow   uint32   available bytes, 0 means default
```

## 8. CONNECT_FAIL

Payload：

```text
errorCode       uint16
messageLength   uint16
message         byte[messageLength]
```

常用错误：

```text
1 DNS_FAILED
2 CONNECT_TIMEOUT
3 CONNECT_REFUSED
4 NETWORK_UNREACHABLE
5 PROTOCOL_ERROR
6 INTERNAL_ERROR
```

## 9. DATA

`DATA` 双向发送 TCP 字节流。

Payload：

```text
bytes           byte[payloadLength]
```

要求：

- `sessionId` 必须引用已 `CONNECT_OK` 的会话。
- 单帧 payload 不得超过协商的 `maxFrameSize - headerLength`。
- 发送端应按读取顺序发送；第一阶段不支持乱序重排。

## 10. CLOSE

`CLOSE` 双向发送，用于关闭 session。

Payload：

```text
reason          uint16
messageLength   uint16
message         byte[messageLength]
```

Close reason：

```text
1 NORMAL
2 LOCAL_EOF
3 REMOTE_EOF
4 TRANSPORT_CLOSED
5 TIMEOUT
6 CONNECT_FAILED
7 PROTOCOL_ERROR
8 INTERNAL_ERROR
```

任一端发送 `CLOSE` 后必须停止发送该 session 的 `DATA`。收到 `CLOSE` 后应关闭本地 socket，并允许重复 CLOSE 幂等处理。

## 11. PING/PONG

`PING` payload：

```text
timestampMillis uint64
```

`PONG` 原样返回 timestamp。第一阶段用于链路保活和 RTT 估计。默认间隔建议 15 秒，连续 3 次超时视为 transport 断开。

## 12. WINDOW_UPDATE

第一阶段可以先不启用。若启用，payload：

```text
availableBytes uint32
```

它用于限制蓝牙链路和 socket 写入缓冲，避免大响应体导致内存增长。

## 13. 错误处理

以下情况必须关闭整个 transport：

- magic 不匹配。
- payloadLength 超过协商上限。
- headerLength 小于 24。
- version 不支持。
- 连续解析失败。

以下情况只关闭单个 session：

- 未知 session 收到 `DATA`。
- CONNECT payload 非法。
- 手机端真实 Socket 建立失败。
- 本地 SOCKS5 session 关闭。

## 14. 日志字段

所有日志必须包含：

- `sessionId`
- `frameType`
- `direction`
- `payloadLength`
- `remoteDevice`
- 错误码或 close reason

禁止默认记录完整 payload，避免泄露用户流量。
