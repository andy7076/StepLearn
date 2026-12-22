"""Build the offline American English voice pack. Android builds use the checked-in audio."""
import argparse
import concurrent.futures
import hashlib
import json
import re
import subprocess
import time
from pathlib import Path

ASSETS = Path(__file__).resolve().parents[1] / "app/src/main/assets"
SENTENCE_VOICE, TERM_VOICE = "af_heart", "af_bella"


def init(folder):
    global voice, styles
    import onnxruntime as ort
    from kokoro_onnx import Kokoro
    ort.disable_telemetry_events()
    options = ort.SessionOptions()
    options.intra_op_num_threads = options.inter_op_num_threads = 1
    options.add_session_config_entry("session.intra_op.allow_spinning", "0")
    session = ort.InferenceSession(str(folder/"kokoro-v1.0.onnx"), options,
                                   providers=["CPUExecutionProvider"])
    voice = Kokoro.from_session(session, str(folder/"voices-v1.0.bin"))
    styles = {name:voice.get_voice_style(name) for name in (SENTENCE_VOICE, TERM_VOICE)}


def spoken(text):
    text = re.sub(r"\bresume\b", "résumé", text)
    for key, val in [("CEO","C E O"), ("ATM","A T M"), ("Terminal 2","Terminal two"),
                     ("18 Maple Street","eighteen Maple Street"), ("cc me on","C C me on")]:
        text = text.replace(key,val)
    return text.replace("“", "").replace("”", "")


def sentence_phones(lines):
    import phonemizer
    from kokoro_onnx.tokenizer import Tokenizer
    tokenizer = Tokenizer()
    raw = phonemizer.phonemize([spoken(t) for t in lines], "en-us", preserve_punctuation=True,
                               with_stress=True, strip=True)
    out = {}
    for text, phones in zip(lines, raw, strict=True):
        # Resolve ambiguous pronunciations in these specific sentences.
        if "wind down" in text:
            phones = phones.replace("wˈɪnd", "wˈaɪnd")
        if "breakfast buffet" in text:
            phones = phones.replace("bˈʌfɪt", "bəfˈeɪ")
        if "ATM" in text:
            phones = phones.replace("ɐ tˈiː ˈɛm", "ˈeɪ tˈiː ˈɛm")
        phones = phones.replace("ɹˈɛzuːmˌeɪ", "ɹˈɛzəmˌeɪ")
        # Match the selected dictionary variant in the example as well.
        variants = {
            "route": ("ɹˈaʊt", "ɹˈuːt"), "reroute": ("ɹᵻɹˈaʊt", "ɹiɹˈuːt"),
            "rebook": ("ɹˈɛbʊk", "ɹibˈʊk"), "inquiry": ("ˈɪŋkwɚɹi", "ɪnkwˈaɪɹi"),
            "refill": ("ɹᵻfˈɪl", "ɹifˈɪl"), "reheat": ("ɹᵻhˈiːt", "ɹˌihˈiːt"),
            "recycle": ("ɹᵻsˈaɪkəl", "ɹisˈaɪkəl"), "restock": ("ɹᵻstˈɑːk", "ɹistˈɑːk"),
            "reschedule": ("ɹᵻskˈɛdʒuːl", "ɹiskˈɛdʒuːl"),
            "greasy": ("ɡɹˈiːzi", "ɡɹˈiːsi"), "Kyoto": ("kaɪˈoʊɾoʊ", "kiˈoʊɾoʊ"),
            "reunion": ("ɹˌiːjˈuːniən", "ɹijˈuːnjən"),
            "compliment": ("kˈɑːmplɪmənt","kˈɑːmpləmˌɛnt"),
            "reduce overhead": ("ˌoʊvɚhˈɛd", "ˈoʊvɚhˌɛd"),
            "outbound": ("aʊtbˈaʊnd", "ˈaʊtbˌaʊnd"),
            "outsource": ("aʊtsˈɔːɹs", "ˈaʊtsˌɔːɹs"),
        }
        for word, (before, after) in variants.items():
            if re.search(r"\b"+word+r"\b",text):
                phones = phones.replace(before,after)
        phones = phones.replace("ɚɹ", "ɚ").replace("̩","")
        if not phones or not set(phones) <= tokenizer.vocab.keys():
            raise ValueError((text, phones))
        out[text] = phones
    return out


def term_phones(ipa):
    # The model expects stress immediately before the vowel, rather than at
    # the left edge of the stressed syllable as shown on the learning card.
    vowels = "iɪɛæɑɔʌəʊuɝɚaeo"
    p = re.sub(f"([ˈˌ])([^{vowels} ]*)([{vowels}])", r"\2\1\3", ipa)
    if "ˈ" not in p and " " not in p:
        p = re.sub(f"([{vowels}])", r"ˈ\1", p, count=1)
    return p.replace("r","ɹ").replace("ɝ","ɜː") + "."


def make(task):
    import numpy as np
    text, phonemes, name, speed, dest = task
    if not dest.exists():
        if not set(phonemes) <= voice.tokenizer.vocab.keys():
            raise ValueError((text, phonemes))
        samples, rate = voice.create(phonemes, styles[name], speed=speed, is_phonemes=True)
        peak = np.max(abs(samples))
        rms = np.sqrt(np.mean(samples**2))
        if not (rate == 24000 and 0.16*rate < len(samples) < 11*rate
                and np.isfinite(peak) and rms > 0.003):
            raise ValueError("Check speech for " + text)
        samples *= min(0.91/peak, 0.095/rms)
        command = ["ffmpeg","-nostdin","-loglevel","error","-y","-f","f32le","-ar",str(rate),"-ac","1",
                   "-i","pipe:0","-af","adelay=55:all=1,apad=pad_dur=0.12","-ar","24000","-ac","1",
                   "-c:a","libopus","-application","voip","-b:a","27k","-vbr","constrained","-f","ogg"]
        temp = dest.with_suffix(".part")
        subprocess.run(command + [str(temp)], input=samples.astype("<f4").tobytes(), check=True)
        temp.replace(dest)
    return dest.stat().st_size


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("model", type=Path, help="Folder containing Kokoro v1.0 ONNX and voices")
    parser.add_argument("cache", type=Path)
    parser.add_argument("--workers", type=int, default=4)
    group = parser.add_mutually_exclusive_group()
    group.add_argument("--sentences-only",action="store_true",help="Warm cache without writing the pack")
    group.add_argument("--terms-only",action="store_true",help="Warm cache without writing the pack")
    args = parser.parse_args()
    args.cache.mkdir(parents=True, exist_ok=True)
    data = json.loads((ASSETS / "content.json").read_text())
    texts = list(dict.fromkeys(c[key] for c in data if c.get("pos")
                             for key in ("term", "example", "cue") if key in c))
    terms = {c["term"] for c in data if c.get("pos")}
    lines = [s for s in texts if s not in terms]
    phones = {} if args.terms_only else sentence_phones(lines)
    if not args.sentences_only:
        ipa = dict(row.split("\t") for row in (ASSETS/"pronunciation.tsv").read_text().splitlines())
        phones.update({term:term_phones(ipa[term]) for term in texts if term in terms})
    jobs = {}
    for text in phones:
        name,speed = (TERM_VOICE,0.91) if text in terms else (SENTENCE_VOICE,0.96)
        key = hashlib.sha256(f"{name}|{text}|{phones[text]}|{speed}".encode()).hexdigest()
        jobs[text] = (text,phones[text],name,speed,args.cache/(key+".ogg"))
    todo = [j for j in jobs.values() if not j[-1].exists()]
    start = time.monotonic()
    print(f"Creating {len(todo)} clips, {len(jobs)-len(todo)} cached",flush=True)
    with concurrent.futures.ProcessPoolExecutor(max_workers=args.workers, initializer=init,
                                                initargs=(args.model,)) as pool:
        for i, size in enumerate(pool.map(make,todo),1):
            if i % 50 == 0 or i == len(todo):
                print(i,len(todo),round(time.monotonic()-start,1),flush=True)
    if args.sentences_only or args.terms_only:
        return
    with (ASSETS/"speech.ogg").open("wb") as pack, (ASSETS/"speech.tsv").open("w", encoding="utf-8") as index:
        for text in texts:
            blob = jobs[text][-1].read_bytes()
            assert blob.startswith(b"OggS") and b"OpusHead" in blob[:64]
            index.write(f"{pack.tell()}\t{len(blob)}\t{text}\n")
            pack.write(blob)


if __name__ == "__main__":
    main()
