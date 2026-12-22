package app.droidhand.launcher.ui

import androidx.compose.runtime.Composable

/**
 * 手柄按键测试页入口（经典示意图）。
 */
@Composable
fun ControllerScreen(
    pressed: Set<Int>,
    lastCode: Int?,
    onExit: () -> Unit = {},
) {
    ControllerLegacy(pressed, lastCode, onExit)
}