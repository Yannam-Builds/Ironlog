"""Verify bundled replay bytes without requiring Node or a sibling Web checkout."""
import argparse
import hashlib
import json
import re
from pathlib import Path, PurePosixPath


def verify_assets(root: Path):
    root = root.resolve(strict=True)
    manifest_path = root / 'manifest.json'
    if manifest_path.is_symlink(): raise ValueError('Manifest links are not permitted')
    try:
        manifest = json.loads(manifest_path.read_text(encoding='utf-8'))
    except (OSError, json.JSONDecodeError) as error:
        raise ValueError('Missing or invalid replay manifest') from error
    if set(manifest) != {'protocolVersion', 'sourceDigest', 'files'} or manifest['protocolVersion'] != 1:
        raise ValueError('Unsupported replay manifest')
    if not isinstance(manifest['sourceDigest'], str) or not re.fullmatch('[a-f0-9]{64}', manifest['sourceDigest']):
        raise ValueError('Invalid canonical source digest')
    files = manifest['files']
    if not isinstance(files, dict) or not files or len(files) > 2000:
        raise ValueError('Invalid asset file inventory')
    if 'replay.html' not in files or 'LICENSE-maplibre.txt' not in files or not any(p.endswith('.js') for p in files):
        raise ValueError('Missing player or license')
    for name, expected in files.items():
        parts = name.split('/')
        if not name or '\\' in name or ':' in name or any(p in ('', '.', '..') for p in parts) or PurePosixPath(name).is_absolute():
            raise ValueError('Unsafe replay asset path')
        if not isinstance(expected, str) or not re.fullmatch('[a-f0-9]{64}', expected): raise ValueError('Invalid asset digest')
        path = root.joinpath(*parts)
        if any(parent.is_symlink() for parent in [path, *path.parents] if parent != root.parent):
            raise ValueError('Asset links are not permitted')
        if not path.is_file() or not path.resolve().is_relative_to(root): raise ValueError('Missing replay asset')
        if hashlib.sha256(path.read_bytes()).hexdigest() != expected: raise ValueError('Replay asset hash mismatch: ' + name)
    actual = {p.relative_to(root).as_posix() for p in root.rglob('*') if p.is_file()}
    if actual != set(files) | {'manifest.json'}: raise ValueError('Unlisted replay asset')
    return manifest


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--assets', type=Path, default=Path(__file__).resolve().parents[1] / 'app/src/main/assets/replay')
    args = parser.parse_args()
    result = verify_assets(args.assets)
    print(f"Replay protocol {result['protocolVersion']}: {len(result['files'])} packaged files verified; source {result['sourceDigest']}")
