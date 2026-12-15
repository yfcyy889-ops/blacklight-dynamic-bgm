#!/usr/bin/env python3
"""Portable Java 21 builder for Blacklight-Dynamic-Music-Addon (MC 1.21.1 NeoForge)."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED, ZIP_STORED

BASE = Path(__file__).resolve().parent
DEFAULT_BGM_PACK = BASE.parent / "dist" / "Blacklight-DarkIndustrial-Placeholder-BGM.zip"
EXPECTED_SOUND_EVENTS = (
    "music.menu",
    "music.explore.city",
    "music.explore.red_zone",
    "music.stealth",
    "music.hive",
    "music.alert_chase",
    "music.horde_war",
    "music.boss.greene",
)


def load_bundled_bgm_entries(pack_zip: Path) -> dict[str, bytes]:
    """Extract sounds.json and validated OggS streams from a CC0 BGM resource pack ZIP."""
    entries: dict[str, bytes] = {}
    with ZipFile(pack_zip, "r") as zf:
        sj_raw = zf.read("assets/blacklight/sounds.json")
        sj = json.loads(sj_raw.decode("utf-8"))
        for ev in EXPECTED_SOUND_EVENTS:
            obj = sj.get(ev) or {}
            sounds = obj.get("sounds") or []
            if not sounds:
                raise ValueError(f"{pack_zip.name}: missing sound entries for {ev}")
            for item in sounds:
                name = item["name"] if isinstance(item, dict) else str(item)
                if not name.startswith("blacklight:"):
                    raise ValueError(f"{pack_zip.name}: unexpected namespace {name}")
                rel = "assets/blacklight/sounds/" + name.split(":", 1)[1] + ".ogg"
                ogg_bytes = zf.read(rel)
                if ogg_bytes[:4] != b"OggS":
                    raise ValueError(f"{pack_zip.name}: invalid OggS header in {rel}")
                entries[rel] = ogg_bytes
        entries["assets/blacklight/sounds.json"] = sj_raw
    return entries


def write_deterministic_jar(out_jar: Path, entries: dict[str, bytes]) -> None:
    with ZipFile(out_jar, "w") as zf:
        for name, data in sorted(entries.items()):
            zi = ZipInfo(name, (2026, 12, 15, 0, 0, 0))
            zi.compress_type = ZIP_STORED if name.lower().endswith(".ogg") else ZIP_DEFLATED
            zf.writestr(zi, data)


def digest(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--blacklight", type=Path, default=None, help="Path to Blacklight: Ascension NeoForge 1.21.1 JAR")
    parser.add_argument("--libs-dir", type=Path, default=None, help="Directory containing NeoForge 21.1.244+ and dependency JARs")
    parser.add_argument("--java-home", type=Path, default=None, help="Optional JDK 21 home")
    parser.add_argument("--version", default="1.0.0", help="Output JAR version tag")
    parser.add_argument(
        "--bundle-pack",
        type=Path,
        default=DEFAULT_BGM_PACK,
        help="CC0 BGM resource pack ZIP to embed directly into the Mod JAR (default: dist/Blacklight-DarkIndustrial-Placeholder-BGM.zip)",
    )
    parser.add_argument(
        "--no-bundle-pack",
        action="store_true",
        help="Build code-only 51 KB JAR without embedding the default CC0 soundtrack",
    )
    parser.add_argument(
        "--repack-existing",
        action="store_true",
        help="Preserve compiled classes from existing dist JAR and re-embed the bundled CC0 soundtrack",
    )
    args = parser.parse_args()

    target = BASE.parent / "dist"
    target.mkdir(exist_ok=True)
    out_jar = target / f"Blacklight-Dynamic-Music-Addon-{args.version}.jar"
    entries: dict[str, bytes] = {}

    if args.repack_existing:
        if not out_jar.is_file():
            raise FileNotFoundError(f"Existing JAR not found for --repack-existing: {out_jar}")
        with ZipFile(out_jar, "r") as zin:
            for info in zin.infolist():
                if info.filename.startswith("assets/blacklight/sounds/"):
                    continue
                entries[info.filename] = zin.read(info.filename)
    else:
        if args.blacklight is None or args.libs_dir is None:
            parser.error("--blacklight and --libs-dir are required unless --repack-existing is set")
        java_home = args.java_home or (Path(os.environ["JAVA_HOME"]) if os.environ.get("JAVA_HOME") else None)
        javac_bin = str(java_home / "bin" / ("javac.exe" if os.name == "nt" else "javac")) if java_home else "javac"

        dep_jars = [args.blacklight.resolve(), *sorted(args.libs_dir.resolve().rglob("*.jar"))]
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
            for folder in (classes, sources / "main/resources"):
                for file in folder.rglob("*"):
                    if file.is_file():
                        entries[file.relative_to(folder).as_posix()] = file.read_bytes()
        entries["META-INF/MANIFEST.MF"] = b"Manifest-Version: 1.0\r\n\r\n"

    if not args.no_bundle_pack:
        pack_path = args.bundle_pack.resolve()
        if not pack_path.is_file():
            raise FileNotFoundError(f"Bundled BGM pack not found: {pack_path}")
        entries.update(load_bundled_bgm_entries(pack_path))

    write_deterministic_jar(out_jar, entries)
    print(f"{digest(out_jar)}  {out_jar}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
