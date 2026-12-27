"""List uncovered gaps inside the code range that directly follow an unconditional end (b / blr / bctr).
Usage: python3 tools/analysis/find_code_gaps.py generated/default [min_bytes]"""
import glob, re, sys
gen = sys.argv[1]; minb = int(sys.argv[2]) if len(sys.argv) > 2 else 12
LO, HI = 0x82230000, 0x8337758C
cov = {}
for path in glob.glob(gen + '/*_recomp.*.cpp'):
    t = open(path, encoding='utf-8').read()
    for m in re.finditer(r'DEFINE_REX_FUNC\(sub_([0-9A-Fa-f]{8})\)', t):
        start = int(m.group(1), 16)
        end = t.find('\nDEFINE_REX_FUNC(', m.end())
        body = t[m.end(): end if end != -1 else len(t)]
        a = start
        for line in body.splitlines():
            s = line.strip()
            lab = re.match(r'loc_([0-9A-Fa-f]{8}):', s)
            if lab:
                a = int(lab.group(1), 16); continue
            if s.startswith('// '):
                cov[a] = s[3:]; a += 4
addrs = sorted(cov)
i = 0; out = []
prev = None
for a in addrs:
    if prev is not None and a - prev > 4:
        gap = a - prev - 4
        ins = cov[prev].split()[0]
        if gap >= minb and LO <= prev <= HI and (ins in ('blr', 'bctr') or (ins == 'b')):
            out.append((prev + 4, gap, cov[prev]))
    prev = a
for g in out: print(f'0x{g[0]:08X} gap={g[1]:5d}  after: {g[2]}')
print(len(out), 'gaps', file=sys.stderr)
