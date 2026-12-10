# 隐私说明

mzxread 以**本地处理**为默认原则：导入的书籍、段落、发音词典、音色与阅读进度都保存在应用私有目录或本地数据库中，不需要账号，也没有广告或统计上报。

## 权限用途

| 权限 | 用途 |
|---|---|
| `INTERNET` | 仅在用户主动下载端侧模型时访问 sherpa-onnx 的 GitHub Release 归档；当前 Position 同步实现为 `PositionSync.Noop`，不会上传阅读位置 |
| `ACCESS_NETWORK_STATE` | 判断下载时的网络状态 |
| `POST_NOTIFICATIONS`（Android 13+） | 显示朗读前台服务通知，便于息屏/切后台后继续控制播放；首次启动会请求，拒绝后仍可朗读但通知栏不可见 |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | 后台持续播放音频 |
| `WAKE_LOCK` | 播放期间防止系统休眠中断朗读 |

## 本地数据

- 书籍原文与解析结果、章节/段落、书签、阅读位置、发音词典、音色配置：应用私有数据库与文件目录。
- 合成音频：按段落缓存于 `filesDir/audio`，按最久未访问淘汰（默认上限 1 GB）；当前删除书籍时数据库索引会级联删除，磁盘 WAV 可能残留，属于已知问题。
- 模型归档与解压文件：`filesDir/models/`，只有用户在书架点击下载时才会产生。

卸载应用即可清除以上全部数据。应用内删除书籍只删除该书的数据库记录。

## 第三方与网络

- 默认构建使用设备系统 TTS，文本与音频不离开设备。
- 启用 `-PenableSherpa=true` 后，端侧推理仍在本机完成；模型下载会直接请求 GitHub Release。
- 可选模型与运行时各有独立许可，尤其 Piper1 运行时为 GPL-3.0，分发前请核对 `docs/adr/0006-on-device-tts-native-app.md` 与模型自带许可文件。

如有隐私相关问题，请通过仓库 Issue 反馈。
