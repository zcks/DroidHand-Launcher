"""生成 DroidHand 自带音效（纯正弦/包络合成，原创，GPL-3.0）。

音色目标：柔和、温暖、不刺耳（类似掌机 UI 的软木/木琴质感）：
  * 只用低中频（主音 260-660 Hz），高次泛音很轻
  * 起音软（6-18 ms），指数衰减平滑，尾部 30 ms 线性淡出
  * 整体过一个一阶低通（约 2.2 kHz），去掉尖亮的高频
用法：python3 tools/make_sfx_own.py app/src/main/res/raw
不使用任何第三方素材。
"""
import math, os, struct, sys, wave

RATE = 44100


def lowpass(samples, cutoff=2200.0):
    a = 1.0 - math.exp(-2.0 * math.pi * cutoff / RATE)
    y = 0.0
    out = []
    for x in samples:
        y += a * (x - y)
        out.append(y)
    return out


def write_wav(path, samples, peak=0.62):
    samples = lowpass(samples)
    pk = max(abs(x) for x in samples) or 1.0
    k = peak * 32767.0 / pk
    data = b"".join(struct.pack("<h", max(-32768, min(32767, int(x * k)))) for x in samples)
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(data)


def env(t, dur, attack=0.010, decay=3.5):
    if t < 0 or t > dur:
        return 0.0
    a = min(1.0, t / attack) if attack > 0 else 1.0
    d = math.exp(-decay * (t / dur))
    tail = min(1.0, (dur - t) / 0.030)
    return a * d * tail


def soft_note(freq, dur, decay=3.5, attack=0.010, harm=0.10):
    """温暖的软音色：基频为主 + 很轻的 2 次泛音，尾部平滑。"""
    out = []
    for i in range(int(dur * RATE)):
        t = i / RATE
        e = env(t, dur, attack, decay)
        s = (math.sin(2 * math.pi * freq * t)
             + harm * math.sin(2 * math.pi * freq * 2.0 * t) * math.exp(-t * 14)
             + 0.03 * math.sin(2 * math.pi * freq * 3.0 * t) * math.exp(-t * 22))
        out.append(s * e)
    return out


def mix(tracks, dur):
    out = [0.0] * int(dur * RATE)
    for start, sig in tracks:
        s0 = int(start * RATE)
        for i, v in enumerate(sig):
            j = s0 + i
            if j < len(out):
                out[j] += v
    return out


def main():
    outdir = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/res/raw"
    os.makedirs(outdir, exist_ok=True)

    # move：很轻的软木"嗒"（约 420 Hz，短促、起音柔）
    dur = 0.08
    out = []
    for i in range(int(dur * RATE)):
        t = i / RATE
        f = 430.0 - 40.0 * (t / dur)
        e = env(t, dur, 0.006, 4.5)
        out.append((math.sin(2 * math.pi * f * t)
                    + 0.08 * math.sin(2 * math.pi * f * 2 * t)) * e)
    write_wav(os.path.join(outdir, "sfx_move.wav"), out, peak=0.42)

    # confirm：温暖的上行二音（C5 -> E5），木琴感、起音软
    out = mix([
        (0.0, soft_note(523.25, 0.16, decay=4.0, attack=0.010)),
        (0.075, soft_note(659.25, 0.22, decay=3.4, attack=0.012)),
    ], 0.30)
    write_wav(os.path.join(outdir, "sfx_confirm.wav"), out, peak=0.70)

    # back：柔和的下行二音（A4 -> E4）
    out = mix([
        (0.0, soft_note(440.00, 0.13, decay=4.2, attack=0.010)),
        (0.065, soft_note(329.63, 0.19, decay=3.8, attack=0.012)),
    ], 0.25)
    write_wav(os.path.join(outdir, "sfx_back.wav"), out, peak=0.58)

    # launch：缓慢上行琶音（C4-E4-G4-C5），软起音 + 低通，不尖不炸
    seq = [
        (261.63, 0.00, 0.22, 3.2),
        (329.63, 0.09, 0.24, 3.2),
        (392.00, 0.18, 0.26, 3.2),
        (523.25, 0.27, 0.34, 2.8),
    ]
    out = mix([(st, soft_note(f, d, decay=dec, attack=0.016, harm=0.08))
               for f, st, d, dec in seq], 0.62)
    # 很轻的低音垫底，让声音更"暖"
    for i in range(len(out)):
        t = i / RATE
        out[i] += 0.12 * math.sin(2 * math.pi * 130.81 * t) * math.sin(math.pi * min(1.0, t / 0.62)) * math.exp(-t * 2.6)
    write_wav(os.path.join(outdir, "sfx_launch.wav"), out, peak=0.68)

    # limit：低沉的软碰（150 -> 115 Hz）
    dur = 0.10
    out = []
    for i in range(int(dur * RATE)):
        t = i / RATE
        f = 150.0 - 35.0 * (t / dur)
        e = env(t, dur, 0.006, 4.0)
        out.append((math.sin(2 * math.pi * f * t)
                    + 0.06 * math.sin(2 * math.pi * f * 2 * t)) * e)
    write_wav(os.path.join(outdir, "sfx_limit.wav"), out, peak=0.40)

    print("written to", outdir)


if __name__ == "__main__":
    main()
