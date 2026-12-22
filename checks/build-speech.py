"""Build the offline American English voice pack. Android builds use the checked-in audio."""
import argparse
import concurrent.futures
import hashlib
from pack_english import decks, lines as texts, pack
import re
import subprocess
import time
from pathlib import Path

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
    args=parser.parse_args()
    args.cache.mkdir(parents=True,exist_ok=True)
    lessons=list(decks())
    sentences=list(dict.fromkeys(c[k] for _,rows in lessons for c in rows for k in ("example","cue") if k in c))
    pronunciations=sentence_phones(sentences)
    locations,missing={},{}
    for course,rows in lessons:
        readings={c["term"]:term_phones(c["ipa"]) for c in rows}
        for text in texts(rows):
            if text in readings:
                phones,name,speed=readings[text],TERM_VOICE,0.91
            else:
                phones,name,speed=pronunciations[text],SENTENCE_VOICE,0.96
            digest=hashlib.sha256(f"{name}|{text}|{phones}|{speed}".encode()).hexdigest()
            path=args.cache/(digest+".ogg")
            locations[(course["id"],text)]=path
            if not path.exists(): missing[path]=(text,phones,name,speed,path)
    print(f"Creating {len(missing)} clips",flush=True)
    start=time.monotonic()
    if missing:
        with concurrent.futures.ProcessPoolExecutor(max_workers=args.workers,initializer=init,
                                                    initargs=(args.model,)) as pool:
            for i,_ in enumerate(pool.map(make,missing.values()),1):
                if i%50==0: print(i,len(missing),round(time.monotonic()-start,1),flush=True)
    pack(lambda course,text:locations[(course,text)].read_bytes())


if __name__=="__main__":
    main()
