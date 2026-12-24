package app.droidhand.launcher.ui

import androidx.compose.runtime.Composable

/**
 * 手柄按键测试页入口（RP6 布局示意图）。
 */
@Composable
fun ControllerScreen(
    pressed: Set<Int>,
    lastCode: Int?,
    onExit: () -> Unit = {},
    onCapturedKey: (Int, Boolean) -> Unit = { _, _ -> },
) {
    ControllerLegacy(pressed, lastCode, onExit, onCapturedKey)
}