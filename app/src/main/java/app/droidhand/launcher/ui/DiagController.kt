package app.droidhand.launcher.ui

import android.content.Context
import app.droidhand.launcher.data.DeviceDiag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 设备诊断页控制器：采集掌机 + DroidHand 数据，打包上传云端（云上再回传 NAS diag 目录）。 */
internal class DiagController(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val diagUi: DiagUiState,
) {
    var toast: (String) -> Unit = {}

    fun refresh() {
        if (diagUi.loading.value || diagUi.uploading.value) return
        diagUi.loading.value = true
        scope.launch {
            val snap = withContext(Dispatchers.IO) { runCatching { DeviceDiag.collect(ctx) }.getOrNull() }
            diagUi.loading.value = false
            if (snap != null) {
                diagUi.snapshot.value = snap
            } else if (diagUi.status.value.isBlank()) {
                diagUi.status.value = "采集失败，请重试"
            }
        }
    }

    fun setTab(tab: Int) {
        val next = ((tab % DIAG_TAB_COUNT) + DIAG_TAB_COUNT) % DIAG_TAB_COUNT
        if (next == diagUi.tab.value) return
        diagUi.tab.value = next
        if (next == 3) refresh()
    }

    fun switchTab(delta: Int) = setTab(diagUi.tab.value + delta)

    fun upload() {
        if (diagUi.uploading.value) return
        diagUi.uploading.value = true
        diagUi.status.value = "正在采集并上传…"
        toast("正在上传诊断数据…")
        scope.launch {
            val snap = withContext(Dispatchers.IO) { runCatching { DeviceDiag.collect(ctx) }.getOrNull() }
            if (snap == null) {
                diagUi.uploading.value = false
                diagUi.status.value = "采集失败，请重试"
                toast("诊断采集失败")
                return@launch
            }
            diagUi.snapshot.value = snap
            val res = withContext(Dispatchers.IO) { DeviceDiag.upload(ctx, snap) }
            diagUi.uploading.value = false
            if (res.ok) {
                val id = res.id.orEmpty()
                diagUi.status.value = "已上传 · 编号 $id（云端会自动回传 NAS 诊断目录）"
                toast("诊断已上传 · 编号 $id")
            } else {
                val err = res.error ?: "未知错误"
                diagUi.status.value = if (res.savedPath != null) {
                    "上传失败：$err；已保存本地 ${res.savedPath}"
                } else {
                    "上传失败：$err"
                }
                toast("上传失败：$err")
            }
        }
    }
}

internal const val DIAG_TAB_COUNT = 4
internal val DIAG_TAB_TITLES = listOf("掌机数据", "DroidHand 数据", "自检", "行为日志")
