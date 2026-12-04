"""Exercise JDK selection without requiring installed Java versions."""
import os
from pathlib import Path
import tempfile
import subprocess
import unittest
from unittest.mock import patch
from scripts.creativity import java_environment, run_gradle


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


class GradleRetry(unittest.TestCase):
    def test_rate_limited_dependency_recovers_without_changing_arguments(self):
        args = ["gradle", "jvmTest"]
        env = {"JAVA_HOME": "/jdk"}
        failure = subprocess.CompletedProcess(args, 1, "Could not resolve artifact. Received status code 429 from server")
        success = subprocess.CompletedProcess(args, 0, "BUILD SUCCESSFUL")
        with patch("scripts.creativity.subprocess.run", side_effect=[failure, success]) as run, patch("scripts.creativity.time.sleep") as sleep:
            run_gradle(args, env)
            self.assertEqual(run.call_count, 2)
            self.assertEqual(run.call_args_list[0], run.call_args_list[1])
            sleep.assert_called_once_with(15)

    def test_persistent_dependency_failure_is_bounded(self):
        args = ["gradle", "jvmTest"]
        failure = subprocess.CompletedProcess(args, 1, "Could not resolve artifact. Received status code 503 from server")
        with patch("scripts.creativity.subprocess.run", return_value=failure) as run, patch("scripts.creativity.time.sleep") as sleep:
            with self.assertRaises(subprocess.CalledProcessError):
                run_gradle(args, {})
            self.assertEqual(run.call_count, 3)
            self.assertEqual([c.args for c in sleep.call_args_list], [(15,), (45,)])

    def test_compiler_failure_does_not_retry(self):
        args = ["gradle", "jvmTest"]
        failure = subprocess.CompletedProcess(args, 1, "Compilation error: unresolved reference")
        with patch("scripts.creativity.subprocess.run", return_value=failure) as run, patch("scripts.creativity.time.sleep") as sleep:
            with self.assertRaises(subprocess.CalledProcessError):
                run_gradle(args, {})
            run.assert_called_once()
            sleep.assert_not_called()
