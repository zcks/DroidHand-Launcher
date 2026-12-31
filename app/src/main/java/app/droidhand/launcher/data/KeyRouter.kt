package app.droidhand.launcher.data

import android.view.KeyEvent

/**
 * 全局按键路由：Activity.dispatchKeyEvent 把按键交给前端的键处理（Compose 的
 * onPreviewKeyEvent 依赖焦点，侧边栏/弹层打开时焦点丢失会导致整片按键失灵）。
 * 返回 true 表示已消费。
 */
object KeyRouter {
    @Volatile
    var handler: ((KeyEvent) -> Boolean)? = null

    /**
     * Root 门禁页的按键拦截：门禁未通过时优先于 [handler] 处理，吞掉全部按键
     * （A/Enter=重新检测，B/Back=退出）。为 null 表示不在门禁页。
     */
    @Volatile
    var gate: ((KeyEvent) -> Boolean)? = null

    /**
     * 短按 HOME（<500ms）的回调：按 HOME 退出快速设置。
     * 面板没开时前端忽略它，HOME 该回主页还是回主页（监听不吞系统事件）。
     */
    @Volatile
    var homeShortPress: (() -> Unit)? = null

    /** 全局快速设置面板里点「系统设置」：请求启动器前端跳到设置页（前端组合在时直接调用）。 */
    @Volatile
    var openSettings: (() -> Unit)? = null

    /** 前端组合还没装好时先记下「要打开设置页」，AppRoot 起来后消费。 */
    @Volatile
    var pendingOpenSettings: Boolean = false

    /** Activity 失焦/暂停时清掉按键长按与按下状态，避免丢 KeyUp 后一直连发。 */
    @Volatile
    var resetInput: (() -> Unit)? = null

    /** 1.0.285：Activity 回到前台时通知前端（静默重扫游戏库，宿主里新 build 的游戏立刻出现）。 */
    @Volatile
    var onForeground: (() -> Unit)? = null

    /** 从宿主/游戏回到启动器前台时通知前端：主页焦点回到最左边第一张卡片。 */
    @Volatile
    var onReturnedFromGame: (() -> Unit)? = null

    /**
     * 界面的键处理是否已经装过一次。装过一次之后 handler 又变回 null，说明组合被销毁
     * 或旧组合的 onDispose 晚到了——MainActivity 据此确认后重建界面兜底。
     */
    @Volatile
    var armed: Boolean = false
}
