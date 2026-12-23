#!/usr/bin/env python3
"""Validasi paritas format string EN vs ID: indeks+tipe argumen
harus sama, dan % polos hanya boleh di string tanpa argumen.
Mencegah IllegalFormatException dari microcopy hasil pangkas.
Mencakup semua berkas strings*.xml (strings.xml + strings_f*.xml
per fitur), bukan hanya berkas utama."""
import glob, os, re, sys, xml.etree.ElementTree as ET

def load(p):
    d = {}
    for e in ET.parse(p).getroot():
        if e.tag == 'string':
            d[e.get('name')] = ''.join(e.itertext())
    return d

def load_dir(pattern):
    d = {}
    for p in sorted(glob.glob(pattern)):
        for k, v in load(p).items():
            if k in d:
                print(f'Duplicate key: {k} ({p})')
                sys.exit(1)
            d[k] = v
    return d

en = load_dir('app/src/main/res/values/strings*.xml')
idn = load_dir('app/src/main/res/values-in/strings*.xml')
spec = lambda s: sorted((i, t) for i, t in re.findall(r'%(?:(\d+)\$)?([a-zA-Z%])', s) if t != '%')
bad = [k for k in en if k in idn and spec(en[k]) != spec(idn[k])]
missing = [k for k in en if k not in idn] + [k for k in idn if k not in en]
if bad or missing:
    print('Format mismatch:', bad)
    print('Missing keys:', missing)
    sys.exit(1)
print(f'OK: {len(en)} string, paritas format EN/ID utuh')
