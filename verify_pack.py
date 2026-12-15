#!/usr/bin/env python3
"""Verify a Blacklight OST resource pack ZIP (pack.mcmeta, sounds.json, OggS headers, ffprobe Vorbis streams)."""

from __future__ import annotations

import hashlib
import json
import pathlib
import shutil
import subprocess
import sys
import tempfile
import zipfile

EXPECTED_EVENTS = {
    "music.menu",
    "music.explore.city",
    "music.explore.red_zone",
    "music.stealth",
    "music.hive",
    "music.alert_chase",
    "music.horde_war",
    "music.boss.greene",
}


def main() -> int:
    zip_path = pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 else (
        pathlib.Path(__file__).resolve().parent / "dist" / "Blacklight-DarkIndustrial-Placeholder-BGM.zip"
    )
    raw = zip_path.read_bytes()
    sha256 = hashlib.sha256(raw).hexdigest().upper()
    with zipfile.ZipFile(zip_path) as zf:
        mc = json.loads(zf.read("pack.mcmeta").decode("utf-8"))
        sj = json.loads(zf.read("assets/blacklight/sounds.json").decode("utf-8"))
        missing = EXPECTED_EVENTS - set(sj.keys())
        extra = set(sj.keys()) - EXPECTED_EVENTS
        assert not missing and not extra, f"Unexpected keys: missing={missing}, extra={extra}"

        total = 0
        per_slot: dict[str, int] = {}
        with tempfile.TemporaryDirectory(prefix="bl_verify_") as tmp:
            tmp_dir = pathlib.Path(tmp)
            for event_key, obj in sj.items():
                assert obj.get("replace") is True, f"{event_key}: missing replace=true"
                sounds = obj.get("sounds", [])
                assert sounds, f"{event_key}: empty sounds"
                per_slot[event_key] = len(sounds)
                for entry in sounds:
                    assert entry.get("stream") is True, f"{event_key}: missing stream=true"
                    name = entry["name"]
                    assert name.startswith("blacklight:"), f"bad namespace: {name}"
                    rel = "assets/blacklight/sounds/" + name.split(":", 1)[1] + ".ogg"
                    data = zf.read(rel)
                    assert data[:4] == b"OggS", f"{rel}: invalid OggS magic"
                    assert len(data) > 200_000, f"{rel}: unexpectedly small ({len(data)} bytes)"
                    if shutil.which("ffprobe"):
                        probe_file = tmp_dir / pathlib.Path(rel).name
                        probe_file.write_bytes(data)
                        info = subprocess.check_output(
                            [
                                "ffprobe", "-v", "error", "-select_streams", "a:0",
                                "-show_entries", "stream=codec_name,sample_rate,channels",
                                "-of", "csv=p=0", str(probe_file),
                            ],
                            text=True,
                            encoding="utf-8",
                            errors="replace",
                        ).strip()
                        assert info == "vorbis,44100,2", f"{rel}: unexpected stream {info}"
                    total += 1

    print(
        f"VERIFIED OK | file={zip_path.name} | size={len(raw)} bytes ({len(raw) / 1048576:.2f} MB) | "
        f"tracks={total} | slots={len(sj)}/{len(EXPECTED_EVENTS)} | pack_format={mc['pack']['pack_format']} | sha256={sha256}"
    )
    for k in sorted(per_slot):
        print(f"  {k}: {per_slot[k]} track(s)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
