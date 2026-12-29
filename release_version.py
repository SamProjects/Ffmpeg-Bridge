# SPDX-License-Identifier: LicenseRef-MIT-No-Claude-2.0
"""Select an SDK version from the FFmpeg pin and the repository's release tags."""
import re
import subprocess
from pathlib import Path


def select_version(base, commit, tags):
    if not re.fullmatch(r"[0-9]+(?:\.[0-9]+){1,2}", base):
        raise ValueError("Invalid FFmpeg version")
    pattern = re.compile(re.escape(base) + r"(?:-([1-9][0-9]*))?")
    latest = -1
    for tag, target in tags:
        match = pattern.fullmatch(tag)
        if match:
            if target == commit:
                return tag
            latest = max(latest, int(match[1] or 0))
    return base if latest < 0 else f"{base}-{latest + 1}"


if __name__ == "__main__":
    config = dict(line.split("=", 1) for line in Path("ffmpeg-source.conf").read_text().splitlines())
    head = subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip()
    refs = subprocess.check_output([
        "git", "for-each-ref", "--format=%(refname:strip=2) %(objectname) %(*objectname)", "refs/tags"
    ], text=True)
    tags = [(line.split()[0], line.split()[-1]) for line in refs.splitlines()]
    print(select_version(config["FFMPEG_VERSION"], head, tags))
