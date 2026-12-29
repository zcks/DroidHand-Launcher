# 规则刻意保持最小：只保留代码实际用到的反射点。

# release 被 R8 混淆后，字体缩放的反射补丁会 NoSuchFieldException（debug 正常、release 失效）。
-keep class androidx.compose.ui.unit.fontscaling.** { *; }
-keep class androidx.collection.SparseArrayCompat { *; }

# FileProvider 由 androidx 反射加载
-keep class androidx.core.content.FileProvider { *; }

# 崩溃栈可读性
-keepattributes SourceFile, LineNumberTable

# 前端插帧 JNI 准备库
-keep class app.droidhand.launcher.data.FrameGenNative { *; }
