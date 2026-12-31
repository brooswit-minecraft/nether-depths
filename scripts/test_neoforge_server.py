import contextlib
import io
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest import mock

import neoforge_server


class CommandClassesTest(unittest.TestCase):
    def jar(self, classes):
        path = Path(self.enterContext(tempfile.TemporaryDirectory())) / "mod.jar"
        with zipfile.ZipFile(path, "w") as archive:
            for name, data in classes.items():
                archive.writestr(name, data)
        return path

    def test_finds_server_and_client_command_listeners(self):
        jar = self.jar({
            "a/Plain.class": b"net/neoforged/neoforge/event/server/ServerStartedEvent",
            "a/Server.class": b"xx(Lnet/neoforged/neoforge/event/RegisterCommandsEvent;)V",
            "a/Client.class": b"xx(Lnet/neoforged/neoforge/client/event/RegisterClientCommandsEvent;)V",
            "a/notes.txt": b"net/neoforged/neoforge/event/RegisterCommandsEvent",
        })
        self.assertEqual(["a/Client.class", "a/Server.class"], neoforge_server.command_classes(jar))

    def test_a_jar_without_commands_is_clean(self):
        self.assertEqual([], neoforge_server.command_classes(self.jar({"a/Plain.class": b"xx"})))


class NeoVersionTest(unittest.TestCase):
    def test_reads_the_version_the_mod_is_built_for(self):
        root = Path(self.enterContext(tempfile.TemporaryDirectory()))
        (root / "gradle.properties").write_text("# neo_version=1\nneo_version = 21.1.250\n")
        self.assertEqual("21.1.250", neoforge_server.neo_version(root))


class StopTest(unittest.TestCase):
    """A stand-in for the server: a script called java, started by run.sh as the real one is."""

    def server(self, on_stop):
        root = Path(self.enterContext(tempfile.TemporaryDirectory()))
        (root / "run.sh").write_text("./java\n")
        (root / "java").write_text("#!/bin/bash\ntrap 'echo Full thread dump' QUIT\n"
                                   "echo 'Done (1s)! For help, type \"help\"'\n"
                                   f"read command; echo got $command; {on_stop}\n")
        (root / "java").chmod(0o755)
        return neoforge_server.Server(root)

    def stop(self, on_stop):
        """Starts and stops it; returns what it printed and the error, if any."""
        error = None
        with contextlib.redirect_stdout(io.StringIO()) as output, mock.patch.object(neoforge_server, "STOP_TIMEOUT", 1):
            server = self.server(on_stop)
            self.addCleanup(server.process.stdin.close)
            self.addCleanup(server.process.stdout.close)
            try:
                with server:
                    pass
            except RuntimeError as failure:
                error = str(failure)
        self.assertIn("got stop", output.getvalue())
        return output.getvalue(), error

    def test_a_server_that_stops_passes_and_shows_no_threads(self):
        output, error = self.stop("exit 0")
        self.assertIsNone(error)
        self.assertNotIn("Full thread dump", output)

    def test_a_server_that_hangs_shows_its_threads_and_still_fails(self):
        output, error = self.stop("while true; do sleep 0.1; done")
        self.assertIn("did not stop within 1 seconds", error)
        self.assertIn("Full thread dump", output)

    def test_a_server_that_stops_with_an_error_still_fails(self):
        _, error = self.stop("exit 3")
        self.assertEqual("Server did not shut down cleanly", error)


if __name__ == "__main__":
    unittest.main()
