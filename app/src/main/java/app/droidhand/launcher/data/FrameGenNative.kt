package app.droidhand.launcher.data

/** JNI 准备库（libdh_fgprep.so）：构建 LSFG 着色器缓存、预生成 NPU 参数。 */
object FrameGenNative {
    init {
        System.loadLibrary("dh_fgprep")
    }

    /** 返回 lsfg::DllStatus（0 = ok）。 */
    external fun nativeBuildCache(dllPath: String, cachePath: String, preferFp16: Boolean): Int

    /** 返回 0 表示 NPU 参数已就绪（或已生成）。 */
    external fun nativePrepareNpu(dspDir: String, paramsDir: String, dllPath: String, w: Int, h: Int): Int

    /** 着色器缓存里是否包含完整的 LSFG 4 模块（决定 model=4 会不会退回 3.1 + NPU）。 */
    external fun nativeCacheHasLsfg4(cachePath: String): Boolean
}
