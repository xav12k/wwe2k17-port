"""Function-start hints from the raw bytes of the uncovered code (code_gaps.bin, written by the app at startup).

For every uncovered gap right after a function that ends in blr / bctr / b (the same gaps find_code_gaps.py lists),
the words are decoded just enough to find the terminators (blr, bctr, unconditional b): the gap's first word and every
word after a terminator is a function start. A gap is used only while every word up to its last terminator looks like
an instruction (valid primary opcode, not zero); what follows the last terminator (padding, data) is left alone.
Usage: python3 tools/analysis/hints_from_dump.py generated/default code_gaps.bin out.toml [--skip-above 0x8334AC7C]
"""
import glob, re, struct, sys, os

gen, dump, out = sys.argv[1:4]
skip_above = 0x8334AC7C  # the import thunk area: its hints fail to link ("outranked by import")
if '--skip-above' in sys.argv:
    skip_above = int(sys.argv[sys.argv.index('--skip-above') + 1], 16)
LO, HI = 0x82230000, 0x8337758C

cov = {}
for path in glob.glob(gen + '/*_recomp.*.cpp'):
    t = open(path, encoding='utf-8').read()
    a = None
    for line in t.splitlines():
        s = line.strip()
        m = re.match(r'DEFINE_REX_FUNC\(sub_([0-9A-Fa-f]{8})\)', s)
        if m:
            a = int(m.group(1), 16); continue
        lab = re.match(r'loc_([0-9A-Fa-f]{8}):', s)
        if lab:
            a = int(lab.group(1), 16); continue
        if s.startswith('// ') and a is not None:
            cov[a] = s[3:]; a += 4

mem = {}
d = open(dump, 'rb').read(); i = 0
while i < len(d):
    a, l = struct.unpack_from('<II', d, i); i += 8
    mem[a] = struct.unpack('>%dI' % (l // 4), d[i:i + l]); i += l

VALID = set([3, 4, 5, 6, 7, 8, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 23] + list(range(24, 64)))
def is_term(w):
    if w == 0x4E800020 or w == 0x4E800420: return True       # blr, bctr
    return (w >> 26) == 18 and (w & 3) == 0                    # b (AA=0, LK=0)
def valid(w): return w != 0 and (w >> 26) in VALID

existing = set()
for f in glob.glob('config/hints_scan_*.toml'):
    for m in re.finditer(r'0x([0-9A-Fa-f]{8})\s*=', open(f).read()):
        existing.add(int(m.group(1), 16))

starts = []; used = skipped = 0
for a, words in sorted(mem.items()):
    if not (LO <= a < min(HI, skip_above)): continue
    prev = a - 4
    if prev not in cov or cov[prev].split()[0] not in ('blr', 'bctr', 'b'): continue  # not right after a function end
    n = len(words)
    # cut at the last terminator
    last = -1
    for k, w in enumerate(words):
        if not valid(w): break
        if is_term(w): last = k
    if last < 0:
        skipped += 1; continue
    used += 1
    begin = True
    for k in range(last + 1):
        if begin: starts.append(a + 4 * k)
        begin = is_term(words[k])
print(f'{used} gaps used, {skipped} skipped, {len(starts)} function starts, {len([s for s in starts if s in existing])} already hinted')
with open(out, 'w') as f:
    f.write('# Function starts found in the uncovered code (tools/analysis/hints_from_dump.py, code_gaps.bin of the game)\n[functions]\n')
    for s in starts:
        if s not in existing: f.write('0x%08X = {}\n' % s)
