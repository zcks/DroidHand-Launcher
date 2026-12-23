package app.droidhand.launcher.ui

import android.content.Context
import androidx.compose.runtime.MutableState
import app.droidhand.launcher.data.MoonlightList
import app.droidhand.launcher.data.Sfx
import app.droidhand.launcher.data.Slot
import app.droidhand.launcher.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Moonlight / 宿主入口控制器。
 *
 * 设置与 Moonlight 主机列表都通过 StateFlow 的当前值读取，避免 remember 控制器捕获过期快照。
 */
internal class MoonlightController(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val sfx: Sfx,
    private val pageState: MutableState<Page>,
    private val hostUi: HostUiState,
    private val overlays: OverlayUiState,
) {
    private val mlHosts: List<MoonlightList.Host> get() = MoonlightList.hosts.value
    private val settings get() = Store.state.value

    /** 宿主总览页（Dock 手柄图标）。 */
    fun openHostsHub() {
        val hosts = hostUi.hosts.value
        hostUi.hostHubIndex.value = hostUi.hostHubIndex.value.coerceIn(0, hosts.size.coerceAtLeast(0))
        pageState.value = Page.HOSTS
        scope.launch { withContext(Dispatchers.IO) { MoonlightList.probeHosts(ctx) } }
    }

    fun openMoonlightHosts(
        fromHosts: Boolean = true,
        selectUuid: String? = null,
        backTo: Page = if (fromHosts) Page.HOSTS else Page.SETTINGS,
    ) {
        sfx.play(Slot.CONFIRM)
        hostUi.moonBackPage.value = backTo
        val hosts = mlHosts
        if (selectUuid != null) {
            val idx = hosts.indexOfFirst { it.uuid == selectUuid }
            if (idx >= 0) hostUi.moonHostIndex.value = idx
        }
        hostUi.moonHostIndex.value = hostUi.moonHostIndex.value.coerceIn(0, (hosts.size - 1).coerceAtLeast(0))
        hostUi.moonFocus.value = 0
        hostUi.moonActionIndex.value = 0
        pageState.value = Page.MOONLIGHT
        scope.launch { withContext(Dispatchers.IO) { MoonlightList.refresh(ctx) } }
    }

    fun actionsFor(host: MoonlightList.Host?): List<MoonlightAction> {
        val s = settings
        return buildMoonlightActions(
            host = host,
            installed = MoonlightList.isInstalled(ctx),
            homeHidden = host != null && host.key in s.homeHidden,
            remoteUrl = s.remoteWakeUrl,
            remoteToken = s.remoteWakeToken,
        )
    }

    fun runAction(id: String) {
        val hosts = mlHosts
        val host = hosts.getOrNull(
            hostUi.moonHostIndex.value.coerceIn(0, (hosts.size - 1).coerceAtLeast(0))
        )
        when (id) {
            "open_lib" -> {
                if (host == null) return
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { MoonlightList.openLibrary(ctx, host.uuid) }
                    if (!ok) toast(ctx, "打不开 Moonlight 应用库（未安装、未配对或需要 Root 增强）")
                }
            }
            "refresh" -> {
                val h = host
                scope.launch {
                    toast(ctx, withContext(Dispatchers.IO) { MoonlightList.syncOrRefresh(ctx, h) })
                }
            }
            "open_app" -> {
                if (!MoonlightList.openApp(ctx)) toast(ctx, "打不开 Moonlight")
            }
            "wake" -> {
                val h = host ?: return
                val url = settings.remoteWakeUrl
                val token = settings.remoteWakeToken
                scope.launch {
                    val err = withContext(Dispatchers.IO) { MoonlightList.wakeHost(ctx, h.uuid, url, token) }
                    toast(ctx, err ?: "正在唤醒 ${h.label}")
                }
            }
            "rewake" -> {
                val h = host ?: return
                val url = settings.remoteWakeUrl
                val token = settings.remoteWakeToken
                scope.launch {
                    val err = withContext(Dispatchers.IO) { MoonlightList.resendWake(ctx, h.uuid, url, token) }
                    toast(ctx, err ?: "已重发唤醒包")
                }
            }
            "cancel_wake" -> {
                val h = host ?: return
                MoonlightList.cancelWake(h.uuid)
                toast(ctx, "已取消唤醒")
            }
            "toggle_home_host" -> {
                val h = host ?: return
                val hide = h.key !in settings.homeHidden
                Store.update { st ->
                    st.copy(homeHidden = if (hide) (st.homeHidden + h.key).distinct() else st.homeHidden - h.key)
                }
                toast(ctx, if (hide) "已从主页隐藏「${h.label}」" else "已在主页显示「${h.label}」")
            }
            "wake_url" -> {
                overlays.modal.value = OverlayState.Rename(field = "ml_wake_url", draft = settings.remoteWakeUrl)
            }
            "wake_token" -> {
                overlays.modal.value = OverlayState.Rename(field = "ml_wake_token", draft = settings.remoteWakeToken)
            }
            "test_wake" -> {
                val h = host
                scope.launch {
                    val err = withContext(Dispatchers.IO) {
                        MoonlightList.testRemoteWake(ctx, settings.remoteWakeUrl, settings.remoteWakeToken, h?.mac)
                    }
                    toast(ctx, err ?: "远程唤醒请求已发送")
                }
            }
        }
    }
}