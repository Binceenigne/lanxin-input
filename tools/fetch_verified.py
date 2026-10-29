"""Build-only public downloads: domestic mirrors first, pinned digest, resumable atomic install."""
from pathlib import Path
import hashlib
import http.client
import json
import os
import re
import urllib.request


def sha(path):
    with Path(path).open('rb') as stream:
        digest = hashlib.sha256()
        for block in iter(lambda: stream.read(1024 * 1024), b''):
            digest.update(block)
        return digest.hexdigest()


def public_sources(url):
    """Independent HTTPS proxies are transport only; never an authority for a digest."""
    if url.startswith(('https://github.com/', 'https://raw.githubusercontent.com/', 'https://codeload.github.com/')):
        alternative = url
        if url.startswith('https://codeload.github.com/'):
            # Ghfast accepts GitHub archive URLs, while its codeload hostname is rejected.
            owner, repo, kind, revision = url.removeprefix('https://codeload.github.com/').split('/', 3)
            if kind == 'tar.gz':
                alternative = f'https://github.com/{owner}/{repo}/archive/{revision}.tar.gz'
        return ['https://gh-proxy.com/' + url, 'https://ghfast.top/' + alternative, url]
    if url.startswith('https://huggingface.co/'):
        return [url.replace('https://huggingface.co/', 'https://hf-mirror.com/', 1), url]
    return [url]


def download(url, destination, digest, *, sources=None, size=None, offline=False):
    destination = Path(destination)
    if not re.fullmatch('[a-f0-9]{64}', digest):
        raise ValueError('Missing fixed SHA-256')
    def valid(path):
        return path.is_file() and (size is None or path.stat().st_size == size) and sha(path) == digest
    if valid(destination):
        return destination
    if offline:
        raise RuntimeError('Verified resource not cached: ' + destination.name)
    candidates = list(sources or public_sources(url))
    if not candidates or any(not item.startswith('https://') for item in candidates):
        raise ValueError('Public downloads require HTTPS')
    destination.parent.mkdir(parents=True, exist_ok=True)
    part = destination.with_name(destination.name + '.part')
    marker = destination.with_name(destination.name + '.part.json')
    try:
        stamp = json.loads(marker.read_text())
    except (OSError, ValueError):
        stamp = {}
    if stamp.get('sha256') != digest:
        part.unlink(missing_ok=True)
    # After a process restart, first try the same source that produced the resumable bytes.
    if stamp.get('source') in candidates:
        candidates.remove(stamp['source']); candidates.insert(0, stamp['source'])
    failures = []
    for source in candidates:
        if part.is_file() and valid(part):
            os.replace(part, destination); marker.unlink(missing_ok=True); return destination
        if stamp.get('source') != source:
            part.unlink(missing_ok=True)
        stamp = {'sha256': digest, 'source': source}
        marker.write_text(json.dumps(stamp), encoding='utf-8')
        try:
            offset = part.stat().st_size if part.exists() else 0
            headers = {'User-Agent': 'LanxinIME-source-bootstrap/1', 'Accept-Encoding': 'identity'}
            if offset:
                headers['Range'] = f'bytes={offset}-'
            request = urllib.request.Request(source, headers=headers)
            with urllib.request.urlopen(request, timeout=30) as response:
                if not response.url.startswith('https://'):
                    raise RuntimeError('Refusing non-HTTPS redirect')
                if response.status == 206:
                    match = re.fullmatch(r'bytes (\d+)-(\d+)/(\d+)', response.headers.get('Content-Range', ''))
                    if not match or int(match[1]) != offset or (size is not None and int(match[3]) != size):
                        raise RuntimeError('Invalid byte range')
                elif response.status == 200:
                    offset = 0
                else:
                    raise RuntimeError('Unexpected HTTP status ' + str(response.status))
                with part.open('ab' if offset else 'wb') as stream:
                    while block := response.read(1024 * 1024):
                        if size is not None and stream.tell() + len(block) > size:
                            raise RuntimeError('Resource exceeds pinned size')
                        stream.write(block)
                    stream.flush(); os.fsync(stream.fileno())
            if not valid(part):
                part.unlink(missing_ok=True)
                raise RuntimeError('SHA-256/size mismatch; refused unverified bytes')
            os.replace(part, destination); marker.unlink(missing_ok=True)
            return destination
        except (OSError, RuntimeError, http.client.HTTPException) as error:
            failures.append(source.split('/')[2] + ': ' + str(error))
    raise RuntimeError('All fixed sources failed for ' + destination.name + ': ' + '; '.join(failures))
