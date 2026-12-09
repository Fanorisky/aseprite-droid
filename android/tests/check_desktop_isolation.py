#!/usr/bin/env python3
"""Compare desktop-visible C++ source with the upstream baseline (needs unifdef)."""
import argparse
import difflib
from pathlib import Path
import re
import shutil
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[2]
TOKEN = re.compile(r'//[^\n]*|/\*.*?\*/|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'|\w+|[^\s]', re.S)


def git(repo, *args):
    return subprocess.check_output(['git', '-C', str(repo), *args], text=True)


def desktop_source(source, platform):
    args = ['unifdef', '-DLAF_ANDROID=0', '-DLAF_MOBILE=0', '-U__ANDROID__']
    for name in ('WINDOWS', 'MACOS', 'LINUX'):
        args.append(f'-DLAF_{name}={int(name == platform)}')
    result = subprocess.run(args, input=source, text=True, capture_output=True)
    if result.returncode not in (0, 1):
        raise RuntimeError(result.stderr)
    return [token for token in TOKEN.findall(result.stdout)
            if not token.startswith(('//', '/*'))]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--baseline', default='upstream/main')
    options = parser.parse_args()
    if not shutil.which('unifdef'):
        parser.error('install unifdef before running this check')
    laf_base = git(ROOT, 'rev-parse', f'{options.baseline}:laf').strip()
    compared = 0
    failures = []
    for repo, baseline in ((ROOT, options.baseline), (ROOT / 'laf', laf_base)):
        paths = git(repo, 'diff', '--name-only', '--diff-filter=M', baseline).splitlines()
        for name in paths:
            if Path(name).suffix not in ('.cpp', '.h', '.mm', '.c'):
                continue
            original = git(repo, 'show', f'{baseline}:{name}')
            current = (repo / name).read_text()
            for platform in ('WINDOWS', 'MACOS', 'LINUX'):
                expected = desktop_source(original, platform)
                actual = desktop_source(current, platform)
                if expected != actual:
                    label = str((repo / name).relative_to(ROOT))
                    failures.append(f'{platform}: {label}')
                    print('\n'.join(difflib.unified_diff(expected, actual,
                        fromfile=f'{baseline}:{label}', tofile=label, n=3)))
                compared += 1
    if failures:
        print('Desktop source differs: ' + ', '.join(failures), file=sys.stderr)
        return 1
    print(f'PASS: {compared} desktop source comparisons match upstream '
          '(Windows, macOS, Linux; comments/whitespace ignored).')
    return 0


if __name__ == '__main__':
    sys.exit(main())
