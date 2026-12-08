# 构建 HV桌面

## Windows、Linux 和 macOS

使用 JDK 17，在 Android SDK Manager 中安装 Android SDK Platform 35 和 Android SDK Build-Tools 36.0.0。用 Android Studio 打开项目，或在配置了 `ANDROID_HOME` 的终端进入项目根目录。项目自带 Gradle 9.1.0 Wrapper，首次构建需要联网下载依赖。

Windows PowerShell：

```powershell
.\gradlew.bat :app:assembleDebug
```

Linux 或 macOS：

```sh
./gradlew :app:assembleDebug
```

默认从 Google Maven、Maven Central 和 Gradle Plugin Portal 解析依赖。Android Gradle Plugin 自动选择当前平台的 AAPT2。调试安装包生成在 `app/build/outputs/apk/debug/app-debug.apk`。

## Android 手机上使用 ARM64 Proot

`setup_android_env.sh` 是给 ARM64 Proot 环境准备的可选工具。若现有环境已安装 JDK 和 Android SDK，可以显式使用随源码提供的 ARM64 AAPT2。从项目根目录运行：

```sh
chmod +x tools/aapt2/aapt2-arm64-v8a
./gradlew -Pandroid.aapt2FromMavenOverride="$PWD/tools/aapt2/aapt2-arm64-v8a" :app:assembleDebug
```

若需使用阿里云镜像源，可在构建命令中添加 `-PuseBuildMirror=true`。该选项仅影响依赖下载来源。
