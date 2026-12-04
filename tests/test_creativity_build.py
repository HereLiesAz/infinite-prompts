"""Exercise JDK selection without requiring installed Java versions."""
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
from scripts.creativity import java_environment


class JavaSelection(unittest.TestCase):
    def test_pages_runner_prefers_supported_versioned_home(self):
        with tempfile.TemporaryDirectory() as tmp:
            homes = {n: Path(tmp) / str(n) for n in (17, 25)}
            executable = "java.exe" if os.name == "nt" else "java"
            for home in homes.values():
                (home / "bin").mkdir(parents=True)
                (home / "bin" / executable).touch()
            env = {"JAVA_HOME": str(homes[25]), "JAVA_HOME_17_X64": str(homes[17]), "PATH": "original"}
            with patch.dict(os.environ, env, clear=True), patch("scripts.creativity.shutil.which", return_value=None), patch("scripts.creativity.subprocess.check_output", return_value='openjdk version "17.0.13"\n') as version:
                result = java_environment()
                self.assertEqual(result["JAVA_HOME"], str(homes[17].resolve()))
                self.assertEqual(result["PATH"], str(homes[17] / "bin") + os.pathsep + "original")
                self.assertEqual(version.call_args.args[0], [str(homes[17] / "bin" / executable), "-version"])

    def test_unsupported_default_is_not_silently_accepted(self):
        with tempfile.TemporaryDirectory() as tmp:
            home = Path(tmp)
            executable = "java.exe" if os.name == "nt" else "java"
            (home / "bin").mkdir()
            (home / "bin" / executable).touch()
            with patch.dict(os.environ, {"JAVA_HOME": tmp, "PATH": ""}, clear=True), patch("scripts.creativity.shutil.which", return_value=None), patch("scripts.creativity.subprocess.check_output", return_value='openjdk version "25.0.5.1"\n'):
                with self.assertRaisesRegex(RuntimeError, "JDK 17 or 21"):
                    java_environment()
