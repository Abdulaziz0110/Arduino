#!/usr/bin/env python3
"""Topshirishdan oldingi statik tekshiruv: ichki importlar, R.string kalitlari, format argumentlari,
@OptIn, taqiqlangan API'lar, BOM/ko'rinmas belgilar."""
import glob, os, re, sys
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
errs = []
BUILD_DIR = re.compile(r"/(?:app|core/engine)/build/|^" + re.escape(ROOT) + r"/build/")
kt = [f for f in glob.glob(ROOT + "/**/*.kt", recursive=True) if not BUILD_DIR.search(f)]
src = {f: open(f, encoding="utf-8").read() for f in kt}

# 1) ichki importlar: uz.ardumobil.* import qilingan nom loyihada e'lon qilinganmi
decl = set()
for f, s in src.items():
    pkg = re.search(r"^package\s+([\w.]+)", s, re.M).group(1)
    for m in re.finditer(r"^\s*(?:(?:data|sealed|enum|private|internal|abstract|open|fun)\s+)*(?:class|object|interface)\s+(\w+)", s, re.M):
        decl.add(pkg + "." + m.group(1))
    for m in re.finditer(r"^(?:fun|val)\s+(?:<[^>]+>\s+)?(\w+)", s, re.M):
        decl.add(pkg + "." + m.group(1))
    for m in re.finditer(r"^(?:private\s+)?(?:val|const val)\s+(\w+)", s, re.M):
        decl.add(pkg + "." + m.group(1))
decl.add("uz.ardumobil.app.R"); decl.add("uz.ardumobil.app.BuildConfig")
for f, s in src.items():
    for m in re.finditer(r"^import\s+(uz\.ardumobil\.[\w.]+)", s, re.M):
        name = m.group(1)
        if name not in decl and not any(name.startswith(d + ".") for d in decl):
            errs.append(f"import topilmadi: {name} ({os.path.basename(f)})")

# 2) R.string kalitlari va format argumentlari
sx = open(ROOT + "/app/src/main/res/values/strings.xml", encoding="utf-8").read()
strings = dict(re.findall(r'<string name="([^"]+)">(.*?)</string>', sx, re.S))
for n, v in strings.items():
    args = re.findall(r"%(\d)\$([sd])", v)
    if not args and "%" in v: errs.append(f"argumentsiz matnda %: {n}")
    if args and re.search(r"%(?!\d\$[sd]|%)", v.replace("%%", "")): errs.append(f"yolg'iz % : {n}")
    if re.search(r"(?<!\\)'", v): errs.append(f"apostrof qochirilmagan: {n}")
    idx = sorted(int(a[0]) for a in args)
    if idx != list(range(1, len(idx) + 1)): errs.append(f"argument raqamlari ketma-ket emas: {n}")
allsrc = "\n".join(src.values())
for k in set(re.findall(r"R\.string\.(\w+)", allsrc)):
    if k not in strings: errs.append(f"strings.xml da yo'q: {k}")
for m in re.finditer(r"(?:stringResource|getString)\(\s*R\.string\.(\w+)\s*((?:,[^()]*(?:\([^()]*\))?[^()]*)*)\)", allsrc):
    n, rest = m.group(1), m.group(2)
    given = len([x for x in re.split(r",(?![^(]*\))", rest)[1:] if x.strip()]) if rest.strip() else 0
    need = len(set(re.findall(r"%(\d)\$", strings.get(n, ""))))
    if given != need: errs.append(f"argument soni mos emas: {n} berilgan={given} kerak={need}")

# 3) @OptIn: tajribaviy API'lar
experimental = ["TopAppBar(", "FlowRow(", "DatePicker(", "combinedClickable(", ".debounce(", "ExposedDropdownMenuBox("]
for f, s in src.items():
    for e in experimental:
        if e in s and "@OptIn" not in s and "OptIn(" not in s:
            errs.append(f"@OptIn yo'q ({e}): {os.path.basename(f)}")

# 4) taqiqlangan
for f, s in src.items():
    for pat, why in [(r"!!", "!!"), (r"\brunBlocking\b", "runBlocking"), (r"\.removeFirst\(\)", "removeFirst()"),
                     (r"\.removeLast\(\)", "removeLast()"), (r"\.reversed\(\)", "reversed()"), (r"fallbackToDestructiveMigration", "fallbackToDestructiveMigration")]:
        if re.search(pat, s): errs.append(f"taqiqlangan {why}: {os.path.basename(f)}")
    # composable chaqiruvi try ichida, stringResource lambdalar ichida (oddiy tekshiruv)
    for m in re.finditer(r"onClick\s*=\s*\{[^{}]*stringResource", s): errs.append(f"onClick ichida stringResource: {os.path.basename(f)}")
    for m in re.finditer(r"launch\s*\{[^{}]*stringResource", s): errs.append(f"launch ichida stringResource: {os.path.basename(f)}")
    if re.search(r"(?<!remember \{ )(?<!remember\{)mutableStateOf\(", re.sub(r"remember(?:Saveable)?\s*\{\s*mutableStateOf", "", s)):
        errs.append(f"remember'siz mutableStateOf: {os.path.basename(f)}")
    if "PendingIntent.get" in s and "FLAG_IMMUTABLE" not in s: errs.append(f"PendingIntent FLAG_IMMUTABLE yo'q: {os.path.basename(f)}")

# 5) BOM / ko'rinmas belgilar
for f in glob.glob(ROOT + "/**/*", recursive=True):
    if BUILD_DIR.search(f) or "/jniLibs/" in f or not os.path.isfile(f): continue
    if not f.endswith((".kt", ".kts", ".xml", ".toml", ".ino", ".yml", ".md", ".sh", ".py", ".properties")): continue
    t = open(f, encoding="utf-8").read()
    for ch in [chr(c) for c in (0xFEFF, 0x00A0, 0x200B, 0x200C, 0x200D, 0x2060)]:
        if ch in t: errs.append(f"ko'rinmas belgi U+{ord(ch):04X}: {f}")

print("\n".join(errs) if errs else "VERIFY OK: importlar, R.string, format, OptIn, taqiqlar, BOM - toza")
sys.exit(1 if errs else 0)
