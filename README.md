# DSH Kernel Container

把 DSH 引擎跑在**内核级容器**里（Droidspaces / chroot / 任何 Linux 环境），手机上一个不到 4MB 的客户端直接连过去。

不是把 Linux 塞进 APK，而是把手机当**窗口**：

```
┌─────────────────────────────┐
│  DSH Kernel Container       │  < 4MB，无 root，无内置 rootfs
│  ├─ 引擎注册表               │
│  ├─ 5 阶段连接诊断            │
│  └─ 全屏 WebView             │
└────────────┬────────────────┘
             │ host 网络（同一命名空间）
┌────────────┴────────────────┐
│  Droidspaces 容器            │
│  ├─ dsh.service (systemd)   │  引擎常驻，App 死不死都无影响
│  └─ dsh-dock-agent :3081    │  token / 健康信息
└─────────────────────────────┘
```

## 为什么这么做

| 常见做法 | 问题 |
|---|---|
| APK 内置 Debian rootfs | 300MB+ 安装包，1GB+ 占用，必须 Magisk root |
| App 自己拉起引擎进程 | App 被杀引擎就断，要写看门狗、前台服务、日志轮转 |
| 通过 SSH 连远程主机 | 多一层认证，回前台要重连 + 同步，等半天 |

本项目的做法：**引擎交给容器的 systemd 管**，App 只是个带诊断的浏览器壳。

- 不需要 root（容器已经提供内核级环境）
- App 被杀不影响引擎，回前台直接接上
- 装完 3MB，无内置运行时

## 5 阶段连接诊断

连不上时不是一句「网络错误」，而是明确指出卡在哪：

```
✓ 网络可达        2ms
✓ 端口监听        1ms
✓ HTTP 响应      14ms
✓ Token 有效     18ms
◌ 会话就绪
```

失败示例：

```
✓ 网络可达        2ms
✗ 端口监听
  容器未启动，或 dsh 服务已停止
  [重试]  [打开 Droidspaces]
```

## 容器侧准备

在容器里（宿主机有 systemd 的环境）：

```bash
# 1. DSH 引擎
npm i -g --allow-scripts=@deepseek-ai/dsh-subprocess-local,koffi,node-pty,protobufjs @deepseek-ai/dsh
systemctl enable --now dsh        # dsh web --no-open --port 3080

# 2. 本地 agent（提供 token 与健康信息给 App）
#    见 runtime/dsh-dock-agent.js，监听 127.0.0.1:3081
systemctl enable --now dsh-dock-agent
```

`runtime/` 里放的就是这两个 systemd unit 和 agent 脚本。

## 构建

推送到 GitHub 后 Actions 自动出 APK（`.github/workflows/apk.yml`），或用本地 Gradle：

```bash
gradle :app:assembleRelease
```

签名由 `DSHKC_KEYSTORE_PATH` / `DSHKC_STORE_PASSWORD` / `DSHKC_KEY_ALIAS` / `DSHKC_KEY_PASSWORD` 四个环境变量提供，缺省时构建不签名。

## 原创性说明

本项目为解决「DSH 引擎跑在容器里、手机端没有合适客户端」这一问题自行编写。

架构上刻意与同类项目不同：**引擎不在 App 内，App 不做进程管理**——因此没有 rootfs 打包、chroot 启动、su 提权、日志轮转、看门狗这些模块，全部代码量在 1500 行以内。

技术细节上参考了社区公开的踩坑结论（例如 token 需 32 字节 base64url、fake-ip 代理会返回 198.18/198.19 段地址），这些是协议约束与事实，代码实现全部为本项目自有。

## License

MIT
