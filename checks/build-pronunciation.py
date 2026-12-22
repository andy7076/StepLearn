"""Audit the vocabulary’s broad US IPA locally from CMUdict and term-specific corrections.

Input: https://raw.githubusercontent.com/cmusphinx/cmudict/74790861f652b15e4ac49015a90074ad62a27690/cmudict.dict
For CMUdict's attribution and license, see CMUdict-LICENSE.txt in the Android assets.
There is no Android runtime dependency on this script.
Run: python3 checks/build-pronunciation.py /path/to/cmudict.dict [--check]
"""
import argparse
from collections import defaultdict
import hashlib
from pack_english import decks
from pathlib import Path
import re

DICTIONARY_SHA256 = "81917843c7f44ce2b094ac63873c2c7a4cf802040792c455ba3ca406891c3d22"

# One broad rhotic reading per sense. The vowels in fleece and goose are
# distinguished by quality alone. Unstressed ER and AH are handled separately.
VOWELS = dict(AA="ɑ", AE="æ", AH="ʌ", AO="ɔ", AW="aʊ", AY="aɪ", EH="ɛ", ER="ɝ",
              EY="eɪ", IH="ɪ", IY="i", OW="oʊ", OY="ɔɪ", UH="ʊ", UW="u")
CONSONANTS = dict(zip(
    "B CH D DH F G HH JH K L M N NG P R S SH T TH V W Y Z ZH".split(),
    "b tʃ d ð f ɡ h dʒ k l m n ŋ p r s ʃ t θ v w j z ʒ".split()))
STRESS = {"0": "", "1": "ˈ", "2": "ˌ"}
ONSETS = set("bl br dr dw fl fr ɡl ɡr ɡw kl kr kw pl pr sk sl sm sn sp st sw tr tw θr ʃr spl spr str skr skw bj fj hj kj mj pj vj".split())

# One-based positions in CMUdict. E.g. refund, buffet and resume are nouns,
# estimate, coordinate and use are verbs. Lead in "take the lead" is /lid/.
VARIANT = {
    "refill": 2, "refund": 2, "blanket": 2, "faded": 2, "luggage": 2,
    "destination": 2, "buffet": 2, "detour": 2, "admission": 2,
    "crowded": 2, "ticket": 2, "direct": 3, "service": 2, "ruins": 2,
    "bustling": 2, "baggage": 2, "surcharge": 2, "guided": 2,
    "schedule": 2, "notice": 2, "estimate": 2, "resume": 3,
    "strength": 2, "stapler": 2, "audience": 2, "coordinate": 2,
    "profit": 2, "competitive": 2, "ear": 2,
    "an": 2, "than": 2, "needed": 2, "we're": 2, "package": 2,
    "message": 2, "toward": 2, "lead": 2, "credit": 2, "use": 2,
}

# Missing entries, productive compounds, stress boundaries, weak vowels
# and words for which a different reading better matches the lesson.
READING = {
    "reheat": "ˌriˈhit", "declutter": "diˈklʌtɚ", "round-trip": "ˌraʊndˈtrɪp",
    "all-inclusive": "ˌɔlɪnˈklusɪv", "carry-on": "ˈkæriˌɑn", "duty-free": "ˌdutiˈfri",
    "off-peak": "ˌɔfˈpik", "self-guided": "ˌsɛlfˈɡaɪdɪd", "coworking": "ˈkoʊˌwɝkɪŋ",
    "whiteboard": "ˈwaɪtˌbɔrd", "handoff": "ˈhændˌɔf", "onboarding": "ˈɑnˌbɔrdɪŋ",
    "plus-one": "ˈplʌsˌwʌn", "go-to": "ˈɡoʊˌtu", "cc": "ˌsiˈsi",
    "replace": "rɪˈpleɪs", "deposit": "dɪˈpɑzɪt", "en": "ɑn",
    "eventually": "ɪˈvɛntʃuəli", "occasionally": "əˈkeɪʒənəli",
    "accountability": "əˌkaʊntəˈbɪləti", "inquiry": "ɪnˈkwaɪri",
    "around": "əˈraʊnd", "target": "ˈtɑrɡɪt", "minute": "ˈmɪnɪt",
    "as": "əz", "of": "əv", "can": "kən", "you're": "jʊr",
    # Keep syllable stress on the whole stem of a compound and retain the
    # rhotic vowels in American English. Some CMU entries use two 1s.
    "leftovers": "ˈlɛftˌoʊvɚz", "borrow": "ˈbɑroʊ", "habit": "ˈhæbɪt",
    "coupon": "ˈkuˌpɑn", "faucet": "ˈfɔsɪt", "closet": "ˈklɑzɪt",
    "pocket": "ˈpɑkɪt", "footwork": "ˈfʊtˌwɝk", "pottery": "ˈpɑtəri",
    "rehearse": "rɪˈhɝs", "frustrated": "ˈfrʌstreɪtɪd", "invite": "ɪnˈvaɪt",
    "interrupt": "ˌɪntəˈrʌpt", "compliment": "ˈkɑmpləˌmɛnt",
    "reunion": "riˈjunjən", "housewarming": "ˈhaʊsˌwɔrmɪŋ",
    "overnight": "ˌoʊvɚˈnaɪt", "unplug": "ʌnˈplʌɡ",
    "passport": "ˈpæsˌpɔrt", "housekeeping": "ˈhaʊsˌkipɪŋ",
    "checkout": "ˈtʃɛkˌaʊt", "itinerary": "aɪˈtɪnəˌrɛri",
    "nearby": "ˌnɪrˈbaɪ", "uphill": "ˌʌpˈhɪl", "downtown": "ˌdaʊnˈtaʊn",
    "one-way": "ˌwʌnˈweɪ", "sidewalk": "ˈsaɪdˌwɔk", "crosswalk": "ˈkrɔsˌwɔk",
    "wake-up": "ˈweɪkˌʌp", "unpack": "ʌnˈpæk",
    "overlook": "ˌoʊvɚˈlʊk", "sightseeing": "ˈsaɪtˌsiɪŋ",
    "non-smoking": "ˌnɑnˈsmoʊkɪŋ", "legroom": "ˈlɛɡˌrum", "overhead": "ˈoʊvɚˌhɛd",
    "carousel": "ˌkærəˈsɛl", "inbound": "ˈɪnˌbaʊnd", "arrival": "əˈraɪvəl",
    "upgrade": "ʌpˈɡreɪd", "validate": "ˈvæləˌdeɪt", "blackout": "ˈblækˌaʊt",
    "overbooked": "ˌoʊvɚˈbʊkt", "panoramic": "ˌpænəˈræmɪk", "standby": "ˈstændˌbaɪ",
    "summarize": "ˈsʌməˌraɪz", "accurate": "ˈækjərət", "overdue": "ˌoʊvɚˈdu",
    "workload": "ˈwɝkˌloʊd", "inventory": "ˈɪnvənˌtɔri", "portfolio": "pɔrtˈfoʊlioʊ",
    "reference": "ˈrɛfərəns", "salary": "ˈsæləri", "handout": "ˈhændˌaʊt",
    "proofread": "ˈprufˌrid", "reminder": "rɪˈmaɪndɚ", "minutes": "ˈmɪnɪts",
    "collaborate": "kəˈlæbəˌreɪt", "resolve": "rɪˈzɑlv", "review": "rɪˈvju",
    "timeline": "ˈtaɪmˌlaɪn", "progress": "ˈprɑɡrɛs", "backlog": "ˈbækˌlɔɡ",
    "turnaround": "ˈtɝnəˌraʊnd", "discount": "ˈdɪsˌkaʊnt",
    "installment": "ɪnˈstɔlmənt", "margin": "ˈmɑrdʒɪn", "deliverable": "dɪˈlɪvərəbəl",
    "rollout": "ˈroʊlˌaʊt", "procurement": "prəˈkjʊrmənt", "outsourcing": "ˈaʊtˌsɔrsɪŋ",
    "turnover": "ˈtɝnˌoʊvɚ", "retention": "rɪˈtɛnʃən", "morale": "məˈræl",
    "outsource": "ˈaʊtˌsɔrs", "authorize": "ˈɔθəˌraɪz", "transparent": "trænsˈpɛrənt",
    "here": "hɪr", "hear": "hɪr", "halfway": "ˌhæfˈweɪ", "latest": "ˈleɪtɪst",
    "address": "ˈædrɛs", "include": "ɪnˈklud", "myself": "maɪˈsɛlf",
    "online": "ˌɑnˈlaɪn", "correctly": "kəˈrɛktli", "difference": "ˈdɪfərəns",
    "offline": "ˌɔfˈlaɪn", "outside": "ˌaʊtˈsaɪd", "apology": "əˈpɑlədʒi",
    "heads-up": "ˈhɛdzˌʌp",
}

PHRASES = {
    "overhead bin": "ˌoʊvɚˈhɛd bɪn",
    "I have to drop off": "aɪ hæf tə drɑp ɔf",
    "I'll have to see": "aɪl hæf tə si",
    "let's put it to a vote": "lɛts pʊt ɪt tu ə voʊt",
    "what I meant was": "wʌt aɪ mɛnt wʌz",
    "the pleasure was mine": "ðə ˈplɛʒɚ wəz maɪn",
}

def transcribe(phones):
    vowels = [i for i, v in enumerate(phones) if v[-1].isdigit()]
    sounds = [VOWELS[v[:-1]] if i in vowels else CONSONANTS[v] for i, v in enumerate(phones)]
    for j, i in enumerate(vowels):
        key = phones[i]
        if key == "AH0": sounds[i] = "ə"
        if key == "ER0": sounds[i] = "ɚ"
        if len(vowels) == 1 or key[-1] == "0": continue
        start = 0
        if j:
            # The longest possible initial consonant cluster starts the next
            # syllable, except where a compound or prefix boundary overrides it.
            start = i
            for k in range(vowels[j - 1] + 1, i):
                if "".join(sounds[k:i]) in ONSETS or (k == i - 1 and sounds[k] != "ŋ"):
                    start = k
                    break
        sounds[start] = STRESS[key[-1]] + sounds[start]
    return "".join(sounds)


def generate(term, entries):
    if term in PHRASES: return PHRASES[term]
    words = term.lower().split()
    result = []
    for i, word in enumerate(words):
        if word in READING:
            sound = READING[word]
        else:
            sound = transcribe(entries[word][VARIANT.get(word, 1) - 1])
        if i + 1 < len(words):
            if word == "for": sound = "fɚ"
            if word == "to": sound = "tə"
        result.append(sound)
    for i in range(len(words) - 1):
        if words[i] == "the" and result[i+1].lstrip("ˈˌ")[0] in "aiɪɛæɑɔʌəʊueoɝɚ":
            result[i] = "ði"
    return " ".join(result)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("dictionary", type=Path)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    data = args.dictionary.read_bytes()
    if hashlib.sha256(data).hexdigest() != DICTIONARY_SHA256:
        parser.error("Unexpected CMUdict version. Check the numbered variants before updating.")
    entries = defaultdict(list)
    for line in data.decode().splitlines():
        word, *phones = line.split("#")[0].split()
        entries[word.split("(")[0]].append(phones)
    # IPA in the vocabulary files is authoritative. Show differences for
    # manual review, never replace sense-specific readings from the dictionary.
    count=0
    for course,rows in decks():
        for card in rows:
            term=card["term"]
            reading=card["ipa"]
            if not reading or len(term.split())!=len(reading.split()):
                parser.error(f"Missing reading: {course['id']} {term}")
            count+=1
            try: candidate=generate(term,entries)
            except (KeyError,IndexError): candidate="(no entry)"
            if candidate!=reading and not args.check:
                print(course['id'],term,reading,candidate,sep="\t")
    print(f"Checked {count} IPA transcriptions")


if __name__=="__main__":
    main()
