"""Voice for the "Gentle hatha yoga" journey.

Speaks SCRIPT with Kokoro (open Apache-2.0 text-to-speech model, runs offline) and writes
assets/voice/hatha.js: one mono MP3 per line plus the timeline the page plays them on.

  pip install kokoro-onnx soundfile
  python make_hatha.py kokoro-v1.0.onnx voices-v1.0.bin OUT_DIR
(model files: github.com/thewh1teagle/kokoro-onnx, release model-files-v1.0)
"""
import base64, json, os, subprocess, sys
from concurrent.futures import ThreadPoolExecutor

# A soft, breathy woman's voice: mostly the whispery "nicole", warmed with "heart". Slow on purpose.
VOICE, SPEED = {'af_nicole': .7, 'af_heart': .3}, 0.8
LEAD = 6      # seconds of music before the first line
TAIL = 25     # seconds of music after the last line

# (section title or None, line, seconds of quiet after it)
SCRIPT = [
 ('Arrive', "Welcome. This is a gentle hatha yoga practice. You need a mat, or a soft rug, and a little space around you.", 3),
 (None, "Move slowly, and only as far as feels comfortable. If anything hurts, or you feel dizzy or short of breath, stop and rest.", 4),
 (None, "Sit down in an easy position. Cross your legs, or sit on a cushion. Let your hands rest on your knees.", 8),
 (None, "Close your eyes, or lower your gaze. Let your back grow tall, and your shoulders grow heavy.", 9),
 (None, "Breathe in softly through your nose. And breathe out, slowly. There is no need to hold the breath, or to push it.", 12),
 (None, "Just notice the breath coming, and going.", 20),
 (None, "Think of a seed resting in the soil. It does not force itself open. It grows when it is ready. Let your body move like that today.", 12),

 ('Warm up', "Let's wake up the neck. Breathe out, and lower your right ear toward your right shoulder.", 13),
 (None, "Breathe in, and come back to the center.", 3),
 (None, "Breathe out, and lower your left ear toward your left shoulder.", 13),
 (None, "Breathe in, and come back to the center.", 4),
 (None, "Now roll your shoulders. Up, back, and down. Slowly, a few more times, with your breath.", 15),
 (None, "Come forward onto your hands and knees. Hands under your shoulders, knees under your hips. Fold a blanket under your knees if you like.", 8),
 (None, "Breathe in. Let your belly soften down, and lift your chest.", 4),
 (None, "Breathe out. Round your back up, like a cat, and let your head hang.", 4),
 (None, "Breathe in, chest forward.", 4),
 (None, "Breathe out, round your back.", 4),
 (None, "Keep going at your own pace. Let the breath lead, and the body follow.", 28),
 (None, "Come back to a flat back. Now bring your hips toward your heels, and rest your forehead on the mat, or on your hands. This is child's pose.", 8),
 (None, "Feel your back widen as you breathe in, and soften as you breathe out.", 24),

 ('Standing', "Slowly lift your head. Take your time, and come up to standing. Hold on to a wall or a chair if you need to.", 14),
 (None, "Stand with your feet under your hips. Feel the ground under both feet. This is mountain pose.", 7),
 (None, "Grow tall through the top of your head. Arms relaxed by your sides. Steady, and quiet.", 14),
 (None, "Breathe in, and lift both arms out to the sides, and up.", 4),
 (None, "Breathe out, and float them back down.", 4),
 (None, "Again. Breathe in, and lift.", 4),
 (None, "Breathe out, and lower.", 4),
 (None, "One more. Breathe in, and lift.", 4),
 (None, "Breathe out, and lower.", 6),
 (None, "Now rest your left hand on your left hip, and reach your right arm up. Breathe out, and lean gently to the left.", 14),
 (None, "Breathe in, and come up. Change sides. Right hand on your right hip, and left arm up. Breathe out, and lean gently to the right.", 14),
 (None, "Breathe in, and come up. Lower your arm.", 5),
 (None, "Step your feet wide apart. Turn your right foot out to the right, and bend your right knee a little. Stretch your arms out at shoulder height. This is warrior two.", 5),
 (None, "Look over your right hand. Strong legs, soft face. Keep breathing.", 17),
 (None, "Straighten your leg. Turn both feet forward, and rest your arms.", 5),
 (None, "Now the other side. Turn your left foot out to the left, and bend your left knee a little. Stretch your arms out.", 5),
 (None, "Look over your left hand. Strong, and at ease at the same time.", 17),
 (None, "Straighten your leg, lower your arms, and step your feet back together.", 6),
 (None, "Stand still for a moment. Notice what has changed.", 14),

 ('On the floor', "Slowly come down to the floor, and lie on your belly. Rest your forehead on your hands.", 14),
 (None, "Place your elbows under your shoulders, forearms on the mat. Breathe in, and gently lift your chest. This is sphinx pose.", 5),
 (None, "Keep your shoulders away from your ears, and your lower back easy. If it pinches, come lower.", 18),
 (None, "Breathe out, and lower yourself down. Turn your head to one side, and rest.", 12),
 (None, "Now roll over onto your back. Bend your knees, with your feet flat on the floor, close to your hips.", 9),
 (None, "Press into your feet. Breathe in, and slowly lift your hips. This is bridge pose. Go only as high as feels easy.", 14),
 (None, "Breathe out, and roll your back down, slowly.", 7),
 (None, "Once more. Breathe in, and lift your hips.", 12),
 (None, "Breathe out, and come all the way down.", 7),
 (None, "Draw both knees toward your chest, and hold them. Rock a little from side to side.", 16),
 (None, "Open your arms wide. Let both knees fall slowly to the right, and turn your head to the left.", 22),
 (None, "Bring your knees back to the center. Now let them fall to the left, and turn your head to the right.", 22),
 (None, "Bring your knees back to the center, and stretch your legs out long.", 7),

 ('Rest', "This is the last pose, and the most important one. Rest. Let your feet fall open. Turn your palms up. Close your eyes.", 10),
 (None, "Let your forehead be smooth. Let your jaw be loose. Let your shoulders sink into the floor.", 12),
 (None, "Let your belly be soft. Let your legs be heavy.", 14),
 (None, "With every breath out, you sink a little deeper. Softer. Heavier. Quieter.", 16),
 (None, "There is nothing to do now. The breath moves by itself.", 40),
 (None, "If your mind wanders, that is fine. Come back to the feeling of the ground, holding you.", 50),
 (None, "Somewhere inside, a small seed has been watered today. Nothing to force. Nothing to dig up. Only to come back, and water it again.", 45),
 (None, "Now begin to return. Let your breath grow a little deeper. Move your fingers, and your toes.", 12),
 (None, "Bend your knees, and roll onto your side. Stay there for a moment.", 12),
 (None, "Press your hands into the floor, and slowly come up to sit. Let your head come up last.", 14),
 (None, "Bring your hands together in front of your heart. Thank your body for carrying you.", 9),
 (None, "Your practice is complete. Go gently into the rest of your day.", 0),
]


def main(model, voices, out):
    import numpy as np, soundfile as sf
    from kokoro_onnx import Kokoro
    os.makedirs(out, exist_ok=True)
    k = Kokoro(model, voices)
    style = sum(w * k.get_voice_style(v) for v, w in VOICE.items())

    def one(i):
        wav, mp3 = f'{out}/{i:02d}.wav', f'{out}/{i:02d}.mp3'
        a, sr = k.create(SCRIPT[i][1], voice=style, speed=SPEED, lang='en-us')
        loud = np.where(np.abs(a) > .01)[0]
        a = a[max(0, loud[0] - sr // 20): loud[-1] + sr // 5]
        n = sr // 100
        a[:n] *= np.linspace(0, 1, n); a[-n * 5:] *= np.linspace(1, 0, n * 5)
        rms = np.sqrt(np.mean(a[np.abs(a) > .02] ** 2))
        a = a * min(.13 / rms, .89 / np.abs(a).max())
        sf.write(wav, a, sr)
        subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-i', wav, '-af', 'deesser=i=0.35', '-ac', '1', '-c:a', 'libmp3lame', '-b:a', '48k', mp3], check=True)
        return len(a) / sr

    with ThreadPoolExecutor(2) as ex:
        durs = list(ex.map(one, range(len(SCRIPT))))
    t, cues, parts = LEAD, [], []
    for i, ((sec, text, gap), d) in enumerate(zip(SCRIPT, durs)):
        if sec: parts.append([round(t, 2), sec])
        cues.append([round(t, 2), round(d, 2), base64.b64encode(open(f'{out}/{i:02d}.mp3', 'rb').read()).decode()])
        t += d + gap
    total = round(t + TAIL, 1)
    dest = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../../assets/voice/hatha.js')
    with open(dest, 'w') as f:
        f.write('/* Made by tools/voice/make_hatha.py. Cues: [start s, length s, MP3 base64]. */\n')
        f.write('window.HATHA=' + json.dumps({'len': total, 'parts': parts, 'cues': cues}, separators=(',', ':')) + ';\n')
    print('minutes', round(total / 60, 1), 'speech min', round(sum(durs) / 60, 1), 'bytes', os.path.getsize(dest), parts)


if __name__ == '__main__':
    main(*sys.argv[1:4])
