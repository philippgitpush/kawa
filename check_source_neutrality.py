"""Check Kawa's working tree against an external repository manifest."""

import json
import os
import subprocess
import sys
from pathlib import Path
from urllib.parse import urlsplit


def main():
    root = Path(__file__).resolve().parent
    manifest = Path(sys.argv[1]) if len(sys.argv) > 1 else root / 'kawa-sources/manifest.json'
    sources = json.loads(manifest.read_text(encoding='utf-8'))['sources']
    terms = set()
    for source in sources:
        host = urlsplit(source['baseUrl']).hostname
        for value in (source['id'], source.get('name'), host):
            if value and value.strip():
                terms.add(value.strip().casefold())
    if not terms:
        raise SystemExit('No source identifiers to check.')

    files = subprocess.check_output(
        ['git', 'ls-files', '-z', '--cached', '--others', '--exclude-standard'], cwd=root
    )
    failures = 0
    for entry in files.split(b'\0'):
        if not entry:
            continue
        name = os.fsdecode(entry)
        path = root / name
        if path.is_symlink() or not path.is_file():
            continue
        if any(term in name.casefold() for term in terms):
            print('Source identifier in filename (path withheld).')
            failures += 1
            continue
        data = path.read_bytes()
        if b'\0' in data:
            continue
        for number, line in enumerate(data.decode('utf-8', errors='replace').splitlines(), 1):
            folded = line.casefold()
            if any(term in folded for term in terms):
                print(f'{name}:{number}: external source reference')
                failures += 1
    if failures:
        raise SystemExit(f'{failures} source reference(s) found.')
    print(f'No references found for {len(sources)} sources.')


if __name__ == '__main__':
    main()
