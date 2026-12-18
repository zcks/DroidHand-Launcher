package app.droidhand.launcher.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 动态壁纸（视频壁纸）的运行期状态。放在单例里，是因为壁纸层在页面外层（LauncherRoot）画，
 * 而 Y 键的处理在页面里（AppRoot），两边要共享同一份状态。
 *
 * 三种 Y 状态（对应需求里的按一下 / 两下 / 三下）：
 *   0 = 画面暂停、壁纸音乐继续
 *   1 = 画面播放、壁纸音乐暂停
 *   2 = 画面暂停、壁纸音乐暂停
 * 初始状态：画面播放、音乐播放。
 */
object Wall {
    /** 视频画面是否在播（false = 停在当前帧）。 */
    var videoPlaying by mutableStateOf(true)

    /** 壁纸音乐（视频自带音轨）是否允许播放；是否真的出声还要看背景音乐优先级。 */
    var musicOn by mutableStateOf(true)

    /** Y 键当前处在第几档（-1 = 还没按过，画面/音乐都在放）。 */
    var yStep by mutableStateOf(-1)

    /** 每次回到前台 +1：动态壁纸的播放器据此重建（熄屏/切走会把 surface 收掉，光 pause 恢复不了）。 */
    var rearm by mutableStateOf(0)

    fun onForeground() {
        rearm += 1
    }

    fun cycleY() {
        // 正常 → ①画面停·音乐放 → ②画面放·音乐停 → ③都停 → 回正常（再按一下就是全部恢复）
        yStep = when (yStep) {
            -1 -> 0
            2 -> -1
            else -> yStep + 1
        }
        if (yStep < 0) {
            videoPlaying = true
            musicOn = true
            return
        }
        when (yStep) {
            0 -> {
                videoPlaying = false
                musicOn = true
            }
            1 -> {
                videoPlaying = true
                musicOn = false
            }
            else -> {
                videoPlaying = false
                musicOn = false
            }
        }
    }

    /** 换壁纸 / 恢复默认时归位。 */
    fun reset() {
        yStep = -1
        videoPlaying = true
        musicOn = true
    }
}

/**
 * 背景音乐 / 壁纸音乐的唯一播放器。
 * 规则：背景音乐可用且开着 → 只放背景音乐；否则放壁纸音乐（视频自带音轨）；两路绝不叠加。
 * 视频画面本身一直静音（VideoView 音量 0），所以音频只有这一个来源。
 */
class WallAudio {
    private var bgm: android.media.MediaPlayer? = null
    private var bgmLoaded: String? = null
    private var wp: android.media.MediaPlayer? = null
    private var wpLoaded: String? = null

    fun sync(bgmPath: String?, bgmOn: Boolean, videoPath: String?, musicOn: Boolean) {
        val useBgm = bgmPath != null && bgmOn
        if (useBgm) {
            if (bgmLoaded != bgmPath) {
                stopBgm()
                bgm = open(bgmPath)?.also { bgmLoaded = bgmPath }
            }
            bgm?.let { if (!it.isPlaying) runCatching { it.start() } }
            // 背景音乐在放：壁纸音乐必须停
            wp?.let { if (it.isPlaying) runCatching { it.pause() } }
        } else {
            bgm?.let { if (it.isPlaying) runCatching { it.pause() } }
            if (videoPath != null && musicOn) {
                if (wpLoaded != videoPath) {
                    stopWp()
                    wp = open(videoPath)?.also { wpLoaded = videoPath }
                }
                wp?.let { if (!it.isPlaying) runCatching { it.start() } }
            } else {
                wp?.let { if (it.isPlaying) runCatching { it.pause() } }
            }
        }
    }

    private fun open(path: String): android.media.MediaPlayer? = try {
        android.media.MediaPlayer().apply {
            setDataSource(path)
            isLooping = true
            setVolume(0.85f, 0.85f)
            prepare()
        }
    } catch (e: Exception) {
        null
    }

    private fun stopBgm() {
        bgm?.let { runCatching { it.stop() }; runCatching { it.release() } }
        bgm = null
        bgmLoaded = null
    }

    private fun stopWp() {
        wp?.let { runCatching { it.stop() }; runCatching { it.release() } }
        wp = null
        wpLoaded = null
    }

    fun stopAll() {
        stopBgm()
        stopWp()
    }

    fun release() = stopAll()
}
