package app.droidhand.launcher.data

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.media.AudioAttributes
import android.media.SoundPool
import app.droidhand.launcher.R
import java.io.File

/**
 * 主界面的几个音效槽位。前三项是用户可以自己换的音效（设置里的三个格子）；
 * LAUNCH / LIMIT 是固定内置的：一个是按下 A 启动游戏时的长音，一个是光标顶到边界时的轻碰。
 */
enum class Slot { MOVE, CONFIRM, BACK, LAUNCH, LIMIT }

/** 内置音效方案：清透（默认）/ 柔和 / 复古 / 极简 / 电子。全部为 tools/make_sfx_own.py 合成的原创音色。 */
const val SFX_PACK_DEFAULT = "default"
const val SFX_PACK_CLEAR = "clear"
const val SFX_PACK_RETRO = "retro"
const val SFX_PACK_MINIMAL = "minimal"
const val SFX_PACK_ELECTRONIC = "electronic"

/** 新安装/未设置时默认使用的方案：新增的「清透」音效。 */
const val SFX_PACK_INITIAL = SFX_PACK_CLEAR

/** 内置音效方案顺序（设置里循环切换）。 */
val SFX_PACKS = listOf(
    SFX_PACK_DEFAULT, SFX_PACK_CLEAR, SFX_PACK_RETRO, SFX_PACK_MINIMAL, SFX_PACK_ELECTRONIC,
)

/** 方案显示名。 */
fun sfxPackLabel(pack: String): String = when (pack) {
    SFX_PACK_CLEAR -> "清透"
    SFX_PACK_RETRO -> "复古"
    SFX_PACK_MINIMAL -> "极简"
    SFX_PACK_ELECTRONIC -> "电子"
    else -> "柔和"
}

/** 方案短名（用于「内置 · 柔和」这类值文本）。 */
fun sfxPackShortLabel(pack: String): String = sfxPackLabel(pack)

fun nextSfxPack(pack: String): String {
    val i = SFX_PACKS.indexOf(pack)
    return SFX_PACKS[(if (i < 0) 0 else i + 1) % SFX_PACKS.size]
}

/**
 * Plays the user's own ringtones. They are copied into app storage when picked, so a URI that the
 * system stops handing out after a reboot cannot silence the launcher.
 */
class Sfx(private val ctx: Context) {

    private val pool: SoundPool = SoundPool.Builder()
        // 启动音有 0.73 秒，叠上光标音也不该被掐断。
        .setMaxStreams(3)
        .setAudioAttributes(
            AudioAttributes.Builder()
                // 按键音效跟媒体音量走（USAGE_MEDIA = STREAM_MUSIC），不用系统提示音流。
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    private val ids = HashMap<Slot, Int>()
    private var enabled = true
    private var pack = SFX_PACK_DEFAULT

    /** 播放计数：调用方播放过音效后，按键兜底音效不再重复响。 */
    var plays: Int = 0
        private set

    fun reload(s: Settings) {
        enabled = s.sfxOn
        pack = if (s.sfxPack in SFX_PACKS) s.sfxPack else SFX_PACK_DEFAULT
        for (id in ids.values) {
            runCatching { pool.unload(id) }
        }
        ids.clear()
        load(Slot.MOVE, s.sfxMove)
        load(Slot.CONFIRM, s.sfxConfirm)
        load(Slot.BACK, s.sfxBack)
        load(Slot.LAUNCH, null)
        load(Slot.LIMIT, null)
    }

    /**
     * 用户自定义音效优先（设置里选的铃声/音效包）；没选或文件失效时，
     * 回落到 APK 内置的默认音效（res/raw，自绘合成音）——新设备装上即有声。
     */
    private fun load(slot: Slot, path: String?) {
        if (path != null) {
            val f = File(path)
            if (f.isFile) {
                try {
                    ids[slot] = pool.load(f.absolutePath, 1)
                    return
                } catch (e: Exception) {
                    // a codec the pool cannot take falls through to the bundled sound
                }
            }
        }
        val resId = builtinRes(slot)
        try {
            val fd: AssetFileDescriptor = ctx.resources.openRawResourceFd(resId)
            ids[slot] = pool.load(fd, 1)
            fd.close()
        } catch (e: Exception) {
        }
    }

    /** 当前音效方案对应的内置资源；自定义单槽位优先，只在这层回落到方案资源。 */
    private fun builtinRes(slot: Slot): Int = when (pack) {
        SFX_PACK_CLEAR -> when (slot) {
            Slot.MOVE -> R.raw.sfx_clear_move
            Slot.CONFIRM -> R.raw.sfx_clear_confirm
            Slot.BACK -> R.raw.sfx_clear_back
            Slot.LAUNCH -> R.raw.sfx_clear_launch
            Slot.LIMIT -> R.raw.sfx_clear_limit
        }
        SFX_PACK_RETRO -> when (slot) {
            Slot.MOVE -> R.raw.sfx_retro_move
            Slot.CONFIRM -> R.raw.sfx_retro_confirm
            Slot.BACK -> R.raw.sfx_retro_back
            Slot.LAUNCH -> R.raw.sfx_retro_launch
            Slot.LIMIT -> R.raw.sfx_retro_limit
        }
        SFX_PACK_MINIMAL -> when (slot) {
            Slot.MOVE -> R.raw.sfx_minimal_move
            Slot.CONFIRM -> R.raw.sfx_minimal_confirm
            Slot.BACK -> R.raw.sfx_minimal_back
            Slot.LAUNCH -> R.raw.sfx_minimal_launch
            Slot.LIMIT -> R.raw.sfx_minimal_limit
        }
        SFX_PACK_ELECTRONIC -> when (slot) {
            Slot.MOVE -> R.raw.sfx_electronic_move
            Slot.CONFIRM -> R.raw.sfx_electronic_confirm
            Slot.BACK -> R.raw.sfx_electronic_back
            Slot.LAUNCH -> R.raw.sfx_electronic_launch
            Slot.LIMIT -> R.raw.sfx_electronic_limit
        }
        else -> when (slot) {
            Slot.MOVE -> R.raw.sfx_move
            Slot.CONFIRM -> R.raw.sfx_confirm
            Slot.BACK -> R.raw.sfx_back
            Slot.LAUNCH -> R.raw.sfx_launch
            Slot.LIMIT -> R.raw.sfx_limit
        }
    }

    fun play(slot: Slot) {
        plays++
        if (!enabled) return
        val id = ids[slot] ?: return
        // 相对音量已经烘进 wav 里了（焦点轻、确认响），这里只做轻微的统一衰减。
        val vol = when (slot) {
            Slot.MOVE -> 0.85f
            Slot.CONFIRM -> 1f
            Slot.BACK -> 0.9f
            Slot.LAUNCH -> 1f
            Slot.LIMIT -> 0.75f
        }
        try {
            pool.play(id, vol, vol, 1, 0, 1f)
        } catch (e: Exception) {
        }
    }

    fun release() {
        pool.release()
    }
}
