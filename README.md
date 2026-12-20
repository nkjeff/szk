# 解冻助手（SZK）

一个面向 Android 11+ 的本机无线 ADB 小工具：通过系统无线调试配对，获取 shell 权限后列出应用，并尝试解除停用/暂停状态再启动应用。

## 使用

1. 在手机设置中开启「开发者选项 → 无线调试」。
2. 打开本应用，点「开始配对」。
3. 在系统无线调试页面点「使用配对码配对设备」。
4. 下拉通知中心，在本应用通知中点「输入六位码」，输入系统显示的 6 位配对码。
5. 配对后应用会自动寻找 ADB 连接端口。若未自动连接，在无线调试设置里关闭再打开无线调试，然后回到应用点「连接/重连」。
6. 显示「ADB 已连接」后，应用列表会自动加载。冻结应用排在前面，点「解冻并打开」。

首次配对完成后，设备会记住此应用的 ADB 公钥；除非在系统中撤销调试授权或忘记已配对设备，通常不需要再次输入配对码。重新启动手机或无线调试服务后，打开应用点「连接/重连」即可重新建立连接。

## 权限与边界

- 只使用 Android 官方无线 ADB 配对流程；6 位配对码由用户从系统设置输入到通知操作中。
- 获得的是 ADB shell（uid 2000），不是 root。
- 解冻动作会尝试执行 cmd package unsuspend、pm unsuspend、pm enable，然后使用 monkey 启动应用。
- 主要处理 Package Manager 层面的「停用/暂停」。部分厂商自有的深度冻结/省电策略不一定能通过标准 ADB 命令解除。
- 默认列出第三方应用，以及已冻结的系统应用；正常系统组件隐藏以减少列表噪音。
- 需要 Android 11（API 30）或更高版本。

## 构建

使用 Android Studio 打开项目，或在安装了 JDK 17、Android SDK Platform 34 和 Build Tools 34.0.0 的环境运行 gradle assembleDebug。生成的 APK 位于 app/build/outputs/apk/debug/app-debug.apk。

GitHub Actions 会在推送到 main 后自动构建 APK，并上传构建产物。

## 开源依赖

ADB 配对/连接协议使用 MuntashirAkon 的 libadb-android。其仓库声明采用 GPL-3.0-or-later 或 Apache-2.0 双许可证。本项目选择按 Apache-2.0 条款使用该库。原始通知配对流程参考 pabloajoinglez/AdbShellTool（MIT），并保留其版权声明，详见 THIRD_PARTY_NOTICES.md。
