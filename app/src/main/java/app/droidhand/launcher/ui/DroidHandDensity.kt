package app.droidhand.launcher.ui

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType

/**
 * 整个界面用的密度：1dp = 1 设计像素，字号再乘设置里的「字体缩放」。
 *
 * 不能用 `Density(density, fontScale)`：Compose 1.7 起 fontScale ≥ 1.03 会切到 Android 14 的
 * 非线性字体缩放，走一张换算表，大字号（30sp 以上）几乎不放大——设置里调到 115%，设置页标题
 * 量出来还是 41dp，用户看到的就是「字体缩放只有调小有效」。这里自己实现 Density，sp→dp 一律
 * 线性乘 fontScale，和「字体缩放」这个开关的字面意思一致。
 */
class DroidHandDensity(
    private val d: Float,
    private val fs: Float,
) : Density {
    override val density: Float get() = d
    override val fontScale: Float get() = fs

    override fun TextUnit.toDp(): Dp {
        if (type != TextUnitType.Sp) throw IllegalStateException("Only Sp can convert to Px")
        return Dp(value * fs)
    }

    override fun TextUnit.toPx(): Float = toDp().value * d

    override fun equals(other: Any?): Boolean =
        other is DroidHandDensity && other.d == d && other.fs == fs

    override fun hashCode(): Int = d.hashCode() * 31 + fs.hashCode()
}
