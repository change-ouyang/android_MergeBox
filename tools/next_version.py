#!/usr/bin/env python3
"""计算 MergeBox 下一个版本号，按 major.minor.patch（每段 0-99）进位。

规则：
  1.0.99  -> 1.1.0
  1.99.99 -> 2.0.0
  尚未发版（version.json 不存在）-> 1.0.0

输出到 stdout，供 GitHub Actions 写入 $GITHUB_ENV：
  MERGEBOX_VERSION=1.0.1
  MERGEBOX_VERSION_CODE=10001

versionCode 由版本三段直接计算，保证严格单调递增（Android 覆盖安装要求）：
  major * 10000 + minor * 100 + patch
"""
import json
import re
import sys
from pathlib import Path

MAX_SEGMENT = 99
VERSION_RE = re.compile(r"^(\d+)\.(\d+)\.(\d+)$")


def bump(version: str) -> tuple[int, int, int]:
    m = VERSION_RE.match(version.strip())
    if not m:
        raise ValueError(f"非法版本号: {version!r}")
    major, minor, patch = (int(x) for x in m.groups())
    patch += 1
    if patch > MAX_SEGMENT:
        patch = 0
        minor += 1
        if minor > MAX_SEGMENT:
            minor = 0
            major += 1
    return major, minor, patch


def version_code(major: int, minor: int, patch: int) -> int:
    return major * 10000 + minor * 100 + patch


def main() -> int:
    manifest = Path(sys.argv[1]) if len(sys.argv) > 1 else Path("docs/version.json")
    if not manifest.is_file():
        # 尚未发过版：第一版是 1.0.0
        major, minor, patch = 1, 0, 0
    else:
        current = "0.0.0"
        try:
            data = json.loads(manifest.read_text(encoding="utf-8"))
            raw = str(data.get("versionName", ""))
            if VERSION_RE.match(raw):
                current = raw
        except (ValueError, OSError) as e:
            print(f"warning: 读取 {manifest} 失败，按 0.0.0 进位: {e}", file=sys.stderr)
        major, minor, patch = bump(current)

    print(f"MERGEBOX_VERSION={major}.{minor}.{patch}")
    print(f"MERGEBOX_VERSION_CODE={version_code(major, minor, patch)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
