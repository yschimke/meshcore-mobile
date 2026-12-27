import hashlib
import importlib.util
import io
import json
import os
from pathlib import Path
import tempfile
import unittest
import urllib.error
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("ci_artifacts", Path(__file__).with_name("prepare-ci-artifacts.py"))
artifacts = importlib.util.module_from_spec(spec)
spec.loader.exec_module(artifacts)


class CiArtifactsTest(unittest.TestCase):
    def test_archive_is_verified_and_mismatch_is_removed(self):
        for valid in [True, False]:
            with self.subTest(valid=valid), tempfile.TemporaryDirectory() as directory:
                archive = b"official release bytes"
                digest = hashlib.sha256(archive if valid else b"different bytes").hexdigest()
                metadata = {"assets": [{"name": "tool.zip", "url": "https://api.github.com/asset",
                                         "digest": "sha256:" + digest}]}
                with patch.dict(os.environ, {"GH_TOKEN": "", "GITHUB_TOKEN": ""}), patch.object(
                    artifacts, "request", side_effect=[io.BytesIO(json.dumps(metadata).encode()), io.BytesIO(archive)]
                ):
                    target = Path(directory) / "tool.zip"
                    if valid:
                        artifacts.download("owner/repo", "v1", "tool.zip", target)
                        self.assertEqual(archive, target.read_bytes())
                    else:
                        with self.assertRaisesRegex(RuntimeError, "digest mismatch"):
                            artifacts.download("owner/repo", "v1", "tool.zip", target)
                        self.assertFalse(target.exists())

    def test_missing_digest_never_downloads(self):
        metadata = {"assets": [{"name": "tool.zip", "digest": None}]}
        with patch.object(artifacts, "request", return_value=io.BytesIO(json.dumps(metadata).encode())) as request:
            with self.assertRaisesRegex(RuntimeError, "No SHA-256"):
                artifacts.download("owner/repo", "v1", "tool.zip", Path("unused"))
            self.assertEqual(1, request.call_count)

    def test_fetch_first_falls_back_and_verifies(self):
        archive = b"official jar bytes"
        digest = hashlib.sha256(archive).hexdigest()
        error = urllib.error.HTTPError("https://one", 403, "rate limit exceeded", {}, None)
        with tempfile.TemporaryDirectory() as directory:
            target = Path(directory) / "nested" / "tool.jar"
            with patch.object(artifacts, "urlopen", side_effect=[error, io.BytesIO(archive)]):
                artifacts.fetch_first(["https://one", "https://two"], target, digest)
            self.assertEqual(archive, target.read_bytes())

            with patch.object(artifacts, "urlopen", return_value=io.BytesIO(b"other bytes")):
                with self.assertRaisesRegex(RuntimeError, "Digest mismatch"):
                    artifacts.fetch_first(["https://one", "https://two"], target, digest)
            self.assertFalse(target.exists())

            with patch.object(artifacts, "urlopen", side_effect=error):
                with self.assertRaises(urllib.error.HTTPError):
                    artifacts.fetch_first(["https://one"], target, digest)
            self.assertFalse(target.exists())

    def test_maven_never_uses_the_rate_limited_api(self):
        with tempfile.TemporaryDirectory() as directory, patch.dict(
            os.environ, {"GRADLE_USER_HOME": directory}
        ), patch.object(artifacts, "fetch_first") as fetch:
            artifacts.prepare_maven(Path(directory))
        urls = [url for call in fetch.call_args_list for url in call.args[0]]
        self.assertTrue(urls)
        self.assertFalse([url for url in urls if "api.github.com" in url])


if __name__ == "__main__":
    unittest.main()
