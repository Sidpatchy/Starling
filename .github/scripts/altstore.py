"""Update Starling's AltStore Classic source from a published GitHub release."""

import hashlib
import json
import os
from pathlib import Path
import plistlib
import re
import sys
import zipfile


def read_info(ipa, asset):
    if asset["state"] != "uploaded" or asset["size"] != ipa.stat().st_size:
        raise ValueError("Incomplete IPA release asset")
    with ipa.open("rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    if asset["digest"] != f"sha256:{digest}":
        raise ValueError("IPA does not match the published release digest")
    with zipfile.ZipFile(ipa) as archive:
        (plist,) = (name for name in archive.namelist()
                    if re.fullmatch(r"Payload/[^/]+\.app/Info\.plist", name))
        return plistlib.loads(archive.read(plist))


def update_source(repo, release, directory, destination):
    tag = release["tagName"]
    if not release["publishedAt"] or not re.fullmatch(r"v?\d+\.\d+\.\d+(-[\w.-]+)?", tag):
        raise ValueError("Expected a published Starling release")
    name = f"Starling-{tag}-ios-unsigned.ipa"
    (asset,) = (item for item in release["assets"] if item["name"] == name)
    info = read_info(directory / name, asset)
    version = {
        "version": info["CFBundleShortVersionString"],
        "buildVersion": info["CFBundleVersion"],
        "marketingVersion": tag.removeprefix("v"),
        "date": release["publishedAt"],
        "localizedDescription": release["body"] or f"Starling {tag}",
        "downloadURL": asset["url"],
        "size": asset["size"],
        "minOSVersion": info["MinimumOSVersion"],
    }

    raw = f"https://raw.githubusercontent.com/{repo}/main/assets"
    app = {
        "name": "Starling",
        "bundleIdentifier": info["CFBundleIdentifier"],
        "developerName": repo.split("/")[0],
        "localizedDescription": (
            "Chat in Reticulum rooms and send direct messages with LXMF. "
            "Explore Starling offline in Local Preview. This is an experimental build."
        ),
        "category": "social",
        "iconURL": f"{raw}/branding/starling-light-512.png",
        "screenshots": [
            {"imageURL": f"{raw}/screenshots/mobile-{screen}.png", "width": 780, "height": 1600}
            for screen in ("navigation", "channel", "dm")
        ],
        "appPermissions": {
            "entitlements": [],
            "privacy": {k: v for k, v in info.items() if k.endswith("UsageDescription")},
        },
    }

    # AltStore offers the first compatible version, even when a past release is re-run.
    versions = [version]
    if destination.exists():
        (previous,) = json.loads(destination.read_text())["apps"]
        if previous["bundleIdentifier"] != app["bundleIdentifier"]:
            raise ValueError("Refusing to replace a different bundle identifier")
        for old in previous["versions"]:
            if old["downloadURL"] == version["downloadURL"]:
                continue
            if (old["version"], old["buildVersion"]) == (version["version"], version["buildVersion"]):
                raise ValueError("Two releases cannot share an iOS version and build number")
            versions.append(old)
        versions.sort(key=lambda entry: entry["date"], reverse=True)
        if versions[0] != version:
            app = previous
    app["versions"] = versions
    source = {
        "name": "Starling",
        "subtitle": "Reticulum Messenger",
        "website": f"https://github.com/{repo}",
        "apps": [app],
        "news": [],
    }
    destination.write_text(json.dumps(source, indent=2, ensure_ascii=False) + "\n")


if __name__ == "__main__":
    update_source(os.environ["GITHUB_REPOSITORY"], json.load(sys.stdin), Path(sys.argv[1]), Path(sys.argv[2]))
