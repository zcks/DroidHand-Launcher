package app.droidhand.launcher.ui

import androidx.compose.ui.unit.fontscaling.FontScaleConverter

/**
 * 让 sp 按线性放大。
 *
 * Compose 1.7 里 sp→dp 走 FontScaling 的默认实现：fontScale ≥ 1.03 时认为系统开了
 * Android 14 的「非线性字体缩放」，改用 FontScaleConverterFactory 里的换算表。
 * 那张表是按系统小/大字号曲线生成的，对 30sp 以上几乎返回原值——于是设置里把「字体缩放」
 * 调到 115%，量出来 41sp 还是 41dp，只有调小（<1.03 走线性分支）才有反应。
 *
 * 这里在启动时往那张表里补上我们自己档位的线性换算器（sp × 比例），文本引擎查表时就会
 * 拿到线性的结果。整段用反射包住：Compose 内部结构变了也只是退化成原来的行为，不会崩。
 */
object FontScaleLinear {

    /** 与设置里 SCALE_STEPS 中大于 1 的档位保持一致。 */
    private val SCALES = floatArrayOf(1.05f, 1.10f, 1.15f)

    fun install() {
        try {
            val factory = Class.forName(
                "androidx.compose.ui.unit.fontscaling.FontScaleConverterFactory"
            )
            val instance = factory.getField("INSTANCE").get(null)
            val field = factory.getDeclaredField("sLookupTables").apply { isAccessible = true }

            var tables = field.get(instance)
            if (tables == null) {
                tables = Class.forName("androidx.collection.SparseArrayCompat")
                    .getConstructor().newInstance()
                field.set(instance, tables)
            }
            val put = tables.javaClass.getMethod(
                "put", Int::class.javaPrimitiveType, Any::class.java
            )
            for (s in SCALES) {
                // 表的 key 是 (fontScale * 100) 四舍五入，见 FontScaleConverterFactory.getKey()
                put.invoke(tables, Math.round(s * 100f), Linear(s))
            }
        } catch (_: Throwable) {
            // 反射不到就算了，保持 Compose 原行为（大字号的档位会退化成几乎不变）
        }
    }

    private class Linear(private val scale: Float) : FontScaleConverter {
        override fun convertDpToSp(dp: Float): Float = dp / scale
        override fun convertSpToDp(sp: Float): Float = sp * scale
    }
}
