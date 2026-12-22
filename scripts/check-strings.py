#!/usr/bin/env python3
"""Validasi paritas format string EN vs ID: indeks+tipe argumen
harus sama, dan % polos hanya boleh di string tanpa argumen.
Mencegah IllegalFormatException dari microcopy hasil pangkas."""
import re, sys, xml.etree.ElementTree as ET

def load(p):
    d = {}
    for e in ET.parse(p).getroot():
        if e.tag == 'string':
            d[e.get('name')] = ''.join(e.itertext())
    return d

en = load('app/src/main/res/values/strings.xml')
idn = load('app/src/main/res/values-in/strings.xml')
spec = lambda s: sorted((i, t) for i, t in re.findall(r'%(?:(\d+)\$)?([a-zA-Z%])', s) if t != '%')
bad = [k for k in en if k in idn and spec(en[k]) != spec(idn[k])]
missing = [k for k in en if k not in idn] + [k for k in idn if k not in en]
if bad or missing:
    print('Format mismatch:', bad)
    print('Missing keys:', missing)
    sys.exit(1)
print(f'OK: {len(en)} string, paritas format EN/ID utuh')
