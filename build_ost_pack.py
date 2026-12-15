#!/usr/bin/env python3
"""
Blacklight: Ascension — One-Click Prototype 1 OST / Custom Soundtrack Resource Pack Builder.

Features:
- Accepts .mp3, .flac, .wav, .ogg, .m4a, .aac, .opus, .wma, .mp4, .webm, .mkv, .mov
- Auto-classifies all 21 official Prototype (2009) OST tracks (+ P1 UST & P2 aliases) into the 8 Blacklight cues
- Auto-skips whole-album compilation videos (default > 20 min) and duplicate titles so the pack stays clean
- Parallel FFmpeg transcoding to 44.1kHz stereo Ogg Vorbis with EBU R128 loudness normalization (-15 LUFS)
- Generates MC 1.21.1 pack.mcmeta (compatible with 1.20.1-1.21.4) and assets/blacklight/sounds.json (stream: true)
"""

from __future__ import annotations

import argparse
from concurrent.futures import ThreadPoolExecutor, as_completed
import json
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

SUPPORTED_EXTS = {
    ".ogg", ".mp3", ".flac", ".wav", ".m4a", ".aac", ".opus", ".wma",
    ".mp4", ".webm", ".mkv", ".mov",
}


def normalize_text(name: str) -> str:
    s = name.lower()
    s = re.sub(r"[\[\(\{][^\]\)\}]*[\]\)\}]", " ", s)
    s = re.sub(r"[_\-\.]+", " ", s)
    s = re.sub(r"[^a-z0-9\u4e00-\u9fff ]+", " ", s)
    return re.sub(r"\s+", " ", s).strip()


def extract_leading_track_num(stem: str) -> int | None:
    m = re.match(r"^\s*(?:track\s*)?0?(\d{1,2})(?:\s*[\-\._\)\s])", stem.lower())
    if not m:
        return None
    n = int(m.group(1))
    return n if 1 <= n <= 21 else None


def probe_duration_sec(path: Path) -> float | None:
    if shutil.which("ffprobe") is None:
        return None
    try:
        out = subprocess.check_output(
            [
                "ffprobe", "-v", "error",
                "-show_entries", "format=duration",
                "-of", "default=noprint_wrappers=1:nokey=1",
                str(path),
            ],
            text=True,
            encoding="utf-8",
            errors="replace",
            stderr=subprocess.DEVNULL,
        ).strip()
        return float(out) if out else None
    except Exception:
        return None


def alias_matches(alias_norm: str, stem_norm: str) -> bool:
    if not alias_norm or not stem_norm:
        return False
    # Enforce word boundaries for ASCII aliases so "war" never matches "forward", "nest" never matches "honest", etc.
    if all(ord(ch) < 128 for ch in alias_norm):
        return re.search(rf"(?<![a-z0-9]){re.escape(alias_norm)}(?![a-z0-9])", stem_norm) is not None
    return alias_norm in stem_norm


def classify_file(path: Path, input_root: Path, track_map: dict, fallback_slot: str | None) -> tuple[str | None, str]:
    slots: dict = track_map["slots"]

    # 1. Explicit parent folder match (e.g. input_ost/boss/anything.mp3)
    try:
        rel_parts = path.relative_to(input_root).parts
    except ValueError:
        rel_parts = (path.name,)
    for part in rel_parts[:-1]:
        pnorm = part.lower().strip()
        if pnorm in slots:
            return pnorm, f"folder:{pnorm}"

    stem_norm = normalize_text(path.stem)

    # 2. Exact prefix match (e.g. boss_theme.mp3, alert_chase_01.wav)
    for slot_id in slots:
        if stem_norm == slot_id or stem_norm.startswith(slot_id + " "):
            return slot_id, f"prefix:{slot_id}"

    # 3. Title / alias word-bounded match (longest alias wins for accuracy)
    best_slot = None
    best_alias = ""
    for slot_id, info in slots.items():
        for alias in info.get("aliases", []):
            anorm = normalize_text(alias)
            if alias_matches(anorm, stem_norm) and len(anorm) > len(best_alias):
                best_slot = slot_id
                best_alias = anorm
    if best_slot is not None:
        return best_slot, f"title:{best_alias}"

    # 4. Prototype 1 official 21-track number match (when filename starts with 01..21)
    track_no = extract_leading_track_num(path.stem)
    if track_no is not None:
        for slot_id, info in slots.items():
            if track_no in info.get("p1_track_numbers", []):
                return slot_id, f"p1_track_no:{track_no:02d}"

    if fallback_slot and fallback_slot in slots:
        return fallback_slot, f"fallback:{fallback_slot}"
    return None, "unmatched"


def transcode_to_ogg(src: Path, dst: Path, quality: int, normalize_lufs: bool) -> None:
    dst.parent.mkdir(parents=True, exist_ok=True)
    cmd = [
        "ffmpeg", "-y", "-hide_banner", "-loglevel", "error",
        "-i", str(src),
        "-vn",
        "-ac", "2",
        "-ar", "44100",
    ]
    if normalize_lufs:
        cmd += ["-af", "loudnorm=I=-15:TP=-1.5:LRA=11"]
    cmd += [
        "-c:a", "libvorbis",
        "-q:a", str(quality),
        str(dst),
    ]
    res = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace")
    if res.returncode != 0:
        raise RuntimeError(f"ffmpeg failed on {src.name}: {res.stderr.strip()}")


def main() -> int:
    script_dir = Path(__file__).resolve().parent
    parser = argparse.ArgumentParser(description="Build a Minecraft 1.21.1 Blacklight OST resource pack.")
    parser.add_argument("--input", type=Path, default=script_dir / "input_ost", help="Input folder containing audio/video files")
    parser.add_argument("--map", type=Path, default=script_dir / "prototype1_track_map.json", help="Track mapping JSON")
    parser.add_argument("--output", type=Path, default=script_dir / "output" / "Blacklight-Custom-BGM-Pack.zip", help="Output .zip path")
    parser.add_argument("--pack-name", default="Blacklight: Ascension — Custom Dynamic BGM Pack", help="Resource pack description")
    parser.add_argument("--quality", type=int, default=5, help="Ogg Vorbis quality 0..10 (default: 5)")
    parser.add_argument("--workers", type=int, default=4, help="Parallel FFmpeg workers (default: 4)")
    parser.add_argument("--max-duration-sec", type=float, default=1200.0,
                        help="Skip full-album compilation files longer than this many seconds (0 to disable; default: 1200)")
    parser.add_argument("--no-dedup", action="store_true", help="Do not deduplicate multiple files matching the same track title")
    parser.add_argument("--no-loudnorm", action="store_true", help="Skip EBU R128 loudness normalization")
    parser.add_argument("--unmatched", default="skip", choices=["skip", "menu", "city", "red_zone", "stealth", "hive", "alert_chase", "horde_war", "boss"],
                        help="Where to place audio files whose name doesn't match any rule (default: skip)")
    parser.add_argument("--install-to", type=Path, default=None, help="Optional Minecraft resourcepacks/ folder to copy the built zip into")
    args = parser.parse_args()

    if shutil.which("ffmpeg") is None:
        print("[ERROR] ffmpeg not found in PATH. Please install FFmpeg first.", file=sys.stderr)
        return 2

    if not args.map.is_file():
        print(f"[ERROR] Track map not found: {args.map}", file=sys.stderr)
        return 2

    track_map = json.loads(args.map.read_text(encoding="utf-8"))
    if args.input == script_dir / "input_ost":
        args.input.mkdir(parents=True, exist_ok=True)
        for slot_id in track_map["slots"]:
            (args.input / slot_id).mkdir(exist_ok=True)

    audio_files = sorted(
        p for p in args.input.rglob("*")
        if p.is_file() and p.suffix.lower() in SUPPORTED_EXTS
    )
    if not audio_files:
        print(f"[INFO] Input directory is empty: {args.input}")
        print("       Drop your Prototype 1 OST (or custom) audio files into input_ost/ (or its 8 slot subfolders) and re-run.")
        return 1

    # Prefer clean filenames without " (1)" / " (2)" copy suffixes first so dedup keeps the canonical file.
    def sort_key(p: Path) -> tuple[int, int, str]:
        has_copy_suffix = 1 if re.search(r"\(\d+\)\s*$", p.stem) else 0
        has_non_ascii = 1 if any(ord(ch) > 127 for ch in p.stem) else 0
        return (has_copy_suffix, has_non_ascii, p.name.lower())

    audio_files.sort(key=sort_key)

    fallback_slot = None if args.unmatched == "skip" else args.unmatched
    slot_buckets: dict[str, list[tuple[Path, str, float | None]]] = {k: [] for k in track_map["slots"]}
    seen_titles: set[str] = set()
    skipped_log: list[str] = []

    for f in audio_files:
        dur = probe_duration_sec(f)
        if args.max_duration_sec > 0 and dur is not None and dur > args.max_duration_sec:
            skipped_log.append(f"[SKIP:compilation {dur:.0f}s] {f.name}")
            continue
        slot_id, reason = classify_file(f, args.input, track_map, fallback_slot)
        if slot_id is None:
            skipped_log.append(f"[SKIP:unmatched] {f.name}")
            continue
        if not args.no_dedup and reason.startswith("title:"):
            if reason in seen_titles:
                skipped_log.append(f"[SKIP:duplicate {reason}] {f.name}")
                continue
            seen_titles.add(reason)
        slot_buckets[slot_id].append((f, reason, dur))

    for line in skipped_log:
        print(line)

    args.output.parent.mkdir(parents=True, exist_ok=True)
    sounds_json: dict[str, dict] = {}
    manifest_tracks: list[dict] = []
    jobs: list[tuple[str, str, Path, Path, str, float | None]] = []

    with tempfile.TemporaryDirectory(prefix="bl_ost_") as tmp:
        stage = Path(tmp)
        music_root = stage / "assets" / "blacklight" / "sounds" / "music"

        title_to_sound: dict[str, str] = {}
        all_indexed_tracks: list[tuple[str, int | None, str]] = []
        for slot_id, info in track_map["slots"].items():
            entries = sorted(slot_buckets[slot_id], key=lambda item: item[0].name.lower())
            if not entries:
                continue
            sound_list = []
            for idx, (src, reason, dur) in enumerate(entries, start=1):
                rel_name = f"music/{slot_id}/{slot_id}_{idx:02d}"
                dst = music_root / slot_id / f"{slot_id}_{idx:02d}.ogg"
                jobs.append((slot_id, rel_name, src, dst, reason, dur))
                sound_ref = f"blacklight:{rel_name}"
                sound_list.append({
                    "name": sound_ref,
                    "stream": True,
                    "volume": 1.0,
                })
                if reason.startswith("title:"):
                    title_to_sound[reason.split(":", 1)[1]] = sound_ref
                all_indexed_tracks.append((normalize_text(src.stem), extract_leading_track_num(src.stem), sound_ref))
                manifest_tracks.append({
                    "slot": slot_id,
                    "event": info["event"],
                    "sound": sound_ref,
                    "source_file": src.name,
                    "matched_by": reason,
                    "duration_sec": round(dur, 2) if dur is not None else None,
                })

            sounds_json[info["event"]] = {
                "replace": True,
                "sounds": sound_list,
            }

        # Zero-byte shared bonus references (works in flat, subfolder, AND track-number naming modes!).
        for slot_id, info in track_map["slots"].items():
            event_key = info["event"]
            if event_key not in sounds_json:
                continue
            existing = {entry["name"] for entry in sounds_json[event_key]["sounds"]}
            if len(existing) >= 2:
                continue
            for bonus_title in info.get("shared_bonus_titles", []):
                bnorm = normalize_text(bonus_title)
                ref = title_to_sound.get(bnorm)
                if not ref:
                    for stem_norm, track_no, candidate_ref in all_indexed_tracks:
                        if alias_matches(bnorm, stem_norm) or (bnorm == "men like gods" and track_no == 17):
                            ref = candidate_ref
                            break
                if ref and ref not in existing:
                    sounds_json[event_key]["sounds"].append({
                        "name": ref,
                        "stream": True,
                        "volume": 1.0,
                    })
                    existing.add(ref)
                    print(f"[SHARE] {slot_id:11s} <- shared zero-byte ref {ref} ({bonus_title})")

        if not jobs:
            print("[WARN] No tracks matched any slot; aborting pack creation.")
            return 1

        print(f"[BUILD] Transcoding {len(jobs)} track(s) across {len(sounds_json)}/{len(track_map['slots'])} slots using {args.workers} workers...")
        with ThreadPoolExecutor(max_workers=max(1, args.workers)) as pool:
            futs = {
                pool.submit(transcode_to_ogg, src, dst, args.quality, not args.no_loudnorm): (slot_id, rel_name, src, reason)
                for slot_id, rel_name, src, dst, reason, _ in jobs
            }
            for fut in as_completed(futs):
                slot_id, rel_name, src, reason = futs[fut]
                fut.result()
                print(f"  [{slot_id:11s}] ({reason}) {src.name} -> {rel_name}.ogg")

        mcmeta = {
            "pack": {
                "pack_format": track_map.get("pack_format", 34),
                "supported_formats": track_map.get("supported_formats", [15, 48]),
                "description": args.pack_name,
            }
        }
        (stage / "pack.mcmeta").write_text(json.dumps(mcmeta, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
        sounds_path = stage / "assets" / "blacklight" / "sounds.json"
        sounds_path.parent.mkdir(parents=True, exist_ok=True)
        sounds_path.write_text(json.dumps(sounds_json, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
        manifest_path = stage / "blacklight_ost_manifest.json"
        manifest_path.write_text(json.dumps({"tracks": manifest_tracks}, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")

        with zipfile.ZipFile(args.output, "w", compression=zipfile.ZIP_STORED) as zf:
            for item in sorted(stage.rglob("*")):
                if item.is_file():
                    zf.write(item, item.relative_to(stage).as_posix())

    size_mb = args.output.stat().st_size / (1024 * 1024)
    print(f"\n[DONE] Built {args.output} ({size_mb:.2f} MB) | {len(jobs)} track(s) across {len(sounds_json)}/{len(track_map['slots'])} slots.")

    if args.install_to:
        args.install_to.mkdir(parents=True, exist_ok=True)
        dest = args.install_to / args.output.name
        shutil.copy2(args.output, dest)
        print(f"[COPY] Installed to: {dest}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
