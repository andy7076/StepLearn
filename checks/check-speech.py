"""Validate each indexed Ogg Opus clip and optionally the exact assets in an APK."""

import argparse
import hashlib
from pack_english import ASSETS, FILES, decks, lines, content, volumes, legacy, LEGACY
import io
import json
import struct
import zipfile
import zlib
from pathlib import Path


REVERSE = bytes(int(f"{n:08b}"[::-1], 2) for n in range(256))


def check(ok, message):
    if not ok:
        raise SystemExit(f"speech: {message}")


def duration(clip, label):
    """Walk one complete independent stream emitted by build-speech.py."""
    pos = number = granule = 0
    while pos < len(clip):
        check(pos + 27 <= len(clip) and clip.startswith(b"OggS\0", pos), f"{label}: bad page header")
        flags, end, serial, seq, checksum, count = struct.unpack_from("<BQII4sB", clip, pos + 5)
        body = pos + 27 + count
        stop = body + sum(clip[pos + 27:body])
        check(body < stop <= len(clip), f"{label}: truncated or empty page")
        page = clip[pos:stop]
        # Ogg uses MSB-first CRC-32 without zlib's initial and final complements.
        data = page[:22] + bytes(4) + page[26:]
        crc = zlib.crc32(data.translate(REVERSE), 0xffffffff) ^ 0xffffffff
        check(crc.to_bytes(4, "big").translate(REVERSE) == checksum, f"{label}: page {number} CRC")
        expected = 2 if number == 0 else 4 if stop == len(clip) else 0
        check(seq == number and flags == expected, f"{label}: invalid page order or stream boundaries")
        if number == 0:
            stream = serial
            check(stop - body == 19 and clip.startswith(b"OpusHead\x01\x01", body),
                  f"{label}: expected mono Opus")
            pre_skip = struct.unpack_from("<H", clip, body + 10)[0]
        if number == 1:
            check(clip.startswith(b"OpusTags", body), f"{label}: missing OpusTags")
        check(serial == stream and (end == 0 if number < 2 else end > granule),
              f"{label}: inconsistent stream or timestamp")
        pos, granule, number = stop, end, number + 1
    check(number >= 3, f"{label}: missing audio")
    seconds = (granule - pre_skip) / 48000  # Opus timestamps always use a 48 kHz clock.
    check(0.25 <= seconds <= 16, f"{label}: unexpected duration {seconds:.3f}s")
    return seconds


def verify(parts, cards):
    positions = [card[key] for card in cards for key in ("term", "example", "cue") if key in card]
    texts = lines(cards)
    rows = parts["speech.tsv"].decode().splitlines()
    check(len(rows) == len(texts), "index must contain one row per distinct text")
    pack = parts["speech.ogg"]
    seen = set()
    cursor = 0
    seconds = 0.0
    for i, (row, text) in enumerate(zip(rows, texts), 1):
        fields = row.split("\t")
        check(len(fields) == 3 and fields[2] == text, f"row {i}: expected {text!r}")
        check(fields[0] == str(cursor) and fields[1].isdecimal(), f"row {i}: invalid offset or length")
        stop = cursor + int(fields[1])
        check(cursor < stop <= len(pack), f"row {i}: range outside speech.ogg")
        clip = memoryview(pack)[cursor:stop]
        check(clip not in seen, f"row {i}: duplicate audio for different texts")
        seen.add(clip)
        seconds += duration(clip.tobytes(), f"row {i} ({text})")
        cursor = stop
    check(cursor == len(pack), "trailing unindexed data")
    return len(positions),len(rows),seconds


def main(apk):
    catalog = json.loads((ASSETS/'catalog.json').read_text())
    check(len(catalog)==25 and len(set(p['id'] for p in catalog))==25,"missing courses")
    lookups=set()
    total=[0,0,0.]
    for (course,rows),item in zip(decks(),catalog):
        key=course["id"]
        check(all(item[k]==v for k,v in course.items()) and len(rows)==item["count"], key)
        if key in LEGACY:
            ids=[legacy(r['term']) for r in rows]
            check(ids==item['legacy'] and lookups.isdisjoint(ids), "Legacy mistake lookup: "+key)
            lookups.update(ids)
        if key=="core":
            parts={name:(ASSETS/name).read_bytes() for name in FILES}
        else:
            data=io.BytesIO()
            check(0<item['size']<=64*1024*1024,key+" size")
            checksums=[]
            for file,offset,n in volumes(item):
                check(data.tell()==offset and file.stat().st_size==n,key+" volume size")
                piece=file.read_bytes()
                checksums.append(hashlib.sha256(piece).hexdigest())
                data.write(piece)
            check(checksums==item.get('parts',[item['sha256']]),key+' volume checksum')
            check(hashlib.sha256(data.getbuffer()).hexdigest()==item["sha256"], key+" checksum")
            with zipfile.ZipFile(data) as z:
                check(tuple(z.namelist())==FILES, key+" zip structure")
                parts={name:z.read(name) for name in FILES}
                check(len(parts['content.json'])<=4*1024*1024 and len(parts['speech.tsv'])<=1024*1024,
                      key+" expanded size")
        check(content(rows)==parts['content.json'],key+" differs from source")
        for j,value in enumerate(verify(parts,rows)): total[j]+=value
    check(len(lookups)==1000,"legacy English coverage")
    if apk:
        with zipfile.ZipFile(apk) as z:
            check(z.getinfo("assets/speech.ogg").compress_type == zipfile.ZIP_STORED,
                  "APK must store speech.ogg uncompressed for AssetManager.openFd")
            names={"assets/"+name for name in FILES+("catalog.json","CMUdict-LICENSE.txt","ECDICT-LICENSE.txt")}
            check({n for n in z.namelist() if n.startswith("assets/")}==names,"Unexpected assets in APK")
            for name in names:
                check(z.read(name)==(ASSETS/name[7:]).read_bytes(),name)
    print(f"PASS: core + 24 optional packs, {total[0]} speech buttons, {total[1]} indexed clips, {total[2]:.1f}s")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", nargs="?", type=Path)
    main(parser.parse_args().apk)
