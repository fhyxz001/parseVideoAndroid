# 视频解析助手（Android 原生版）

基于 **Kotlin + Jetpack Compose** 的短视频解析下载工具，可粘贴短视频分享链接，解析出无水印视频、封面、标题与作者信息，并将视频/封面保存到系统相册。支持**视频剪辑下载**：只下载视频中你想要的那一段，省流量省时间。

## 功能总览

| 功能 | 说明 |
|------|------|
| 粘贴并解析 | 读取剪贴板链接，一键解析视频信息 |
| 视频信息展示 | 封面、标题、作者 |
| 视频文件大小 / 时长 | 解析后自动获取，下载前即可查看 |
| 下载清晰度偏好 | 首页可选“画质优先”（默认）或“体积优先”；单一直链时体积优先会本地转码压缩 |
| 下载视频 | 保存到系统相册（DCIM），显示实时进度 |
| **剪辑下载** | 输入开始时间与结束时间，或输入截取时长（分/秒），**只下载所选片段**（无损流复制，不转码） |
| 下载进度 | 下载 / 压缩 / 保存三阶段进度，百分比 + 已下载/总大小 + 动画进度条 |
| 下载封面 | 将封面图片保存到相册（Pictures） |
| 复制标题 / 作者 | 点击标题或作者名一键复制 |
| 自定义服务器 | 支持修改解析服务器地址，可恢复默认 |

## 剪辑下载

解析成功后点击 **剪辑下载**，在剪辑页中直接设置起止范围：

- **开始时间**：时 / 分 / 秒 三个独立输入框，默认 0
- **确定方式 Tab**：
  - **截取时长**：只保留 分 / 秒 输入框，自动计算结束时间
  - **结束时间**：输入 时 / 分 / 秒，自动计算截取时长
- **片段范围**：实时展示实际起止时间与片段长度，超出视频范围时自动收敛并提示
- **预计大小**：按所选时长估算下载体积，确认前心里有数
- **秒开加载**：解析成功即后台预探测视频元数据，进入剪辑页无需等待缩略图加载
- **省流量**：利用 HTTP Range 只下载所选时间段的字节 + 视频元数据（1 小时视频只要其中 10 分钟 ≈ 只下 1/6 的流量）
- **无损输出**：流复制不转码，画质无损失，速度快
- **可取消**：剪辑过程中可随时取消；关闭页面后仍在后台进行，完成会提示

## 下载清晰度偏好

首页输入框下方可配置下载偏好，默认 **画质优先**：

- **画质优先**：有多个清晰度候选时，优先选择分辨率、码率更高的版本
- **体积优先**：优先选择文件更小、码率更低的直链；若解析服务只返回一条直链，下载后在本机转码为 720P 级别 H.264（视频约 1.5 Mbps）再保存

偏好会持久化到本地。解析成功后切换偏好，会自动重新选择下载地址，并同步更新文件大小探测、剪辑探测与后续下载/剪辑使用的地址。

> 说明：解析服务返回多个清晰度候选时，体积优先优先直接下载体积更小的直链，不再本地转码；只返回单个 `video_url` 时，体积优先会先下载原视频再本地压缩。以下情况会保留原视频：原视频已经小于预计压缩体积、HDR / 杜比视界视频、缓存空间不足，或转码失败。剪辑下载始终使用无损流复制，不受该偏好影响。
>
> 多清晰度候选支持 `video_variants` / `video_data` / `videos` / `video_list` / `qualities` / `variants` 等数组，候选字段支持 `url`（或 `video_url` / `play_url` / `download_url`）、`quality` / `label`、`width`、`height`、`bit_rate` / `bitrate`、`size` / `file_size`。

体积优先本地压缩由 AndroidX Media3 Transformer 完成：优先使用系统硬件编解码，输出 H.264 + AAC 的 MP4；缩放目标为横屏 1280×720、竖屏 720×1280，不做放大。

技术细节（面向开发者）：

- 探测阶段仅拉取文件头部/尾部少量字节，解析 `moov` 中的采样表（stts/stss/stsc/stsz/stco/ctts），建立“时间 → 字节偏移”索引
- 起点吸附关键帧保证可独立解码；重建 `ftyp + moov + mdat`（faststart），裁剪采样表并重定位 chunk 偏移
- 若服务器不支持 Range、或遇到分片 MP4（moof）等无法流剪辑的情况，自动降级为“全量下载 + 系统 `MediaExtractor`/`MediaMuxer` 剪切”
- 剪辑核心为纯 Kotlin 实现且带单元测试（合成 MP4 数学校验 + 真实 ffmpeg 生成文件的 ffprobe/全量解码端到端验证）

## 界面

- iOS 风格毛玻璃卡片设计
- 浅色主题，状态栏透明
- 响应式布局，适配手机 / 平板 / 大屏设备

## 环境要求

- JDK 17+
- Android Studio Hedgehog 或更新版本
- Android SDK 34
- 设备 / 模拟器 Android 7.0+（minSdk 24）

## 快速开始

```bash
# 1. 用 Android Studio 打开项目根目录
# 2. 等待 Gradle 同步完成
# 3. 连接设备或启动模拟器，点击 Run 直接运行
```

> **注意**
> 本仓库未提交 `gradle-wrapper.jar`，直接运行 `gradlew` 会失败。
> - 推荐使用 Android Studio 自动处理 Gradle 环境
> - CI 中已通过 `gradle/actions/setup-gradle` 自动安装 Gradle 8.9
> - 如需本地命令行构建，请先自行补齐 `gradle-wrapper.jar` 或安装 Gradle 8.9

## 项目结构

```
app/src/main/java/com/videoparser/app/
├── MainActivity.kt      # Compose UI：主界面、卡片、按钮、进度条、剪辑页、设置弹窗
├── MainViewModel.kt     # 状态管理：解析、下载、剪辑、复制事件
├── VideoApi.kt          # 网络层：解析接口、多清晰度候选提取、OkHttp 客户端
├── VideoQuality.kt      # 下载清晰度偏好与多候选选择逻辑
├── VideoDownloader.kt   # 下载器：视频/封面保存、体积优先压缩编排、进度与文件大小获取
├── VideoCompressor.kt   # Media3 Transformer 本地转码与视频元数据 / HDR 检测
├── VideoCompressionPolicy.kt # 体积优先压缩策略：目标清晰度、体积估算、是否转码（纯 Kotlin）
├── VideoClipper.kt      # 剪辑编排：moov 探测、Range 片段下载、降级剪切
├── Mp4Boxes.kt          # MP4 元数据解析（纯 Kotlin）：box 遍历、采样表、moov 定位
├── Mp4Clipper.kt        # 剪辑核心（纯 Kotlin）：时间规划、容器重建、box 写入
└── SettingsStore.kt     # SharedPreferences：服务器地址与下载清晰度偏好持久化
```

单元测试位于 `app/src/test/`，覆盖剪辑核心的解析/规划/重建数学正确性、清晰度候选选择与体积优先压缩策略；本机装有 ffmpeg 时会额外做真实文件的 ffprobe + 全量解码端到端验证（无 ffmpeg 自动跳过）。

## 使用说明

1. 复制任意短视频分享链接（如抖音、快手等）
2. 打开 App，点击 **粘贴并解析**
3. 在输入框下方选择下载清晰度偏好（默认“画质优先”，可切换“体积优先”）
4. 解析成功后展示封面、标题、作者、视频大小与时长
5. 点击 **下载视频**，查看实时进度
6. 点击 **剪辑下载**，输入开始时间，并选择“截取时长”（分/秒）或“结束时间”来确定片段，点击 **剪辑并下载**
7. 点击封面，可保存封面图；点击标题 / 作者名可复制对应文字

## 服务器与解析服务（重要）

App 本身只负责「解析结果的展示与下载」，**链接解析能力完全来自后端服务**：开源项目 [parse-video-py](https://github.com/wujunwei928/parse-video-py)（MIT 协议，支持抖音、快手、小红书、哔哩哔哩、微博等 25 个视频平台与多个图集平台）。

App 调用的是该服务的这个接口：

```
GET {服务器地址}/video/share/url/parse?url=<短视频分享链接>
```

返回视频直链、封面、标题与作者信息。**因此服务器地址必须是（你自己）部署好的 parse-video-py 服务**，填其他地址无法完成解析。

### 默认服务器

App **不内置任何解析服务器地址**，首次使用时服务器地址为空白，需要先在设置中填写你自己的（或他人提供的）parse-video-py 服务地址后才能解析。

### 自建解析服务（推荐）

为了长期稳定使用，建议自行部署 parse-video-py，然后在 App 里把服务器地址改成自己的部署地址。

**方式一：Docker（最简单）**

```bash
docker pull wujunwei928/parse-video-py
docker run -d -p 8000:8000 wujunwei928/parse-video-py
```

**方式二：本地 / 服务器直接运行**

```bash
git clone https://github.com/wujunwei928/parse-video-py
cd parse-video-py
uv venv && uv pip install -e ".[all]"
uvicorn parse_video_py.web:app --host 0.0.0.0 --port 8000
```

或使用其 CLI：`parse-video-py serve --port 8000`。

**常用可选配置**（parse-video-py 的环境变量）：

| 环境变量 | 说明 |
|----------|------|
| `PARSE_VIDEO_USERNAME` / `PARSE_VIDEO_PASSWORD` | 开启 Basic Auth（不设置则不开启） |
| `PARSE_VIDEO_PROXY` | 服务出站代理，解析境外平台（如 Twitter/X）时有用 |

> 提示：parse-video-py 的解析成功率依赖目标平台的接口策略，如遇个别链接失败，可到该项目 issue 反馈；建议使用 App 内的分享链接而非网页版链接。

### 在 App 中设置服务器

1. 点击首页右上角 **设置**
2. 输入你的服务器地址（需以 `http://` 或 `https://` 开头，例如 `http://192.168.1.100:8000`）
3. 点击 **保存**，地址将持久化到本地

地址未填写时点击解析会提示先设置服务器。

## 权限说明

| 权限 | 用途 |
|------|------|
| `INTERNET` | 访问解析服务器、下载视频与封面 |
| `ACCESS_NETWORK_STATE` | 网络可用性判断（系统常规声明） |
| `ACCESS_WIFI_STATE` | 网络状态（系统常规声明） |
| `WRITE_EXTERNAL_STORAGE` | Android 9 及以下直写 DCIM / Pictures（`maxSdkVersion=28`） |

> Android 10+ 使用 `MediaStore` 写入，无需存储权限。

## 构建

### 本地构建

```bash
gradle :app:assembleDebug
```

需要本机已安装 Gradle 8.9 或补齐 `gradle-wrapper.jar` 后使用：

```bash
./gradlew :app:assembleDebug
```

### CI 构建

项目内置 GitHub Actions 工作流 `.github/workflows/build-release.yml`，只构建和发布 Release APK：

- **普通 push / PR**：构建 Release APK 并上传 artifact（无 Keystore 时自动回退 debug 签名，可直接安装）
- **push main/master（已配置 Keystore secrets）**：按 `app/build.gradle.kts` 的默认版本号发布；该版本首次出现时自动创建 GitHub Release，仅上传 Release APK
- **tag（v1.2.3）**：解码 Keystore，按 tag 版本构建签名 Release APK，创建或更新对应 GitHub Release，仅上传 Release APK

> 自动发布使用的仓库 Secrets：`KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`。未配置 Keystore 时，main / PR 只上传 debug 签名 artifact，不会自动发布 Release；tag 发布需要 Keystore。

## 已知限制

- 普通下载暂不支持取消（剪辑下载已支持取消）
- 体积优先压缩需要本地转码，耗时取决于视频长度与手机性能；HDR / 杜比视界视频会保留原文件
- 体积优先压缩仅作用于普通下载，剪辑下载仍为无损流复制
- 下载暂不支持后台 / 断点续传
- 剪切点按关键帧对齐，起点可能有几秒偏差（无损流复制的固有特性）
- 无下载历史记录
- 暂不支持深色模式
- 暂无 App 内视频预览播放
- 所有 UI 文案为硬编码中文，暂未做 i18n

## 版本

- 当前默认版本：`1.1.0`（versionCode `10100`）
- tag 构建时由 CI 自动解析 `v1.2.3` → versionName `1.2.3`，versionCode `10203`
