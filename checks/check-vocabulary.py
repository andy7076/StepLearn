"""Validate all English decks and pass their card fields to the JVM tests."""

from pack_english import decks, REMOTE, filename
import json
import zipfile
import hashlib
import re
import sys
from collections import defaultdict
from pathlib import Path


WORDS = ("daily", "travel", "work")
DIALOGUES = ("chat", "help", "team", "feel")
COUNTS = {**dict.fromkeys(WORDS, 200), **dict.fromkeys(DIALOGUES, 100), "core":100,
          **{f"g{i:02d}":n for i,n in enumerate((109,104,101,86,107,96,339,340,340,734,734,735),1)},
          "cet4":4794,"cet6":6736,"grad":5759,"ielts":6052,"toefl":8290}

# Store persists the topic cursor and missed terms. Keep the v1.4 prefixes in
# order, including case. Hash each topic's UTF-8 terms joined with LF, no final LF.
PREFIXES = {
    "daily": (40, "80a560a6311f26d3bbf79f6cf695a7ba649c61d3928cdaa3f22df9a4997fd2bf"),
    "travel": (40, "e3fd79e209941830ca1a7aa8923d103d4f670202a3217304c43d0be94932ddca"),
    "work": (40, "c9489abe91c6188b965cb013e2f504b97eb38aa2987e476e6aaf2328be57d8d0"),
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
    fields = ["topic", "term", "meaning","pos","ipa"]
    if "example" in card or topic in WORDS+DIALOGUES+("core",) or topic in {f"g{i:02d}" for i in range(1,7)}:
        fields += ["example","translation"]
    if topic in WORDS or dialogue or en in card: fields += [en,zh]
    if "forms" in card:
        fields.append("forms")
        check("example" not in card and all(re.fullmatch(
            r"(复数|比较级|最高级|过去式|过去分词|现在分词) [a-z]+",v)
            for v in card["forms"].split(" · ")),tag+" word forms")
    check(set(fields) == set(card) - {"excludeGroup"}, f"{tag}: expected {fields}")
    for key, value in card.items():
        check(isinstance(value, str) and value.isprintable() and value == value.strip(),
              f"{tag}: invalid text in {key}")
        check(value, f"{tag}: empty {key}")

    term, example = card["term"], card.get("example","")
    for key in ("meaning", "translation", zh):
        if key in card: check(re.search(r"[一-鿿]",card[key]),f"{tag}: missing Chinese {key}")
    check(card["pos"] in {"n.", "v.", "adj.", "adv.", "phr.","prep.","pron.","int.","num.","conj.","det."},tag)
    check(re.fullmatch(r"[a-zæɑɔəɚɛɝɡɪŋʃʊʌʒðθˈˌ ]+",card["ipa"]),tag+" IPA "+card["ipa"])
    check(re.fullmatch(r"[A-Za-z0-9]+(?:['. -][A-Za-z0-9]+)*\.?", term), f"{tag}: invalid term")
    check(len(card["ipa"].split())==len(term.split()),tag+" IPA segmentation")
    if not example: return
    # Mirror Round.Card.termAt's letter boundaries, including non-ASCII letters.
    answer = re.compile(r"(?<![^\W\d_])" + re.escape(term) + r"(?![^\W\d_])", re.I)
    check(len(answer.findall(example)) == 1 and "____" not in example,
          f"{tag}: expected one complete answer in example")
    if dialogue:
        check(card["pos"] == "phr." and 2 <= len(term.split()) <= 6, f"{tag}: invalid phrase")
        check(re.search("[A-Za-z]", card[en]), f"{tag}: missing English cue")
        check(not answer.search(card[en]), f"{tag}: cue gives away answer")
    elif en in card:
        check(answer.search(card[en]) and card[en].casefold() != term.casefold(),
              f"{tag}: expected a collocation containing the term")


def main(output):
    topics = defaultdict(list)
    terms, grades = set(), set()
    lines = []
    for course,rows in decks():
        if 'previous' in course:
            previous=dict(course['previous'],id=course['id'])
            archive=REMOTE/filename(previous)
            check(hashlib.sha256(archive.read_bytes()).hexdigest()==previous['sha256'],archive.name)
            with zipfile.ZipFile(archive) as z:
                old=json.loads(z.read("content.json"))
            check(len(old)==previous["count"] and rows[:len(old)]==old,course['id']+" changed old cards")
        for card in rows:
            validate(card,len(lines)+1)
            topic,term,meaning=card["topic"],card["term"],card["meaning"]
            check(topic==course["id"] and (topic,term.lower()) not in terms, "Duplicate or wrong pack: "+term)
            if re.fullmatch(r"g\d\d",topic):
                check(term.lower() not in grades,"Repeated across grades: "+term)
                grades.add(term.lower())
            terms.add((topic,term.lower()))
            topics[topic].append(term)
            lines.append("\t".join((topic,term,meaning,card.get('example',''),card.get('translation',''),card['pos'],
                  card.get("cue",card.get("collocation","")),card.get("cueZh",card.get("gloss","")),
                  card.get("excludeGroup",""),card["ipa"])))
    for key,expected in COUNTS.items():
        check(len(topics[key])==expected,f"{key} has {len(topics[key])} entries")
        if key in PREFIXES:
            size,digest=PREFIXES[key]
            check(hashlib.sha256("\n".join(topics[key][:size]).encode()).hexdigest()==digest,key+" order")
    output.write_text("\n".join(lines)+"\n",encoding="utf-8")
    print("PASS:",len(lines),"English entries in",len(topics),"decks with IPA,",len(grades),"distinct grade words")


if __name__=="__main__":
    main(Path(sys.argv[1]))
