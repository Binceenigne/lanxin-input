"""Collect ONLY the named opt-in synthetic audit directory, optionally following it.

No whole-app export, user preferences, clipboard, key/audio logs, or network calls.
"""
import argparse
import io
import json
from pathlib import Path, PurePosixPath
import re
import subprocess
import tarfile
import time

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--adb',required=True)
    parser.add_argument('--serial',required=True)
    parser.add_argument('--profile',required=True,help='Exact test directory, e.g. ifly-final-offline')
    parser.add_argument('--output',required=True,type=Path)
    parser.add_argument('--follow',action='store_true')
    parser.add_argument('--expected',type=int,default=963)
    args=parser.parse_args()
    if not re.fullmatch(r'(ifly|lanxin)-[a-z0-9_-]{1,40}',args.profile):raise SystemExit('Only named synthetic UI audit profiles are allowed')
    args.output.mkdir(parents=True,exist_ok=True);previous=-1
    for _ in range(180 if args.follow else 1):
        data=subprocess.check_output([args.adb,'-s',args.serial,'exec-out','run-as','me.djyx.modularime',
            'tar','-C','files/pinyin-correction-audit','-cf','-',args.profile],timeout=90)
        with tarfile.open(fileobj=io.BytesIO(data)) as archive:
            for member in archive.getmembers():
                path=PurePosixPath(member.name)
                if path.is_absolute() or '..' in path.parts or not path.parts or path.parts[0]!=args.profile or member.issym() or member.islnk():
                    raise ValueError('Unexpected member outside the requested synthetic profile')
            archive.extractall(args.output,filter='data')
        rows=[]
        for file in (args.output/args.profile).glob('results-*.jsonl'):
            raw=file.read_text(encoding='utf-8')
            # A capture may race the last append. Never interpret a partial record.
            lines=raw.splitlines();lines=lines if raw.endswith('\n') else lines[:-1]
            rows.extend(json.loads(line) for line in lines)
        count=len(rows)
        if count!=previous:print(json.dumps(dict(profile=args.profile,cases=count,expected=args.expected)),flush=True);previous=count
        if count>=args.expected or not args.follow:return
        time.sleep(45)
    raise SystemExit('Collection deadline reached; partial evidence preserved')

if __name__=='__main__':main()
