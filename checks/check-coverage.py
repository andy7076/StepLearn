"""Compare course spelling coverage to the pinned, unmodified ECDICT CSV."""
import argparse
import csv
import hashlib
from pathlib import Path

from pack_english import decks

SOURCE_SHA256 = 'd1ecbdf9ee2b920afb6f430ca6b6bb9f559588cf0dff86e04bd255f9390843cc'
MIN_MATCHES = dict(zk=1603, gk=3674, cet4=3846, cet6=5403, ky=4798, ielts=5037, toefl=6972)


def main(path):
    if hashlib.sha256(path.read_bytes()).hexdigest() != SOURCE_SHA256:
        raise SystemExit('Unexpected ECDICT CSV. See vocabulary/README.md for the pinned revision.')
    reference = {key: set() for key in MIN_MATCHES}
    with path.open(encoding='utf-8-sig', newline='') as fh:
        for row in csv.DictReader(fh):
            for tag in row['tag'].split():
                if tag in reference:
                    reference[tag].add(row['word'].casefold())
    courses = {course['id']: {c['term'].casefold() for c in rows} for course, rows in decks()}
    school = set().union(*(courses[f'g{i:02d}'] for i in range(1,13)))
    for tag, expected in reference.items():
        words = school if tag in ('zk', 'gk') else courses['grad' if tag=='ky' else tag]
        matches = len(words & expected)
        print(f'{tag}: {matches} / {len(expected)} matches. Excluded spellings: {sorted(expected-words)}')
        if matches < MIN_MATCHES[tag] or not courses['core'] <= words:
            raise SystemExit(f'Unexpected coverage in {tag}')
    print('Distinct spellings:', len(set().union(*courses.values())))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('csv', type=Path)
    main(parser.parse_args().csv)
