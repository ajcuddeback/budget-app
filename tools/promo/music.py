"""Synthesizes the promo soundtrack: 120 BPM, C - G - Am - F, hits on every scene cut."""
import numpy as np, wave, sys

SR = 44100
DUR = 51.0
N = int(SR * DUR)
BEAT = 0.5
rng = np.random.default_rng(7)
L = np.zeros(N); R = np.zeros(N)

def add(buf_l, buf_r, at, pan=0.0, gain=1.0):
    i = int(at * SR)
    if i >= N: return
    n = min(len(buf_l), N - i)
    gl = gain * np.sqrt((1 - pan) / 2); gr = gain * np.sqrt((1 + pan) / 2)
    L[i:i + n] += buf_l[:n] * gl * 1.4142; R[i:i + n] += buf_r[:n] * gr * 1.4142

def mono(buf, at, pan=0.0, gain=1.0): add(buf, buf, at, pan, gain)
def tt(d): return np.arange(int(d * SR)) / SR
def band(x, lo, hi):
    X = np.fft.rfft(x); f = np.fft.rfftfreq(len(x), 1 / SR)
    m = 1 / (1 + (lo / np.maximum(f, 1e-9)) ** 6) * 1 / (1 + (f / hi) ** 6)
    return np.fft.irfft(X * m, len(x))
def hz(midi): return 440.0 * 2 ** ((midi - 69) / 12)

def kick():
    t = tt(0.32); f = 46 + 120 * np.exp(-t * 38)
    x = np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-t * 10)
    x[:120] += rng.normal(0, .25, 120) * np.linspace(1, 0, 120)
    return x
def clap():
    t = tt(0.22); x = band(rng.normal(0, 1, len(t)), 900, 5200)
    env = np.exp(-t * 26) + .7 * np.exp(-np.abs(t - .012) * 400) + .6 * np.exp(-np.abs(t - .024) * 400)
    return x * env
def hat(open_=False):
    t = tt(0.28 if open_ else 0.06); x = band(rng.normal(0, 1, len(t)), 7000, 16000)
    return x * np.exp(-t * (14 if open_ else 85))
def pluck(f, d=0.9):
    t = tt(d)
    x = np.sin(2 * np.pi * f * t) + .32 * np.sin(4 * np.pi * f * t) + .12 * np.sin(6 * np.pi * f * t)
    return x * np.exp(-t * 7.5) * np.minimum(1, t * 400)
def bass(f, d=0.24):
    t = tt(d)
    x = np.sin(2 * np.pi * f * t) + .35 * np.sin(4 * np.pi * f * t) + .15 * np.sin(6 * np.pi * f * t)
    return x * np.exp(-t * 6) * np.minimum(1, t * 250) * np.minimum(1, (d - t) * 200)
def pad(notes, d, detune):
    t = tt(d); x = np.zeros(len(t))
    for m in notes:
        f = hz(m) * detune
        for h, a in ((1, 1), (2, .38), (3, .18), (4, .08)):
            x += a * np.sin(2 * np.pi * f * h * t + rng.uniform(0, 6.28))
    env = np.minimum(1, t / .35) * np.minimum(1, (d - t) / .4)
    return x * env / len(notes)
def riser(d=0.9):
    t = tt(d); x = rng.normal(0, 1, len(t)); out = np.zeros(len(t))
    for k, (lo, hi) in enumerate(((400, 1200), (1200, 3000), (3000, 7000), (7000, 14000))):
        out += band(x, lo, hi) * np.clip((t / d - k * .18) / .46, 0, 1) ** 2
    return out * (t / d) ** 1.5
def impact():
    t = tt(1.1); f = 38 + 34 * np.exp(-t * 9)
    x = np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-t * 3.2)
    x += band(rng.normal(0, 1, len(t)), 200, 2600) * np.exp(-t * 9) * .5
    return x

# C  G  Am  F, one chord per 2 s bar
CH = [dict(root=36, tones=[60, 64, 67, 74]), dict(root=31, tones=[59, 62, 67, 74]),
      dict(root=33, tones=[57, 60, 64, 72]), dict(root=29, tones=[57, 60, 65, 72])]
ARP = [0, 2, 1, 2, 3, 2, 1, 2]
CUTS = [4, 8, 34, 38, 46]            # the wipes
SOFT = [12, 16, 22, 28, 31, 42]      # the slide cuts

K, C, H, HO = kick(), clap(), hat(), hat(True)
bars = int(DUR // 2) + 1
for b in range(bars):
    t0 = b * 2.0; ch = CH[b % 4]
    outro = t0 >= 46; intro = t0 < 4; breakdown = 28 <= t0 < 30; peak = 34 <= t0 < 38
    # pad, stereo by detune
    pl = pad(ch['tones'], 2.15, 0.9985); pr = pad(ch['tones'], 2.15, 1.0015)
    add(pl, pr, t0, 0, 0.30 if (intro or outro or breakdown) else 0.19)
    if outro and t0 >= 50: continue
    for s in range(8):            # 8th notes
        ts = t0 + s * 0.25
        if ts >= DUR: break
        onbeat = s % 2 == 0
        if not intro and not outro:
            if onbeat and not breakdown: mono(K, ts, 0, 0.62)
            if s in (2, 6) and ts >= 8 and not breakdown: mono(C, ts, 0.05, 0.30)
            if not onbeat and ts >= 8: mono(H, ts, 0.25, 0.16)
            if peak:
                mono(H, ts + 0.125, -0.3, 0.10)
                if s == 7: mono(HO, ts, 0.2, 0.09)
            # bass: root on the off-8ths plus the downbeat, octave lift at the bar's end
            if not breakdown and (not onbeat or s == 0):
                mono(bass(hz(ch['root'] + (12 if s == 7 else 0))), ts, 0, 0.27)
        # arp
        if (not intro or t0 >= 2) and not (outro and t0 >= 48):
            note = ch['tones'][ARP[s]] + 12
            g = 0.30 if (intro or outro or breakdown) else 0.26
            p = pluck(hz(note)); pan = -0.55 if s % 2 == 0 else 0.55
            mono(p, ts, pan, g)
            mono(p, ts + 0.375, -pan, g * 0.38); mono(p, ts + 0.75, pan, g * 0.15)

# logo motif (tile pop, pupils, beak, wordmark)
for at, m, g in ((0.1, 72, .42), (1.0, 76, .34), (1.15, 79, .34), (1.8, 84, .38), (2.35, 88, .26)):
    mono(pluck(hz(m), 1.6), at, 0, g)
# risers and impacts
RI, IM = riser(), impact()
for c in CUTS:
    add(RI, np.roll(RI, 400), c - 0.9, 0, 0.24); mono(IM, c, 0, 0.36); mono(HO, c, 0, 0.12)
for c in SOFT:
    sr = riser(0.45); mono(sr, c - 0.45, 0, 0.07); mono(HO, c, 0.15, 0.07)
# final chord
for m, pan in ((60, -0.4), (64, 0.4), (67, -0.2), (72, 0.2), (76, 0)):
    mono(pluck(hz(m), 3.0) , 46.0, pan, 0.34)
    mono(pluck(hz(m + 12), 3.0), 48.0, -pan, 0.2)

# sidechain duck is baked into levels; master: fade, soft clip, normalise
env = np.ones(N); f = int(1.6 * SR); env[-f:] = np.linspace(1, 0, f) ** 1.5; env[:200] = np.linspace(0, 1, 200)
mix = np.stack([L, R]) * env
mix = np.tanh(mix * 1.15) / np.tanh(1.15)
mix = mix / np.max(np.abs(mix)) * 0.89
pcm = (mix.T * 32767).astype(np.int16)
with wave.open(sys.argv[1], 'wb') as w:
    w.setnchannels(2); w.setsampwidth(2); w.setframerate(SR); w.writeframes(pcm.tobytes())
print('peak', float(np.max(np.abs(mix))), 'rms', float(np.sqrt(np.mean(mix ** 2))))
