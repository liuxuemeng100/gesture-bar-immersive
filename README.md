# 小白条沉浸适配 (Gesture Bar Immersive)

通用版 LSPosed 模块：作用域里勾选哪个 App，就对哪个 App 做小白条（手势导航条）沉浸适配。不适配的 App 单独反馈、单独修。

当前版本：**v2.4.025**（libxposed API 102）

## 功能

三种全局模式（模块设置页切换）：

1. **全面沉浸** — 内容铺满到屏幕底部，小白条浮在底栏上
2. **全面沉浸 + 隐藏小白条** — 小白条平时不显示、上滑短暂出现，不遮挡底栏文字
3. **全面沉浸 + 抬高内容** — 底栏上移避开小白条，下方区域填充颜色：
   - 动态取色：页面变更（布局/滚动停下）时事件触发采样最接近小白条位置的颜色，不做定时轮询
   - 手动填色：适配状态里每个 App 可单独设手动色（图片取色器/十六进制），优先级高于动态取色，清除后恢复动态

其他：

- 适配状态验证：hook 在 App 里真正执行后回模块报到，设置页显示「LSPosed 服务已连接/无法连接」和每个 App 的已生效/无法生效
- 图片取色器：选 App 截图，双指/按钮缩放，拖动十字指示器取色，色值自动填入
- 桌面图标可隐藏（右上角三点菜单），需要时从 LSPosed 打开设置
- 模式与手动色通过模块自带 Provider 读取，不依赖 LSPosed 服务连接同步

## 使用

1. 安装 APK，在 LSPosed 里启用模块
2. 作用域勾选要适配的 App（如哔哩哔哩）
3. 强停重开目标 App 生效；改完模式同样需要强停重开

## 构建

手工构建（无 Gradle）：`bash build.sh`，使用 aapt2 + javac + d8 + apksigner。

注意：本仓库只包含文本源码。以下二进制文件未入库，构建前需自行补齐：

- `libxposed/`：libxposed API/service 102.0.0 的 aar 及解出的 `classes.jar`（`api-aar/`、`svc-aar/`），可从 libxposed 官方发布获取
- `app/src/main/res/mipmap-*/ic_launcher.png`：启动图标（任意 PNG 替换即可）
- 环境路径用环境变量指定：`JAVA_HOME`（JDK 17+）、`ANDROID_HOME`（含 build-tools 36.0.0 与 platforms/android-37.2，可用 `BUILD_TOOLS`/`ANDROID_JAR` 单独覆盖）、`KEYSTORE` 与 `KS_PASS`/`KEY_PASS`（签名，默认密码 `android`）

## 说明

- 包名 `com.lsp.gesturebar`，日志 tag `GestureBarImmersive`
- 只填导航栏那一条区域，不改 App 背景/主题色
- 建议给模块 App 开启自启动：划掉任务卡后模式不再跳回默认（小米/澎湃实测）
