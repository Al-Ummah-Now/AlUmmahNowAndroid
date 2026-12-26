#!/usr/bin/env python3
"""Fail-closed check that E2E output is safe to upload as a (public) workflow artifact.

Playwright records action arguments in traces (`params.value`) and in step titles
(`Fill "<value>"`), which the HTML report embeds as base64 JSON inside index.html, so a
typed password ends up in the report even when tracing is off. This scans the given
paths, including nested zips and the report's embedded zip, for:
  - the values of the named environment variables (raw, a part of it, and JSON, URL, XML,
    base64, hex and UTF-16 forms)
  - Playwright storage-state files (live session cookies)
  - with --tokens, anything shaped like a token, a cookie or a key, whoever issued it

The Android copy of the script the other repos run (AlUmmahNow scripts/ci); it adds --clean,
--tokens and --env-if-set for logcat and device results.

Usage: scan-artifacts-for-secrets.py --env QA_SEED_PASSWORD [--env NAME ...] [--remove] PATH...
  --clean       mask findings in text files, delete the files that can't be masked (pictures,
                recordings, archives), then scan again: exit 1 only when something is left
  --tokens      also look for tokens, cookies and keys by their shape
  --env NAME    must be set: an empty value fails, since nothing would be looked for
  --env-if-set NAME  the same, but skipped when empty
  --remove  delete every top-level PATH that has a finding (upload what is left)
Exit 1 when anything was found. Values are never printed.
Self-test: scan-artifacts-for-secrets.py --self-test
"""
import base64
import contextlib
import gzip
import html
import io
import json
import os
import re
import shutil
import sys
import tempfile
import urllib.parse
import zipfile

REPORT_ZIP = re.compile(rb'<template id="playwrightReportBase64">data:application/zip;base64,([^<]+)</template>')
MIN_LEN = 6
PART = 12  # a cut-off line still gives a long value away: any this many characters of it count
MASK = b'[removed]'
ARCHIVES = (b'7z\xbc\xaf\x27\x1c', b'\xfd7zXZ\x00', b'\x28\xb5\x2f\xfd', b'BZh', b'Rar!')  # not opened here

_VALUE = rb'[A-Za-z0-9._~+/%=-]'
# Shapes distinct enough to be looked for in any file
STRONG = [
    re.compile(rb'eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}(?:\.[A-Za-z0-9_-]*)*'),
    re.compile(rb'(?:gh[pousr]_|github_pat_)[A-Za-z0-9_]{20,}'),
    re.compile(rb'-----BEGIN [A-Z ]*PRIVATE KEY-----(?:.*?-----END [A-Z ]*PRIVATE KEY-----|.*)', re.S),
]
# Shapes looked for in text only; the name stays, the value goes
NAMED = [
    re.compile(rb'(?i)(\b(?:bearer|basic)\s+)(?=[^\s\[]*\d)' + _VALUE + rb'{12,}'),
    re.compile(rb'(?i)(\b(?:set-)?cookie["\']?\s*[:=]\s*["\']?)(?!\[removed)[^\r\n"\'\[]{8,}'),
    re.compile(
        rb'(?i)((?<![a-z])(?:access_?token|refresh_?token|id_?token|token|code|code_?verifier|client_?secret|api_?key'
        rb'|passw(?:or)?d|session|signature|sig)(?:["\']|%22|&quot;)?\s*(?:[=:]|%3D)\s*(?:["\']|%22|&quot;)?)' + _VALUE + rb'{16,}'
    ),
]


def base64_forms(raw):
    """What base64 makes of `raw` wherever it starts inside a longer text (`user:password`, a JSON body)."""
    for before in range(3):
        n = before + len(raw)
        core = base64.b64encode(b'\0' * before + raw)[(0, 2, 3)[before]:n * 8 // 6]
        if len(core) >= 8:
            yield core
            yield core.replace(b'+', b'-').replace(b'/', b'_')


def needles(values):
    out = set()
    for v in values:
        if len(v) < MIN_LEN:
            continue
        quoted = json.dumps(v)[1:-1]
        percent = urllib.parse.quote(v, safe='')
        named = html.escape(v)
        forms = {
            v, quoted, json.dumps(v, ensure_ascii=False)[1:-1], quoted.replace('/', '\\/'),
            re.sub(r"[&<>'=+]", lambda m: f'\\u{ord(m[0]):04x}', quoted),
            percent, urllib.parse.quote(v), urllib.parse.quote_plus(v), re.sub(r'%..', lambda m: m[0].lower(), percent),
            urllib.parse.quote(percent, safe=''),
            named, html.escape(v, quote=False), named.replace('&#x27;', '&apos;'), named.replace('&#x27;', '&#39;'),
            v.encode().hex(), v.encode().hex().upper(),
        }
        if len(v) >= PART + 8:
            forms.update(v[i:i + PART] for i in range(len(v) - PART + 1))
        out.update(f.encode() for f in forms)
        out.update((v.encode('utf-16-le'), v.encode('utf-16-be')))
        out.update(base64_forms(v.encode()))
    return out


def is_text(data):
    return b'\0' not in data and data[:4] != b'PK\x03\x04' and data[:2] != b'\x1f\x8b' and not data.startswith(ARCHIVES)


def has_token(data):
    return any(p.search(data) for p in STRONG) or (is_text(data) and any(p.search(data) for p in NAMED))


def mask(data, secrets, tokens):
    for s in sorted(secrets, key=len, reverse=True):
        data = data.replace(s, MASK)
    if tokens:
        for p in STRONG:
            data = p.sub(MASK, data)
        for p in NAMED:
            data = p.sub(lambda m: m[1] + MASK, data)
    return data


def files_in(path):
    return [path] if not os.path.isdir(path) or os.path.islink(path) else [os.path.join(r, f) for r, ds, fs in os.walk(path) for f in fs + [
        d for d in ds if os.path.islink(os.path.join(r, d))]]


def clean_path(path, secrets, tokens):
    """Masks what is found in text files and deletes every other file with a finding."""
    for f in files_in(path):
        inside = os.path.relpath(f, path)
        if os.path.islink(f) or any(s in inside.encode() for s in secrets):
            os.remove(f)
            print('removed a link or a file named after a secret value')
            continue
        with open(f, 'rb') as fh:
            data = fh.read()
        if not scan_data(f, data, secrets, tokens):
            continue
        if is_text(data):
            masked = mask(data, secrets, tokens)
            if not scan_data(f, masked, secrets, tokens):
                with open(f, 'wb') as fh:
                    fh.write(masked)
                print(f'cleaned: {f}')
                continue
        os.remove(f)
        print(f'removed: {f}')


def scan_data(name, data, secrets, tokens):
    findings = []
    scan_blob(name, data, secrets, findings, tokens=tokens)
    return findings


def is_storage_state(name, data):
    if not name.endswith('.json') or b'"cookies"' not in data[:4096] or b'"origins"' not in data:
        return False
    try:
        doc = json.loads(data)
    except ValueError:
        return False
    return isinstance(doc, dict) and isinstance(doc.get('cookies'), list) and isinstance(doc.get('origins'), list) and bool(doc['cookies'])


def scan_blob(name, data, secrets, findings, depth=0, tokens=False):
    if any(s in data for s in secrets):
        findings.append(f'{name}: contains a secret value')
    if tokens and has_token(data):
        findings.append(f'{name}: contains a token, a cookie or a key')
    if is_storage_state(name, data):
        findings.append(f'{name}: Playwright storage state (session cookies)')
    if depth > 4:
        findings.append(f'{name}: nested too deep to check (treated as unsafe)')
        return
    embedded = REPORT_ZIP.search(data) if name.endswith('.html') else None
    if embedded:
        try:
            scan_zip(f'{name}!report', base64.b64decode(embedded.group(1)), secrets, findings, depth + 1, tokens)
        except (ValueError, zipfile.BadZipFile):
            findings.append(f'{name}: unreadable embedded report (treated as unsafe)')
    if data[:4] == b'PK\x03\x04':
        try:
            scan_zip(name, data, secrets, findings, depth + 1, tokens)
        except (zipfile.BadZipFile, RuntimeError, NotImplementedError):
            findings.append(f'{name}: unreadable archive (treated as unsafe)')
    elif data[:2] == b'\x1f\x8b':
        try:
            scan_blob(f'{name}!gz', gzip.decompress(data), secrets, findings, depth + 1, tokens)
        except (OSError, EOFError, ValueError):
            findings.append(f'{name}: unreadable archive (treated as unsafe)')
    elif data.startswith(ARCHIVES):
        findings.append(f'{name}: an archive that is not opened here (treated as unsafe)')


def scan_zip(name, data, secrets, findings, depth, tokens=False):
    with zipfile.ZipFile(io.BytesIO(data)) as z:
        for entry in z.namelist():
            scan_blob(f'{name}!{entry}', z.read(entry), secrets, findings, depth, tokens)


def scan_path(path, secrets, tokens=False):
    findings = []
    for f in files_in(path):
        if any(s in os.path.relpath(f, path).encode() for s in secrets):
            findings.append('a file is named after a secret value')
            continue
        if os.path.islink(f):
            findings.append(f'{f}: a link (treated as unsafe)')
            continue
        with open(f, 'rb') as fh:
            scan_blob(f, fh.read(), secrets, findings, tokens=tokens)
    return findings


def main(argv):
    names, optional, paths, remove, clean, tokens = [], [], [], False, False, False
    it = iter(argv)
    for a in it:
        if a == '--env':
            names.append(next(it))
        elif a == '--env-if-set':
            optional.append(next(it))
        elif a == '--remove':
            remove = True
        elif a == '--clean':
            clean = True
        elif a == '--tokens':
            tokens = True
        elif a.startswith('--'):
            print(f'::error::unknown option {a}')
            return 1
        else:
            paths.append(a)
    wanted = [(n, os.environ.get(n, '')) for n in names] + [(n, os.environ[n]) for n in optional if os.environ.get(n)]
    for n, v in wanted:
        if len(v) < MIN_LEN:
            print(f'::error::{n} is empty or too short to look for')
            return 1
    secrets = needles([v for _, v in wanted])
    bad = False
    for p in paths:
        if not os.path.lexists(p):
            continue
        if clean:
            clean_path(p, secrets, tokens)
            if not os.path.lexists(p):
                continue
        findings = scan_path(p, secrets, tokens)
        if not findings:
            print(f'ok: {p}')
            continue
        bad = True
        for f in findings[:20]:
            print(f'::error::{f}')
        if remove:
            shutil.rmtree(p) if os.path.isdir(p) else os.remove(p)
            print(f'::error::removed {p} so it is not uploaded')
    return 1 if bad else 0


def self_test():
    secret = 'Qa-Example!Pass9'
    os.environ['SCAN_SELF_TEST'] = secret
    with tempfile.TemporaryDirectory() as d:
        clean, leak, report, state = (os.path.join(d, n) for n in ('clean', 'leak', 'report', 'state'))
        for p in (clean, leak, report, state):
            os.mkdir(p)
        open(os.path.join(clean, 'a.png'), 'wb').write(b'\x89PNG nothing here')
        buf = io.BytesIO()
        with zipfile.ZipFile(buf, 'w') as z:  # a trace zip whose network body has the url-encoded value
            z.writestr('0-trace.network', 'password=' + urllib.parse.quote_plus(secret))
        open(os.path.join(leak, 'trace.zip'), 'wb').write(buf.getvalue())
        rep = io.BytesIO()
        with zipfile.ZipFile(rep, 'w') as z:  # HTML report: step title in the embedded zip
            z.writestr('abc.json', json.dumps({'title': f'Fill "{secret}"'}))
        html = b'<template id="playwrightReportBase64">data:application/zip;base64,' + base64.b64encode(rep.getvalue()) + b'</template>'
        open(os.path.join(report, 'index.html'), 'wb').write(html)
        open(os.path.join(state, 'user.json'), 'w').write(json.dumps({'cookies': [{'name': '__session', 'value': 'x'}], 'origins': []}))
        code = main(['--env', 'SCAN_SELF_TEST', '--remove', clean, leak, report, state])
        assert code == 1, code
        assert os.path.exists(clean) and not any(os.path.exists(p) for p in (leak, report, state)), 'remove'
        assert main(['--env', 'SCAN_SELF_TEST', clean]) == 0
    clean_self_test()
    print('self-test passed')
    return 0


def clean_self_test():
    """Device results with a made-up value: each form is found, then cleaned, and nothing of it is printed."""
    made_up = 'Made+up/Val&ue "7<x>\'=' + 'Zq3Zq9Xw5Kd8'
    os.environ['SCAN_SELF_TEST'] = made_up
    jwt = 'eyJhbGciOiJub25l.eyJzdWIiOiJtYWRlLXVwIn0.c2lnbmF0dXJl'
    b64 = base64.b64encode
    zipped = io.BytesIO()
    with zipfile.ZipFile(zipped, 'w', zipfile.ZIP_DEFLATED) as z:
        z.writestr('view.xml', made_up)
    text = {
        'logcat.txt': f"I UiObject2: Setting text to '{made_up}'.",
        'cut.txt': 'typed ' + made_up[:20],
        'result.json': json.dumps({'typed': made_up}),
        'unicode.json': json.dumps(made_up).replace('&', '\\u0026').replace('<', '\\u003c').replace('>', '\\u003e')
        .replace("'", '\\u0027').replace('=', '\\u003d').replace('+', '\\u002b'),
        'url.txt': 'https://example.org/?p=' + urllib.parse.quote(made_up, safe=''),
        'form.txt': 'p=' + urllib.parse.quote_plus(made_up),
        'view.xml': f'<node text="{html.escape(made_up)}"/>',
        'basic.txt': b64(f'someone:{made_up}'.encode()).decode(),
        'body.txt': b64(json.dumps({'a': 1}).encode() + made_up.encode() + b'}').decode(),
        'hex.txt': made_up.encode().hex(),
    }
    token = {
        'jwt.txt': f'result {jwt} end',
        'cookie.txt': 'Set-Cookie: __session=abcdef123456; Path=/',
        'header.txt': 'Authorization: Bearer abcdefgh12345678',
        'callback.txt': 'dat=app://callback?code=abcdefgh123456789&state=x',
        'key.txt': '-----BEGIN PRIVATE KEY-----\nAAAA\n-----END PRIVATE KEY-----',
    }
    binary = {
        'frame.png': b'\x89PNG\0' + made_up.encode(),
        'take.mp4': b'\0\0ftyp' + jwt.encode(),
        'wide.bin': made_up.encode('utf-16-le'),
        'trace.zip': zipped.getvalue(),
        'log.gz': gzip.compress(made_up.encode()),
        'broken.zip': b'PK\x03\x04 not a zip',
        'other.7z': ARCHIVES[0] + b'\0',
    }
    harmless = {'plain.txt': b'I Test: code=0 finished, cookie jar empty', 'plain.png': b'\x89PNG\0nothing'}
    out = io.StringIO()
    args = ['--tokens', '--env', 'SCAN_SELF_TEST']
    with tempfile.TemporaryDirectory() as d, contextlib.redirect_stdout(out):
        def write(root, files):
            os.makedirs(root)
            for name, data in files.items():
                with open(os.path.join(root, name), 'wb') as fh:
                    fh.write(data if isinstance(data, bytes) else data.encode())

        # Each one alone stops the upload
        for name, data in {**text, **token, **binary}.items():
            one = os.path.join(d, 'one-' + name)
            write(one, {name: data})
            assert main([*args, one]) == 1, f'not found: {name}'
        # Cleaning masks the text, deletes the rest, leaves what is harmless
        every = os.path.join(d, 'every')
        write(every, {**text, **token, **binary, **harmless})
        os.symlink('/etc/hosts', os.path.join(every, 'link'))
        assert main([*args, '--clean', every]) == 0, 'clean'
        assert set(os.listdir(every)) == {*text, *token, *harmless}, sorted(os.listdir(every))
        for name, data in harmless.items():
            assert open(os.path.join(every, name), 'rb').read() == data, name
        for name in (*text, *token):
            assert MASK in open(os.path.join(every, name), 'rb').read(), name
        # The check after cleaning does not trust the cleaning
        again = os.path.join(d, 'again')
        write(again, text)
        real, globals()['clean_path'] = clean_path, lambda *_: None
        try:
            assert main([*args, '--clean', again]) == 1, 'check after cleaning'
        finally:
            globals()['clean_path'] = real
        # Nothing to look for is a failure, not a pass
        os.environ['SCAN_SELF_TEST'] = ''
        assert main([*args, '--clean', every]) == 1, 'empty value'
        assert main(['--env-if-set', 'SCAN_SELF_TEST', every]) == 0, 'optional value'
    printed = out.getvalue()
    assert made_up not in printed and made_up[-PART:] not in printed and jwt not in printed, 'a value was printed'


if __name__ == '__main__':
    sys.exit(self_test() if sys.argv[1:] == ['--self-test'] else main(sys.argv[1:]))
