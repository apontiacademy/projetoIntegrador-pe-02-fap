"""Confere o protocolo da VPS sem registry, credenciais ou daemon Docker."""
import contextlib
import io
import json
import os
from pathlib import Path
import runpy
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch
from uuid import uuid4


class ExecutorTest(unittest.TestCase):
    def setUp(self):
        self.home = tempfile.TemporaryDirectory()
        self.addCleanup(self.home.cleanup)
        self.project = str(uuid4())
        self.operation = str(uuid4())
        self.image = "ghcr.io/example/panel"
        self.digest = "sha256:" + "b" * 64
        self.sha = "a" * 40
        self.request = dict(project=self.project, operation=self.operation, action="publish_checked",
                            image=self.image, digest=self.digest, tag="run-45-1", sha=self.sha,
                            internal=8080, external=4000, health="/health", generation=1)
        self.request["fallback"] = dict(containerId="old", sha=self.sha, digest=self.digest,
                                        internalPort=8080, health="/health")
        self.staging = Path(self.home.name) / "staging"
        self.staging.mkdir()
        self.staged = self.staging / f"{self.project}-{self.operation}.env"
        self.staged.write_text("LABEL=test-value\n")
        self.staged.chmod(0o600)
        self.name = "teraploy-" + self.project
        self.containers = {self.name: "old"}
        self.events = []
        self.health = [self.sha, self.sha]
        self.pull_fails = False
        self.running = True
        self.env = []

    def docker(self, args, **kwargs):
        command, *parts = args[1:]
        self.events.append(command)
        self.assertNotIn("test-value", str(args))
        if command == "pull" and self.pull_fails:
            raise subprocess.CalledProcessError(1, args)
        output = ""
        if command == "image":
            output = json.dumps([{"RepoDigests": [self.image + "@" + self.digest],
                                  "Config": {"Labels": {"org.opencontainers.image.revision": self.sha}}}])
        elif command == "run":
            filename = Path(parts[parts.index("--env-file") + 1])
            self.assertEqual(0o600, filename.stat().st_mode & 0o777)
            self.assertEqual("LABEL=test-value\n", filename.read_text())
            self.assertEqual(self.image + "@" + self.digest, parts[-1])
            output = "c" * 64
            self.containers[parts[parts.index("--name") + 1]] = output
        elif command == "ps":
            output = "\n".join(self.containers)
        elif command == "port":
            output = "0.0.0.0:4000"
        elif command == "inspect":
            if parts[0] == "--type":
                container_name = next(name for name, cid in self.containers.items() if cid == parts[-1])
                output = json.dumps([{"Id": parts[-1], "Name": "/" + container_name,
                                      "State": {"Running": self.running}, "Config": {"Env": self.env}}])
            else:
                output = (self.containers[parts[-1]] if parts[1] == "{{.Id}}"
                          else self.image + "@" + self.digest)
        elif command == "rm":
            self.containers.pop(parts[-1])
        elif command == "rename":
            self.containers[parts[1]] = self.containers.pop(parts[0])
        elif command not in {"stop", "start", "pull"}:
            raise AssertionError(command)
        return subprocess.CompletedProcess(args, 0, stdout=output)

    def execute(self):
        stream = io.StringIO()
        mask = os.umask(0o077)
        self.addCleanup(os.umask, mask)
        with patch.dict(os.environ, HOME=self.home.name, TERAPLOY_STAGING_DIR=str(self.staging)), \
             patch("sys.stdin", io.StringIO(json.dumps(self.request))), \
             patch("subprocess.run", side_effect=self.docker), patch("time.sleep"), \
             patch("http.client.HTTPConnection") as conn, contextlib.redirect_stdout(stream):
            response = conn.return_value.getresponse.return_value.__enter__.return_value
            response.status = 200
            response.read.side_effect = lambda _: json.dumps({"status": "ok", "version": self.health.pop(0)})
            runpy.run_path(str(Path(__file__).with_name("executor.py")))
        self.assertNotIn("test-value", stream.getvalue())
        self.assertTrue((Path(self.home.name) / ".teraploy" / self.project / "generation.json").exists())
        return json.loads(stream.getvalue())

    def test_success_and_replay(self):
        receipt = self.execute()
        self.assertFalse(self.staged.exists())
        self.assertEqual("published", receipt["status"])
        self.assertEqual(self.digest, receipt["digest"])
        self.events.clear()
        self.assertEqual(receipt, self.execute())
        self.request["action"] = "inspect"
        self.assertEqual(receipt, self.execute())
        self.assertEqual([], self.events)

    def test_wrong_digest_never_stops_active_container(self):
        self.request["digest"] = "sha256:" + "0" * 64
        self.assertEqual("failed", self.execute()["status"])
        self.assertNotIn("run", self.events)
        self.assertEqual({self.name: "old"}, self.containers)
        self.assertFalse(self.staged.exists())

    def test_pull_failure_preserves_active_container(self):
        self.pull_fails = True
        self.assertEqual("failed", self.execute()["status"])
        self.assertEqual(["pull", "ps"], self.events)
        self.assertEqual({self.name: "old"}, self.containers)

    def test_rejects_staging_with_unsafe_permissions(self):
        self.staged.chmod(0o644)
        self.assertEqual("failed", self.execute()["status"])
        self.assertFalse(self.staged.exists())
        self.assertNotIn("run", self.events)

    def test_does_not_consume_staging_for_another_operation(self):
        self.operation = str(uuid4())
        self.request["operation"] = self.operation
        self.assertEqual("failed", self.execute()["status"])
        self.assertTrue(self.staged.exists())
        self.assertNotIn("run", self.events)

    def test_unknown_action_does_not_touch_runtime_or_staging(self):
        self.request["action"] = "unknown"
        original_umask = os.umask(0o077)
        self.addCleanup(os.umask, original_umask)
        with patch.dict(os.environ, HOME=self.home.name, TERAPLOY_STAGING_DIR=str(self.staging)), \
             patch("sys.stdin", io.StringIO(json.dumps(self.request))), \
             patch("subprocess.run") as docker:
            with self.assertRaisesRegex(SystemExit, "Ação do executor inválida"):
                runpy.run_path(str(Path(__file__).with_name("executor.py")))
            docker.assert_not_called()
        self.assertFalse((Path(self.home.name) / ".teraploy").exists())
        self.assertTrue(self.staged.exists())

    def test_old_or_reused_generation_does_not_touch_runtime(self):
        self.request["generation"] = 2
        self.assertEqual("published", self.execute()["status"])
        self.events.clear()
        self.operation = str(uuid4())
        self.request.update(operation=self.operation, action="delete", generation=1)
        self.assertEqual("STALE_GENERATION", self.execute()["errorCode"])
        self.request["generation"] = 2
        self.assertEqual("STALE_GENERATION", self.execute()["errorCode"])
        self.assertEqual([], self.events)

    def test_wrong_version_restores_previous_container(self):
        self.health = [self.sha] + ["wrong"] * 15 + [self.sha]
        self.assertEqual("failed", self.execute()["status"])
        self.assertIn("start", self.events)
        self.assertEqual({self.name: "old"}, self.containers)

    def test_failed_switch_does_not_restart_revoked_configuration(self):
        self.request["fallback"] = {}
        self.health = [self.sha] + ["wrong"] * 15
        self.assertEqual("stopped", self.execute()["status"])
        self.assertNotIn("start", self.events)
        self.assertEqual({}, self.containers)
        self.events.clear()
        self.request["action"] = "inspect"
        self.assertEqual("stopped", self.execute()["status"])
        self.assertEqual([], self.events)

    def test_running_logs_redact_values_and_limit_bytes(self):
        receipt = self.execute()
        self.request.update(action="logs_checked", container=receipt["container"], tail=100,
                            redactKeys=["LABEL"])
        marker = "sentinela-ficticia-tb034"
        self.env = ["LABEL=" + marker]
        line = marker + "\n"
        output = line + "x" * (16384 - len(line) - 3) + marker + "\n" + "x" * 100
        popen = subprocess.Popen

        def log_process(args, **kwargs):
            self.assertEqual(["/usr/local/bin/docker", "logs", "--tail", "100", receipt["container"]], args)
            return popen([sys.executable, "-c", "import sys; sys.stdout.write(sys.argv[1])", output],
                         **kwargs)

        with patch("subprocess.Popen", side_effect=log_process):
            logs = self.execute()
        self.assertEqual("logs", logs["status"])
        self.assertTrue(logs["truncated"])
        self.assertLessEqual(len(logs["text"].encode("utf-8")), 16384)
        self.assertNotIn(marker, logs["text"])
        self.assertTrue(logs["text"].startswith("[REDACTED]\n"))
        self.assertTrue(logs["text"].endswith("[REDACTED]"))
        output = "x" * 17000
        with patch("subprocess.Popen", side_effect=log_process):
            logs = self.execute()
        self.assertTrue(logs["truncated"])
        self.assertEqual(16384, len(logs["text"].encode("utf-8")))

    def test_stopped_container_returns_status_without_reading_logs(self):
        receipt = self.execute()
        self.running = False
        self.request.update(action="logs_checked", container=receipt["container"], tail=100,
                            redactKeys=[])
        with patch("subprocess.Popen") as process:
            self.assertEqual("stopped", self.execute()["status"])
            process.assert_not_called()


if __name__ == "__main__":
    unittest.main()
