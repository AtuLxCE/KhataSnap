"""Write the updater feed from the APKs collected by the release workflow."""

import hashlib
import json
from pathlib import Path
import sys


def write_manifest(tag, release_dir, apk_dir):
    editions = {}
    for edition in ("manual", "voice", "smart"):
        metadata_path = apk_dir / edition / "release" / "output-metadata.json"
        metadata = json.loads(metadata_path.read_text())
        application_id = metadata["applicationId"]
        (artifact,) = metadata["elements"]
        if artifact["filters"] or f"v{artifact['versionName']}" != tag or application_id in editions:
            raise ValueError(f"Unexpected release APK metadata for {edition}")

        apk = release_dir / f"KhataSnap-{tag}-{edition}.apk"
        with apk.open("rb") as stream:
            size = apk.stat().st_size
            digest = hashlib.file_digest(stream, "sha256").hexdigest()
        editions[application_id] = {
            "versionCode": artifact["versionCode"],
            "apk": apk.name,
            "size": size,
            "sha256": digest,
        }

    manifest = {"schemaVersion": 1, "editions": editions}
    (release_dir / "updates.json").write_text(json.dumps(manifest, indent=2) + "\n")


if __name__ == "__main__":
    tag, release_dir, apk_dir = sys.argv[1:]
    write_manifest(tag, Path(release_dir), Path(apk_dir))
