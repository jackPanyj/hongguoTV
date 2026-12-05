#!/usr/bin/env python3
"""Release notes for the perf build, shown in the TV's update prompt and on the GitHub release.

Usage: perf-notes.py <previous-tag-or-empty> <head-ref>

Prefers the Chinese "更新说明：" bullets the daily sync writes into its merge commit; otherwise
falls back to cleaned-up commit subjects. Prints at most MAX_LINES bullets.
"""
import re
import subprocess
import sys

MAX_LINES = 8
SKIP = re.compile(
    r"^(chore|test|tests|ci|docs|style|refactor|build|merge)\b|^(准备)?发布|prepare|bump|release notes|"
    r"发布说明|^Merge ", re.I)
PREFIX = re.compile(r"^[a-z]+(\([^)]*\))?!?:\s*", re.I)
SUFFIXES = [
    re.compile(r"\s*[(（]#\d+[)）]$"),                      # (#195)
    re.compile(r"\s*[(（]\s*v?\d+(\.\d+)+\s*[)）]$"),         # （0.16.25）
    re.compile(r"[，,]\s*(并)?发布\s*v?\d+(\.\d+)+$"),        # ，发布 0.16.31
    re.compile(r"\s+(for|in)\s+v?\d+(\.\d+)+$", re.I),       # for 0.16.30
]


def git(*args: str) -> str:
    return subprocess.run(["git", *args], check=True, capture_output=True, text=True).stdout


def clean(subject: str) -> str:
    s = PREFIX.sub("", subject.strip())
    for pattern in SUFFIXES:
        s = pattern.sub("", s)
    s = s.strip(" 。.")
    return s[:1].upper() + s[1:] if s and s[0].isascii() else s


def sync_notes(rng: str) -> list[str]:
    """Bullets under a line '更新说明：' in merge commit bodies, oldest first."""
    out: list[str] = []
    for body in reversed(git("log", "--merges", "--format=%B%x00", rng).split("\0")):
        lines = body.splitlines()
        for i, line in enumerate(lines):
            if line.strip().rstrip("：:") == "更新说明":
                for item in lines[i + 1:]:
                    item = item.strip()
                    if not item.startswith(("-", "•", "*")):
                        break
                    out.append(item.lstrip("-•* ").strip())
    return out


def subject_notes(rng: str) -> list[str]:
    out: list[str] = []
    for subject in reversed(git("log", "--no-merges", "--format=%s", rng).splitlines()):
        if not subject.strip() or SKIP.search(subject):
            continue
        line = clean(subject)
        if line and len(line) >= 4:
            out.append(line)
    return out


def notes(prev: str, head: str) -> list[str]:
    rng = f"{prev}..{head}" if prev else head
    seen: set[str] = set()
    result: list[str] = []
    for line in sync_notes(rng) or subject_notes(rng):
        if line not in seen:
            seen.add(line)
            result.append(line)
    if len(result) > MAX_LINES:
        rest = len(result) - MAX_LINES
        result = result[-MAX_LINES:] + [f"另有 {rest} 项较早的改动"]
    return result


if __name__ == "__main__":
    prev = sys.argv[1] if len(sys.argv) > 1 else ""
    head = sys.argv[2] if len(sys.argv) > 2 else "HEAD"
    lines = notes(prev, head)
    print("\n".join(f"· {line}" for line in lines) if lines else "· 稳定性和兼容性改进")
