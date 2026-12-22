"""Build offline English clips from a local Piper model. Not needed by Android builds."""
import argparse
import concurrent.futures
import json
import re
import subprocess
from pathlib import Path

ASSETS = Path(__file__).resolve().parents[1] / "app/src/main/assets"


def init(model):
    global voice, synth
    import onnxruntime as ort
    from piper import PiperVoice, SynthesisConfig
    from piper.config import PiperConfig
    ort.disable_telemetry_events()
    options = ort.SessionOptions()
    options.intra_op_num_threads = options.inter_op_num_threads = 1
    options.add_session_config_entry("session.intra_op.allow_spinning", "0")
    config = json.loads(Path(str(model) + ".json").read_text())
    voice = PiperVoice(session=ort.InferenceSession(str(model), options, providers=["CPUExecutionProvider"]),
                       config=PiperConfig.from_dict(config))
    synth = SynthesisConfig(length_scale=1.04, noise_scale=0.48, noise_w_scale=0.48, volume=0.90)


def spoken(text):
    text = re.sub(r"\bresume\b", "résumé", text)
    for key, val in [("CEO","C E O"), ("ATM","A T M"), ("Terminal 2","Terminal two"),
                     ("18 Maple Street","eighteen Maple Street"), ("cc me on","C C me on")]:
        text = text.replace(key,val)
    return text.replace("“", "").replace("”", "")


def make(item):
    text, dest = item
    if not dest.exists():
        pieces = [part.audio_int16_bytes for part in voice.synthesize(spoken(text), synth)]
        samples = (b"\0\0" * 3307).join(pieces)
        rate = voice.config.sample_rate
        if not rate * 0.28 < len(samples) < rate * 30:
            raise ValueError("Check speech duration for " + text)
        command = ["ffmpeg","-nostdin","-loglevel","error","-y","-f","s16le","-ar",str(rate),"-ac","1",
                   "-i","pipe:0","-af","adelay=45:all=1,apad=pad_dur=0.09","-ar","24000","-ac","1",
                   "-c:a","libopus","-application","voip","-b:a","23k","-vbr","constrained","-f","ogg"]
        temp = dest.with_suffix(".part")
        subprocess.run(command + [str(temp)], input=samples, check=True)
        temp.replace(dest)
    return dest.stat().st_size


def main():
    import hashlib
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("model", type=Path)
    parser.add_argument("cache", type=Path, help="Temporary clip directory, outside the project")
    parser.add_argument("--workers", type=int, default=4)
    args = parser.parse_args()
    args.cache.mkdir(parents=True, exist_ok=True)
    data = json.loads((ASSETS / "content.json").read_text())
    # Keep each independent Ogg stream addressable via a byte range in one stored asset.
    texts = dict.fromkeys(c[key] for c in data if c.get("pos")
                          for key in ("term", "example", "cue") if key in c)
    files = [(s, args.cache / (hashlib.sha256(s.encode()).hexdigest()+".ogg")) for s in texts]
    total = 0
    with concurrent.futures.ProcessPoolExecutor(max_workers=args.workers, initializer=init,
                                                initargs=(args.model,)) as pool:
        for i, size in enumerate(pool.map(make,files),1):
            total += size
            if i % 100 == 0 or i == len(files):
                print(i,len(files),total,flush=True)
    with (ASSETS/"speech.ogg").open("wb") as pack, (ASSETS/"speech.tsv").open("w", encoding="utf-8") as index:
        for text, path in files:
            blob = path.read_bytes()
            assert blob.startswith(b"OggS") and b"OpusHead" in blob[:64]
            index.write(f"{pack.tell()}\t{len(blob)}\t{text}\n")
            pack.write(blob)


if __name__ == "__main__":
    main()
