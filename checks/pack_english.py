"""Write one built-in English deck and immutable, independently installable ZIP files."""
import hashlib
import io
import json
import zipfile
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / 'vocabulary'
ASSETS = ROOT / 'app/src/main/assets'
REMOTE = ROOT / 'docs/packs'
FILES = ('content.json', 'speech.tsv', 'speech.ogg')
LEGACY = ('daily','travel','work','chat','help','team','feel')
PART_SIZE = 16 * 1024 * 1024


def decks():
    for course in json.loads((SOURCE/'courses.json').read_text(encoding='utf-8')):
        yield course, json.loads((SOURCE/(course['id']+'.json')).read_text(encoding='utf-8'))


def lines(rows):
    return list(dict.fromkeys(c[k] for c in rows for k in ('term','example','cue') if k in c))


def content(rows):
    return json.dumps(rows, ensure_ascii=False, separators=(',', ':')).encode()


def filename(course):
    return course['id']+'-'+course['sha256'][:16]+'.zip'


def volumes(course):
    """Bound each mirror request. The APK pins the digest of the complete archive."""
    name = filename(course)
    size = course['size']
    for offset in range(0, size, PART_SIZE):
        file = name if size <= PART_SIZE else name[:-4]+'-'+str(1+offset//PART_SIZE)+'.bin'
        yield REMOTE/file, offset, min(PART_SIZE,size-offset)


def legacy(term):
    # Compact lookup for old term-only mistakes. No optional word lists in the APK.
    return zlib.crc32(term.encode('utf-8'))


def pack(audio):
    catalog, old = [], set()
    REMOTE.mkdir(parents=True,exist_ok=True)
    for entry,rows in decks():
        key=entry['id']
        index, stream = [], io.BytesIO()
        for text in lines(rows):
            blob=audio(key,text)
            assert blob.startswith(b'OggS') and b'OpusHead' in blob[:64], text
            index.append(f'{stream.tell()}\t{len(blob)}\t{text}\n')
            stream.write(blob)
        parts=dict(zip(FILES,(content(rows), ''.join(index).encode(),stream.getvalue())))
        entry['count']=len(rows)
        if key in LEGACY:
            ids=[legacy(c['term']) for c in rows]
            assert len(set(ids)) == len(ids) and old.isdisjoint(ids)
            old.update(ids)
            entry['legacy']=ids
        if key=='core':
            for name,data in parts.items(): (ASSETS/name).write_bytes(data)
        else:
            out=io.BytesIO()
            with zipfile.ZipFile(out,'w') as z:
                for name,data in parts.items():
                    mode=zipfile.ZIP_STORED if name=='speech.ogg' else zipfile.ZIP_DEFLATED
                    z.writestr(zipfile.ZipInfo(name),data,compress_type=mode)
            raw=out.getvalue()
            entry.update(size=len(raw),sha256=hashlib.sha256(raw).hexdigest())
            if len(raw)>PART_SIZE: entry['parts']=[]
            for dest,offset,n in volumes(entry):
                piece=raw[offset:offset+n]
                if 'parts' in entry: entry['parts'].append(hashlib.sha256(piece).hexdigest())
                if dest.exists() and dest.read_bytes()!=piece: raise ValueError(dest)
                dest.write_bytes(piece)
        catalog.append(entry)
    (ASSETS/'catalog.json').write_bytes(content(catalog))
    print('Packed',len(catalog),'courses,',sum(c['count'] for c in catalog),'entries')
