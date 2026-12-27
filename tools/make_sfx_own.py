"""生成 DroidHand 自带音效（纯正弦/包络合成，原创，GPL-3.0）。

内置五套原创音效方案（不采样、不复刻任何主机/系统原版音频）：
  1) 柔和（默认，sfx_*.wav）：温暖、低中频为主（260-660 Hz），像软木/木琴；
  2) 清透（sfx_clear_*.wav）：更明亮干净的玻璃/钟琴质感；
  3) 复古（sfx_retro_*.wav）：8-bit 方波/三角波芯片音，短促怀旧；
  4) 极简（sfx_minimal_*.wav）：很轻的软触/气声，低干扰；
  5) 电子（sfx_electronic_*.wav）：带轻微失谐与扫频的柔和合成器音色。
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


def write_wav(path, samples, peak=0.62, cutoff=2200.0):
    samples = lowpass(samples, cutoff)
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


def glass_note(freq, dur, decay=3.0, attack=0.006, bell=0.18, air=0.05):
    """清透的玻璃/钟琴音色：基频 + 轻 2/3 次泛音 + 极轻高八度泛音，起音干净。"""
    out = []
    n = int(dur * RATE)
    for i in range(n):
        t = i / RATE
        e = env(t, dur, attack, decay)
        s = (
            math.sin(2 * math.pi * freq * t)
            + bell * math.sin(2 * math.pi * freq * 2.0 * t) * math.exp(-t * 11)
            + 0.06 * math.sin(2 * math.pi * freq * 3.0 * t) * math.exp(-t * 18)
            + air * math.sin(2 * math.pi * freq * 4.0 * t) * math.exp(-t * 26)
        )
        out.append(s * e)
    return out


def square_wave(freq, t, duty=0.5):
    phase = (freq * t) % 1.0
    return 1.0 if phase < duty else -1.0


def triangle_wave(freq, t):
    phase = (freq * t) % 1.0
    return 4.0 * abs(phase - 0.5) - 1.0


def saw_wave(freq, t):
    phase = (freq * t) % 1.0
    return 2.0 * phase - 1.0


def retro_note(freq, dur, decay=4.0, attack=0.003, duty=0.5, tri_mix=0.45):
    out = []
    for i in range(int(dur * RATE)):
        t = i / RATE
        e = env(t, dur, attack, decay)
        s = (1.0 - tri_mix) * square_wave(freq, t, duty) + tri_mix * triangle_wave(freq, t)
        out.append(s * 0.55 * e)
    return out


def minimal_tap(freq, dur, decay=5.0, attack=0.004, air=0.06, seed=1):
    """极简方案：软触短音 + 极轻气声瞬态。"""
    import random
    rng = random.Random(seed)
    out = []
    n = int(dur * RATE)
    lp = 0.0
    for i in range(n):
        t = i / RATE
        e = env(t, dur, attack, decay)
        f = freq * (1.0 - 0.06 * (t / max(dur, 1e-6)))
        nz = rng.uniform(-1, 1)
        lp += 0.18 * (nz - lp)
        g = math.sin(2 * math.pi * f * t) + air * lp * math.exp(-t * 60)
        out.append(g * e)
    return out


def synth_note(freq, dur, decay=3.4, attack=0.008, detune=0.006, cutoff_mix=0.0):
    """电子方案：轻微失谐的双 saw + 基频混合，低通后柔和。"""
    out = []
    for i in range(int(dur * RATE)):
        t = i / RATE
        e = env(t, dur, attack, decay)
        s = (0.55 * math.sin(2 * math.pi * freq * t)
             + 0.28 * saw_wave(freq * (1.0 + detune), t)
             + 0.28 * saw_wave(freq * (1.0 - detune), t))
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
    if len(sys.argv) > 1 and sys.argv[1] in ("-h", "--help"):
        print("用法：python3 tools/make_sfx_own.py [输出目录，默认 app/src/main/res/raw]")
        return
    here = os.path.dirname(os.path.abspath(__file__))
    outdir = sys.argv[1] if len(sys.argv) > 1 else os.path.join(here, "..", "app/src/main/res/raw")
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

    # ================= 清透方案（原创，不采样任何原版音频） =================
    # move：轻快短促的软"嘀"（约 900 Hz，快速回落），比默认方案更清亮但不刺耳
    dur = 0.06
    out = []
    for i in range(int(dur * RATE)):
        t = i / RATE
        f = 900.0 - 130.0 * (t / dur)
        e = env(t, dur, 0.004, 5.2)
        out.append((math.sin(2 * math.pi * f * t)
                    + 0.10 * math.sin(2 * math.pi * f * 2.0 * t) * math.exp(-t * 30)) * e)
    write_wav(os.path.join(outdir, "sfx_clear_move.wav"), out, peak=0.38, cutoff=5200.0)

    # confirm：上行清透二音（E5 -> A5），玻璃钟琴感
    out = mix([
        (0.0, glass_note(659.25, 0.13, decay=3.6, attack=0.005, bell=0.16, air=0.04)),
        (0.065, glass_note(880.00, 0.20, decay=3.0, attack=0.006, bell=0.18, air=0.05)),
    ], 0.27)
    write_wav(os.path.join(outdir, "sfx_clear_confirm.wav"), out, peak=0.66, cutoff=5200.0)

    # back：柔和下行二音（D5 -> G4），比 confirm 更轻更短
    out = mix([
        (0.0, glass_note(587.33, 0.11, decay=3.8, attack=0.005, bell=0.14, air=0.03)),
        (0.055, glass_note(392.00, 0.17, decay=3.4, attack=0.007, bell=0.12, air=0.03)),
    ], 0.23)
    write_wav(os.path.join(outdir, "sfx_clear_back.wav"), out, peak=0.50, cutoff=4600.0)

    # launch：清透上行琶音（C5-E5-G5-C6）+ 轻高音闪烁 + 很轻的低音托底
    seq = [
        (523.25, 0.00, 0.18, 3.0),
        (659.25, 0.075, 0.20, 3.0),
        (783.99, 0.150, 0.22, 2.9),
        (1046.50, 0.225, 0.34, 2.7),
    ]
    out = mix([(st, glass_note(f, d, decay=dec, attack=0.009, bell=0.17, air=0.05))
               for f, st, d, dec in seq], 0.58)
    # 一点点高频"空气感"和低频暖垫，保持音量平衡
    for i in range(len(out)):
        t = i / RATE
        p = min(1.0, t / 0.58)
        out[i] += 0.035 * math.sin(2 * math.pi * 2093.0 * t) * math.exp(-t * 9.0) * p
        out[i] += 0.10 * math.sin(2 * math.pi * 130.81 * t) * math.sin(math.pi * p) * math.exp(-t * 2.4)
    write_wav(os.path.join(outdir, "sfx_clear_launch.wav"), out, peak=0.64, cutoff=5000.0)

    # limit：柔和低碰（210 -> 170 Hz），比默认方案更轻、更干净
    dur = 0.08
    out = []
    for i in range(int(dur * RATE)):
        t = i / RATE
        f = 210.0 - 40.0 * (t / dur)
        e = env(t, dur, 0.006, 4.8)
        out.append((math.sin(2 * math.pi * f * t)
                    + 0.05 * math.sin(2 * math.pi * f * 2.0 * t)) * e)
    write_wav(os.path.join(outdir, "sfx_clear_limit.wav"), out, peak=0.36, cutoff=1800.0)

    # ================= 复古方案（8-bit 芯片音，原创） =================
    out = retro_note(659.25, 0.06, decay=5.2, attack=0.002, duty=0.25)
    write_wav(os.path.join(outdir, "sfx_retro_move.wav"), out, peak=0.30, cutoff=4800.0)

    out = mix([
        (0.0, retro_note(659.25, 0.09, decay=4.0, duty=0.5)),
        (0.065, retro_note(880.00, 0.17, decay=3.2, duty=0.5)),
    ], 0.24)
    write_wav(os.path.join(outdir, "sfx_retro_confirm.wav"), out, peak=0.50, cutoff=5000.0)

    out = mix([
        (0.0, retro_note(523.25, 0.08, decay=4.2, duty=0.5)),
        (0.055, retro_note(392.00, 0.15, decay=3.6, duty=0.5)),
    ], 0.21)
    write_wav(os.path.join(outdir, "sfx_retro_back.wav"), out, peak=0.42, cutoff=4600.0)

    seq = [(523.25, 0.00, 0.10), (659.25, 0.05, 0.11), (783.99, 0.10, 0.12),
           (1046.50, 0.15, 0.26)]
    out = mix([(st, retro_note(f, d, decay=3.2, attack=0.003, duty=0.5)) for f, st, d in seq], 0.44)
    write_wav(os.path.join(outdir, "sfx_retro_launch.wav"), out, peak=0.48, cutoff=5000.0)

    out = retro_note(146.83, 0.075, decay=4.6, attack=0.003, duty=0.5, tri_mix=0.3)
    write_wav(os.path.join(outdir, "sfx_retro_limit.wav"), out, peak=0.28, cutoff=3200.0)

    # ================= 极简方案（很轻的软触/气声，刻意低干扰） =================
    out = minimal_tap(560.0, 0.035, decay=6.0, attack=0.003, air=0.05, seed=11)
    write_wav(os.path.join(outdir, "sfx_minimal_move.wav"), out, peak=0.26, cutoff=3600.0)

    out = mix([
        (0.0, minimal_tap(640.0, 0.05, decay=5.2, attack=0.003, air=0.04, seed=12)),
        (0.052, minimal_tap(860.0, 0.11, decay=4.6, attack=0.004, air=0.04, seed=13)),
    ], 0.17)
    write_wav(os.path.join(outdir, "sfx_minimal_confirm.wav"), out, peak=0.38, cutoff=3800.0)

    out = minimal_tap(420.0, 0.085, decay=5.0, attack=0.004, air=0.04, seed=14)
    write_wav(os.path.join(outdir, "sfx_minimal_back.wav"), out, peak=0.30, cutoff=3000.0)

    # launch：很轻的气声上行 + 柔和单音
    dur = 0.36
    out = []
    import random
    rng = random.Random(15)
    lp = 0.0
    for i in range(int(dur * RATE)):
        t = i / RATE
        p = t / dur
        nz = rng.uniform(-1, 1)
        lp += (0.03 + 0.10 * p) * (nz - lp)
        air = lp * math.sin(math.pi * (p ** 0.8)) ** 2 * 0.30
        f = 392.0 + 170.0 * p
        tone = math.sin(2 * math.pi * f * t) * env(t, dur, 0.03, 2.2) * 0.55
        out.append(air + tone)
    write_wav(os.path.join(outdir, "sfx_minimal_launch.wav"), out, peak=0.40, cutoff=3200.0)

    out = minimal_tap(180.0, 0.06, decay=5.5, attack=0.004, air=0.02, seed=16)
    write_wav(os.path.join(outdir, "sfx_minimal_limit.wav"), out, peak=0.26, cutoff=1800.0)

    # ================= 电子方案（柔和合成器，轻微失谐/扫频） =================
    # 短促下滑扫频
    sweep = []
    for i in range(int(0.065 * RATE)):
        t = i / RATE
        f = 740.0 - 150.0 * (t / 0.065)
        sweep.append(math.sin(2 * math.pi * f * t) * env(t, 0.065, 0.004, 4.6))
    write_wav(os.path.join(outdir, "sfx_electronic_move.wav"), sweep, peak=0.30, cutoff=3800.0)

    out = mix([
        (0.0, synth_note(440.00, 0.11, decay=3.8, attack=0.006)),
        (0.065, synth_note(659.25, 0.21, decay=3.0, attack=0.008)),
    ], 0.27)
    write_wav(os.path.join(outdir, "sfx_electronic_confirm.wav"), out, peak=0.48, cutoff=3200.0)

    dur = 0.19
    out = []
    for i in range(int(dur * RATE)):
        t = i / RATE
        p = t / dur
        f = 560.0 - 230.0 * p
        e = env(t, dur, 0.006, 3.6)
        s = (0.6 * math.sin(2 * math.pi * f * t)
             + 0.25 * saw_wave(f * 0.997, t)
             + 0.25 * saw_wave(f * 1.003, t))
        out.append(s * e)
    write_wav(os.path.join(outdir, "sfx_electronic_back.wav"), out, peak=0.38, cutoff=2800.0)

    # launch：上行扫频 + 柔和和弦垫底
    dur = 0.56
    out = []
    for i in range(int(dur * RATE)):
        t = i / RATE
        p = min(1.0, t / dur)
        f = 185.0 + 360.0 * (p ** 1.4)
        e = env(t, dur, 0.02, 2.4)
        s = 0.45 * math.sin(2 * math.pi * f * t)
        s += 0.18 * saw_wave(f * 0.995, t) + 0.18 * saw_wave(f * 1.005, t)
        # 后半段加入 E5/A5 柔和泛音
        if t > 0.22:
            echo = min(1.0, (t - 0.22) / 0.08) * env(t - 0.22, 0.30, 0.03, 2.8)
            s += 0.16 * (math.sin(2 * math.pi * 659.25 * (t - 0.22)) + 0.7 * math.sin(2 * math.pi * 880.0 * (t - 0.22))) * echo
        out.append(s * e)
    write_wav(os.path.join(outdir, "sfx_electronic_launch.wav"), out, peak=0.50, cutoff=3000.0)

    out = synth_note(155.56, 0.08, decay=4.6, attack=0.004, detune=0.002)
    write_wav(os.path.join(outdir, "sfx_electronic_limit.wav"), out, peak=0.28, cutoff=2000.0)

    print("written to", outdir)


if __name__ == "__main__":
    main()
