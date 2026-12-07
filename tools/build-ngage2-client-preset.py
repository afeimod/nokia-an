#!/usr/bin/env python3
"""Extract only N-Gage2 client, installer and their package dependency closure from data.zip."""
import argparse
import hashlib
import json
from pathlib import Path
import struct
import zipfile

ROOT = Path(__file__).resolve().parents[1]
EXPECTED = {'20003b78', '20007b38', '101f978e', '10202be9', '102755aa', '10282872',
            '10282cea', '2000106c', '20008554', '2000a2af', '2000f866'}

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('source', type=Path, nargs='?', default=ROOT/'data.zip')
    p.add_argument('--check', action='store_true')
    args = p.parse_args()
    dest = ROOT/'app/src/main/assets/presets/ngage2-client.zip'
    with zipfile.ZipFile(args.source) as z:
        files = {i.filename.lower(): i.filename for i in z.infolist() if not i.is_dir()}
        registries = {n.split('/')[-2]: z.read(real) for n, real in files.items()
                      if n.startswith('data/drives/c/sys/install/sisregistry/') and n.endswith('.reg')}
        closure, pending = set(), ['20003b78', '20007b38']
        # The EKA registry serializes dependencies/embedded package identities as uint32 LE.
        # Follow all installed package UID references conservatively, then check the exact inspected set.
        while pending:
            uid = pending.pop()
            if uid in closure:
                continue
            closure.add(uid)
            pending += [k for k in registries if k != uid and k not in closure
                        and struct.pack('<I', int(k, 16)) in registries[uid]]
        if closure != EXPECTED:
            raise SystemExit('N-Gage2 package closure changed: '+str(closure))
        selected = {}
        records = {}
        for uid in sorted(closure):
            registry = registries[uid].lower()
            names = []
            for normalized, real in files.items():
                parts = normalized.split('/')
                if len(parts) < 4 or parts[:2] != ['data', 'drives'] or parts[2] not in ('c', 'e'):
                    continue
                guest = (parts[2]+':\\'+'\\'.join(parts[3:])).encode('ascii', 'ignore')
                if guest in registry or normalized.startswith('data/drives/c/sys/install/sisregistry/'+uid+'/'):
                    selected[real] = z.read(real)
                    names.append(real)
            records[uid] = sorted(names)
        # E32 executable and APA resource headers must advertise the real app UIDs.
        for uid, exe in [(0x20007b38, 'data/drives/c/sys/bin/ngiinstaller.exe'),
                         (0x20003b78, 'data/drives/e/sys/bin/ngiplay0x20003b78.exe')]:
            real = files[exe]
            if real not in selected or struct.unpack_from('<I', selected[real], 8)[0] != uid:
                raise SystemExit('Missing or mismatched executable: '+exe)
            if not any('/10003a3f/' in n.lower() and struct.unpack_from('<I', b, 8)[0] == uid
                       for n, b in selected.items() if len(b) >= 12):
                raise SystemExit('Missing application registry UID '+hex(uid))
        manifest = {'source_sha256': hashlib.sha256(args.source.read_bytes()).hexdigest(),
                    'installer_uid': '0x20007B38', 'games_uid': '0x20003B78', 'packages': records,
                    'files': {n: {'bytes': len(b), 'sha256': hashlib.sha256(b).hexdigest()}
                              for n,b in sorted(selected.items())}}
        mp = dest.with_suffix('.manifest.json')
        if args.check:
            with zipfile.ZipFile(dest) as artifact:
                if set(artifact.namelist()) != set(selected):
                    raise SystemExit('N-Gage2 artifact inventory mismatch')
                for n,b in selected.items():
                    if artifact.read(n) != b:
                        raise SystemExit('N-Gage2 artifact bytes mismatch: '+n)
            if json.loads(mp.read_text()) != manifest:
                raise SystemExit('N-Gage2 manifest mismatch')
        else:
            if dest.exists() or mp.exists():
                raise SystemExit('Output exists; use --check')
            with zipfile.ZipFile(dest, 'w', compression=zipfile.ZIP_DEFLATED, compresslevel=9) as output:
                for n,b in sorted(selected.items()):
                    info=zipfile.ZipInfo(n,(2026,1,1,0,0,0)); info.compress_type=zipfile.ZIP_DEFLATED
                    info.external_attr=0o100644<<16; output.writestr(info,b)
            mp.write_text(json.dumps(manifest, ensure_ascii=False, indent=2)+'\n')
    print('N-Gage2 client verified:',len(closure),'packages,',len(selected),'files,',sum(map(len,selected.values())),'bytes')

if __name__ == '__main__':
    main()
