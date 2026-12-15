import hashlib
import json
from pathlib import Path
import plistlib
import tempfile
import unittest
import zipfile

from altstore import update_source


class AltStoreTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.directory = Path(tmp.name)
        self.source = self.directory / "source.json"

    def release(self, number, build):
        tag = f"v0.1.0-alpha.{number}"
        ipa = self.directory / f"Starling-{tag}-ios-unsigned.ipa"
        info = {
            "CFBundleIdentifier": "com.example.Starling",
            "CFBundleShortVersionString": "0.1.0",
            "CFBundleVersion": str(build),
            "MinimumOSVersion": "17.0",
            "NSLocalNetworkUsageDescription": f"Connect to peers (build {build}).",
        }
        with zipfile.ZipFile(ipa, "w") as archive:
            archive.writestr("Payload/Starling.app/Frameworks/Example.framework/Info.plist", b"")
            archive.writestr("Payload/Starling.app/Info.plist", plistlib.dumps(info, fmt=plistlib.FMT_BINARY))
        return {
            "tagName": tag,
            "publishedAt": f"2026-11-{number:02}T00:00:00Z",
            "body": "Release notes",
            "assets": [{
                "name": ipa.name, "state": "uploaded", "size": ipa.stat().st_size,
                "digest": "sha256:" + hashlib.sha256(ipa.read_bytes()).hexdigest(),
                "url": f"https://example.com/{ipa.name}",
            }],
        }

    def publish(self, release):
        update_source("example/Starling", release, self.directory, self.source)

    def test_backfill_and_retry_keep_latest_version_and_permissions_first(self):
        latest = self.release(14, 80)
        self.publish(latest)
        older = self.release(13, 79)
        self.publish(older)
        self.publish(older)
        app = json.loads(self.source.read_text())["apps"][0]
        self.assertEqual([v["buildVersion"] for v in app["versions"]], ["80", "79"])
        self.assertEqual(app["versions"][0]["marketingVersion"], "0.1.0-alpha.14")
        self.assertEqual(app["versions"][0]["version"], "0.1.0")
        self.assertEqual(app["appPermissions"]["privacy"], {
            "NSLocalNetworkUsageDescription": "Connect to peers (build 80).",
        })

    def test_invalid_updates_leave_source_intact(self):
        self.publish(self.release(13, 79))
        before = self.source.read_bytes()
        with self.assertRaisesRegex(ValueError, "build number"):
            self.publish(self.release(14, 79))
        damaged = self.release(15, 81)
        damaged["assets"][0]["digest"] = "sha256:wrong"
        with self.assertRaisesRegex(ValueError, "digest"):
            self.publish(damaged)
        self.assertEqual(self.source.read_bytes(), before)
