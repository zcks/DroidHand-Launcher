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

    /** 播放计数：调用方播放过音效后，按键兜底音效不再重复响。 */
    var plays: Int = 0
        private set

    fun reload(s: Settings) {
        enabled = s.sfxOn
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
        val resId = when (slot) {
            Slot.MOVE -> R.raw.sfx_move
            Slot.CONFIRM -> R.raw.sfx_confirm
            Slot.BACK -> R.raw.sfx_back
            Slot.LAUNCH -> R.raw.sfx_launch
            Slot.LIMIT -> R.raw.sfx_limit
        }
        try {
            val fd: AssetFileDescriptor = ctx.resources.openRawResourceFd(resId)
            ids[slot] = pool.load(fd, 1)
            fd.close()
        } catch (e: Exception) {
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
