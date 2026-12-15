#!/usr/bin/env python3
"""Portable Java 21 builder for Blacklight-Dynamic-Music-Addon (MC 1.21.1 NeoForge)."""
from __future__ import annotations

import argparse
import hashlib
import os
from pathlib import Path
import subprocess
import sys
import tempfile
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

BASE = Path(__file__).resolve().parent


def digest(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--blacklight", type=Path, required=True, help="Path to Blacklight: Ascension NeoForge 1.21.1 JAR")
    parser.add_argument("--libs-dir", type=Path, required=True, help="Directory containing NeoForge 21.1.244+ and dependency JARs")
    parser.add_argument("--java-home", type=Path, default=None, help="Optional JDK 21 home")
    parser.add_argument("--version", default="1.0.0", help="Output JAR version tag")
    args = parser.parse_args()

    java_home = args.java_home or (Path(os.environ["JAVA_HOME"]) if os.environ.get("JAVA_HOME") else None)
    javac_bin = str(java_home / "bin" / ("javac.exe" if os.name == "nt" else "javac")) if java_home else "javac"

    dep_jars = [args.blacklight.resolve(), *sorted(args.libs_dir.resolve().rglob("*.jar"))]
    target = BASE.parent / "dist"
    target.mkdir(exist_ok=True)
    sources = BASE / "src"

    with tempfile.TemporaryDirectory(prefix="bl_music_addon_") as td:
        work = Path(td)
        classes = work / "classes"
        classes.mkdir()
        argfile = work / "compiler.args"
        argfile.write_text('-cp\n"' + os.pathsep.join(p.as_posix() for p in dep_jars) + '"\n', encoding="utf-8")
        subprocess.run(
            [javac_bin, "-J-Xmx512m", "-proc:none", "-encoding", "UTF-8", "--release", "21",
             "-d", str(classes), "@" + str(argfile),
             *[str(p) for p in sorted((sources / "main/java").rglob("*.java"))]],
            check=True,
        )
        out_jar = target / f"Blacklight-Dynamic-Music-Addon-{args.version}.jar"
        entries = {}
        for folder in (classes, sources / "main/resources"):
            for file in folder.rglob("*"):
                if file.is_file():
                    entries[file.relative_to(folder).as_posix()] = file.read_bytes()
        entries["META-INF/MANIFEST.MF"] = b"Manifest-Version: 1.0\r\n\r\n"
        with ZipFile(out_jar, "w") as zf:
            for name, data in sorted(entries.items()):
                zi = ZipInfo(name, (2026, 12, 15, 0, 0, 0))
                zi.compress_type = ZIP_DEFLATED
                zf.writestr(zi, data)
    print(f"{digest(out_jar)}  {out_jar}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
