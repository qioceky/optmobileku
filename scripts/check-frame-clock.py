#!/usr/bin/env python3
"""Gerbang: animasi Compose butuh MonotonicFrameClock di CoroutineContext.

animateScroll*/Animatable.animateTo/withFrameNanos melempar
IllegalStateException bila diluncurkan dari scope buatan sendiri
(CoroutineScope(Dispatchers.Main), lifecycleScope, scope callback)
karena konteksnya tidak membawa MonotonicFrameClock. Scope yang aman:
rememberCoroutineScope() dan LaunchedEffect (keduanya dari komposisi).

Aturan statis sederhana:
- Setiap panggilan animateScrollTo/animateScrollToItem/animateScrollBy/
  animateTo/withFrameNanos di dalam blok `X.launch { ... }` hanya boleh
  bila X adalah variabel yang di berkas yang sama diisi
  rememberCoroutineScope(). Penerima berantai (mis. TermSession.scope)
  selalu ditolak.
- Panggilan di luar blok launch hanya boleh di dalam LaunchedEffect.
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "app/src/main/java"
ANIMATE = re.compile(
    r"\.(animateScrollToItem|animateScrollTo|animateScrollBy|animateTo)\s*\("
    r"|\bwithFrameNanos\s*\("
)
LAUNCH = re.compile(r"([A-Za-z_][\w.]*)\.launch\s*\{")
SAFE_ASSIGN = re.compile(r"val\s+(\w+)\s*=\s*rememberCoroutineScope\s*\(")
LAUNCHED_EFFECT = re.compile(r"\bLaunchedEffect\s*\(")


def block_span(text, open_brace):
    depth = 0
    for i in range(open_brace, len(text)):
        if text[i] == "{":
            depth += 1
        elif text[i] == "}":
            depth -= 1
            if depth == 0:
                return open_brace, i
    return open_brace, len(text)


def main():
    problems = []
    for path in sorted(SRC.rglob("*.kt")):
        text = path.read_text(encoding="utf-8")
        safe_scopes = set(SAFE_ASSIGN.findall(text))
        launch_blocks = []
        for m in LAUNCH.finditer(text):
            start, end = block_span(text, m.end() - 1)
            launch_blocks.append((start, end, m.group(1)))
        effect_blocks = []
        for m in LAUNCHED_EFFECT.finditer(text):
            # Lewati argumen berkurung bersarang, ambil "{" pembuka bloknya.
            depth = 0
            i = m.end() - 1
            while i < len(text):
                if text[i] == "(":
                    depth += 1
                elif text[i] == ")":
                    depth -= 1
                    if depth == 0:
                        break
                i += 1
            brace = text.find("{", i)
            if brace != -1:
                effect_blocks.append(block_span(text, brace))
        for m in ANIMATE.finditer(text):
            pos = m.start()
            line = text.count("\n", 0, pos) + 1
            rel = path.relative_to(ROOT)
            enclosing = [r for s, e, r in launch_blocks if s <= pos <= e]
            if enclosing:
                receiver = enclosing[-1]
                if receiver not in safe_scopes:
                    problems.append(
                        f"{rel}:{line}: animasi diluncurkan dari '{receiver}.launch' "
                        f"yang bukan rememberCoroutineScope (tanpa MonotonicFrameClock)"
                    )
            elif not any(s <= pos <= e for s, e in effect_blocks):
                problems.append(
                    f"{rel}:{line}: animasi di luar LaunchedEffect/rememberCoroutineScope "
                    f"(tanpa MonotonicFrameClock)"
                )
    if problems:
        print("GAGAL cek frame clock:")
        for p in problems:
            print(" -", p)
        return 1
    print("OK: semua animasi scroll/frame berada di scope komposisi.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
