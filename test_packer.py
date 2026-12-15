#!/usr/bin/env python3
"""Regression tests for build_ost_pack.py (word boundaries, dedup, subfolder shared Boss track)."""

from __future__ import annotations

import json
import pathlib
import subprocess
import tempfile
import zipfile

import build_ost_pack as b


def main() -> int:
    root = pathlib.Path(__file__).resolve().parent
    tmap = json.loads((root / "prototype1_track_map.json").read_text(encoding="utf-8"))
    fake_in = root / "input_ost"

    # 1. Word-boundary anti-false-positive checks (P1-7).
    false_positives = [
        "Forward March.mp3",
        "Warning Siren.mp3",
        "Honest Mistake.mp3",
        "Spare Parts.mp3",
        "Subtitle Track.mp3",
        "Evergreen Forest.mp3",
    ]
    for name in false_positives:
        slot, reason = b.classify_file(fake_in / name, fake_in, tmap, None)
        assert slot is None, f"False positive matched {name} -> {slot} ({reason})"

    # 2. All 21 official Prototype 1 tracks + UST/P2 bonus aliases.
    expected = [
        ("01 - Alex Theme.mp3", "city"),
        ("02. Memory In Death.flac", "city"),
        ("03 Things To Come.mp3", "red_zone"),
        ("04 - In The Web.mp3", "stealth"),
        ("05 - First And Last Things.mp3", "boss"),
        ("06 - Alex Awakes.mp3", "alert_chase"),
        ("07 - A Dream Of Armageddon.mp3", "red_zone"),
        ("08 - The Stolen Body.mp3", "red_zone"),
        ("09 - A New Order.mp3", "horde_war"),
        ("10 - Main Menu.mp3", "menu"),
        ("11 - Under The Knife.mp3", "hive"),
        ("12 - On Instinct.mp3", "alert_chase"),
        ("13 - Behind The Glass.mp3", "stealth"),
        ("14 - Errand Boy.mp3", "stealth"),
        ("15 - The Wheels Of Chance.mp3", "alert_chase"),
        ("16 - Open Conspiracy.mp3", "stealth"),
        ("17 - Men Like Gods.mp3", "horde_war"),
        ("18 - Biological Imperative.mp3", "hive"),
        ("19 - Past And Present.mp3", "city"),
        ("20 - The Door In The Wall.mp3", "city"),
        ("21 - The Last Man.mp3", "red_zone"),
        ("One Thousand Suns.mp3", "boss"),
        ("Children of Blacklight.mp3", "boss"),
        ("Morgue Escape.mp3", "alert_chase"),
    ]
    for name, want in expected:
        got, reason = b.classify_file(fake_in / name, fake_in, tmap, None)
        assert got == want, f"{name}: expected {want}, got {got} ({reason})"

    # 3. Subfolder mode shared_bonus_titles E2E (P1-7): input_ost/horde_war/17 Men Like Gods.ogg -> shared into boss!
    placeholder_zip = root / "dist" / "Blacklight-DarkIndustrial-Placeholder-BGM.zip"
    if not placeholder_zip.is_file():
        placeholder_zip = root / "output" / "Blacklight-DarkIndustrial-Placeholder-BGM.zip"
    with zipfile.ZipFile(placeholder_zip) as zf:
        sample_ogg = zf.read("assets/blacklight/sounds/music/boss/boss_greene_01.ogg")

    with tempfile.TemporaryDirectory(prefix="bl_pack_test_") as tmp:
        tdir = pathlib.Path(tmp)
        (tdir / "in" / "boss").mkdir(parents=True)
        (tdir / "in" / "horde_war").mkdir(parents=True)
        (tdir / "in" / "boss" / "05 First And Last Things.ogg").write_bytes(sample_ogg)
        (tdir / "in" / "horde_war" / "17 Men Like Gods.ogg").write_bytes(sample_ogg)
        out_zip = tdir / "sub_test.zip"
        res = subprocess.run(
            ["python", str(root / "build_ost_pack.py"), "--input", str(tdir / "in"), "--output", str(out_zip), "--no-loudnorm"],
            capture_output=True, text=True, encoding="utf-8", errors="replace",
        )
        assert res.returncode == 0, res.stdout + res.stderr
        with zipfile.ZipFile(out_zip) as oz:
            sj = json.loads(oz.read("assets/blacklight/sounds.json").decode("utf-8"))
            boss_sounds = [e["name"] for e in sj["music.boss.greene"]["sounds"]]
            assert len(boss_sounds) == 2, f"Expected 2 boss sounds in subfolder mode, got {boss_sounds}"
            assert "blacklight:music/horde_war/horde_war_01" in boss_sounds

    print("ALL PACKER REGRESSION TESTS PASSED (6 anti-FP + 24 track mappings + subfolder shared boss E2E)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
