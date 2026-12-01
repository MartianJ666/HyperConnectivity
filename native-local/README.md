# 本地媒体运行库

妙享桌面的加密视频接收通过 `src/com/xiaomi/mirrorcontrol/` 下的 JNI 接口连接原厂运行库。仓库不分发原厂二进制，也不包含原厂 APK 或反编译输出。

需要使用妙享画面时，请自行准备有权使用的兼容 ARM64 库，放入：

```text
native-local/lib/arm64-v8a/libmirror-jni.so
native-local/lib/arm64-v8a/libmirror-jni-huawei.so
```

对于已验证的特定原库，可在 Windows 上运行 `pwsh -File prepare-media.ps1` 生成华为设备兼容副本。脚本先核对原库 SHA-256 和指令，仅调整该解码器的两处低延迟设置；输入不匹配时会停止。不要把其他版本的库强行套用这些偏移。

未放入运行库时，源码仍可编译并使用文件互传；妙享桌面的视频接收无法工作。当前没有提供通用替代解码器，也未验证其他 ABI。

该目录的二进制文件均由 `.gitignore` 排除，不随源码提交。
