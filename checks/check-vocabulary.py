"""Validate the packaged deck and pass Store.cards' fields to the JVM tests."""

import hashlib
import json
import re
import sys
from collections import defaultdict
from pathlib import Path


ASSET = Path(__file__).resolve().parents[1] / "app/src/main/assets/content.json"
WORDS = ("daily", "travel", "work")
DIALOGUES = ("chat", "help", "team", "feel")
COUNTS = {**dict.fromkeys(WORDS, 200), **dict.fromkeys(DIALOGUES, 100), "idiom": 30}

# Store persists the topic cursor and missed terms. Keep the v1.4 prefixes in
# order, including case. Hash each topic's UTF-8 terms joined with LF, no final LF.
PREFIXES = {
    "daily": (40, "80a560a6311f26d3bbf79f6cf695a7ba649c61d3928cdaa3f22df9a4997fd2bf"),
    "travel": (40, "e3fd79e209941830ca1a7aa8923d103d4f670202a3217304c43d0be94932ddca"),
    "work": (40, "c9489abe91c6188b965cb013e2f504b97eb38aa2987e476e6aaf2328be57d8d0"),
    "idiom": (30, "1273f7de66546ff763edd0ddde54f88f82e7e86815bd55d19cb41e047e966745"),
}


def check(condition, message):
    if not condition:
        raise SystemExit(f"content.json: {message}")


def validate(card, index):
    check(isinstance(card, dict), f"row {index} must be an object")
    tag = f"row {index} ({card.get('term')})"
    topic = card.get("topic")
    check(isinstance(topic, str) and topic in COUNTS, f"{tag}: unknown topic")
    dialogue = topic in DIALOGUES
    en, zh = ("cue", "cueZh") if dialogue else ("collocation", "gloss")
    fields = ["topic", "term", "meaning", "example", "translation"]
    if topic != "idiom":
        fields += ["pos", en, zh]
    check(set(fields) == set(card) - {"excludeGroup"}, f"{tag}: expected {fields}")
    for key, value in card.items():
        check(isinstance(value, str) and value.isprintable() and value == value.strip(),
              f"{tag}: invalid text in {key}")
        check(value or (key == "translation" and topic == "idiom"), f"{tag}: empty {key}")

    term, example = card["term"], card["example"]
    chinese = ("term", "meaning", "example") if topic == "idiom" else ("meaning", "translation", zh)
    for key in chinese:
        check(re.search(r"[\u4e00-\u9fff]", card[key]), f"{tag}: missing Chinese in {key}")
    if topic == "idiom":
        check(example.count(term) == 1, f"{tag}: expected idiom once in example")
        return

    check(card["pos"] in {"n.", "v.", "adj.", "adv.", "phr."}, f"{tag}: invalid pos")
    check(re.fullmatch(r"[A-Za-z0-9]+(?:['. -][A-Za-z0-9]+)*", term), f"{tag}: invalid term")
    # Mirror Round.Card.termAt's letter boundaries, including non-ASCII letters.
    answer = re.compile(r"(?<![^\W\d_])" + re.escape(term) + r"(?![^\W\d_])", re.I)
    check(len(answer.findall(example)) == 1 and "____" not in example,
          f"{tag}: expected one complete answer in example")
    if dialogue:
        check(card["pos"] == "phr." and 2 <= len(term.split()) <= 6, f"{tag}: invalid phrase")
        check(re.search("[A-Za-z]", card[en]), f"{tag}: missing English cue")
        check(not answer.search(card[en]), f"{tag}: cue gives away answer")
    else:
        check(answer.search(card[en]) and card[en].casefold() != term.casefold(),
              f"{tag}: expected a collocation containing the term")


def main(output):
    cards = json.loads(ASSET.read_text(encoding="utf-8"))
    rows = (ASSET.parent / "pronunciation.tsv").read_text(encoding="utf-8").splitlines()
    ipa = dict(row.split("\t") for row in rows)
    english = {c["term"] for c in cards if c.get("pos")}
    check(len(rows) == 1000 and set(ipa) == english, "one pronunciation per English entry")
    for term, reading in ipa.items():
        check(re.fullmatch(r"[a-zæɑɔəɚɛɝɡɪŋʃʊʌʒðθˈˌ ]+", reading) and
              reading == " ".join(reading.split()) and len(term.split()) == len(reading.split()),
              f"unexpected IPA for {term}: {reading}")
    for term, reading in {"receipt":"rɪˈsit","charger":"ˈtʃɑrdʒɚ","change":"tʃeɪndʒ",
                          "wind down":"waɪnd daʊn","resume":"ˈrɛzəˌmeɪ","buffet":"bəˈfeɪ"}.items():
        check(ipa.get(term) == reading, f"review the reading for {term}")
    check(isinstance(cards, list), "expected a list")
    topics = defaultdict(list)
    terms, meanings = set(), set()
    lines = []
    for index, card in enumerate(cards, 1):
        validate(card, index)
        topic, term, meaning = card["topic"], card["term"], card["meaning"]
        check(term.casefold() not in terms, f"duplicate term {term}")
        check((topic, meaning) not in meanings, f"duplicate meaning {meaning} in {topic}")
        terms.add(term.casefold())
        meanings.add((topic, meaning))
        topics[topic].append(term)
        lines.append("\t".join((topic, term, meaning, card["example"], card["translation"],
                                card.get("pos", ""), card.get("cue", card.get("collocation", "")),
                                card.get("cueZh", card.get("gloss", "")), card.get("excludeGroup", ""),
                                ipa.get(term, ""))))
    for topic, expected in COUNTS.items():
        actual = topics[topic]
        check(len(actual) == expected, f"{topic}: expected {expected} cards, got {len(actual)}")
        if topic in PREFIXES:
            size, digest = PREFIXES[topic]
            data = "\n".join(actual[:size]).encode("utf-8")
            check(hashlib.sha256(data).hexdigest() == digest, f"{topic}: v1.4 term order changed")
    output.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"PASS: {len(cards)} cards, {len(topics)} topics, {len(ipa)} IPA entries, v1.4 order preserved")


if __name__ == "__main__":
    main(Path(sys.argv[1]))
