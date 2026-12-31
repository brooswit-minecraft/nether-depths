import re
import unittest
from unittest import mock

import check_shipped_commands as check


class SlowServer:
    """Answers like a server where the chunks asked about finish one by one, each on its third question."""

    def __init__(self, never=None):
        self.asked = {}
        self.sent = []
        self.never = never

    def loaded(self):
        return {chunk for chunk, times in self.asked.items() if times >= 3}

    def run(self, command, pattern, timeout=60):
        self.sent.append((command, self.loaded()))

    def test(self, condition):
        place = re.fullmatch(r"if loaded (\S+) 64 (\S+)", condition)
        if not place:
            return True
        chunk = (int(place[1]) >> 4, int(place[2]) >> 4)
        if chunk == self.never:
            return False
        self.asked[chunk] = self.asked.get(chunk, 0) + 1
        return chunk in self.loaded()


class SpireChunksTest(unittest.TestCase):
    SITE = (-13832, 13784)

    def test_lets_go_only_when_every_forced_chunk_has_generated(self):
        server = SlowServer()
        with mock.patch.object(check.time, "sleep"):
            check.check_spire_stands(server, self.SITE)
        (add, _), (remove, loaded) = server.sent
        first_x, first_z, last_x, last_z = (int(n) >> 4 for n in re.fullmatch(
            r"forceload add (\S+) (\S+) (\S+) (\S+)", add).groups())
        forced = {(x, z) for x in range(first_x, last_x + 1) for z in range(first_z, last_z + 1)}
        self.assertEqual("forceload remove all", remove)
        self.assertEqual(49, len(forced))
        self.assertEqual(forced, loaded)

    def test_fails_when_an_outer_chunk_never_generates(self):
        never = ((self.SITE[0] + 48) >> 4, (self.SITE[1] + 48) >> 4)
        clock = iter(range(0, 100000, 10))
        with mock.patch.object(check.time, "sleep"), mock.patch.object(check.time, "monotonic", lambda: next(clock)):
            with self.assertRaisesRegex(RuntimeError, "did not generate"):
                check.check_spire_stands(SlowServer(never), self.SITE)


if __name__ == "__main__":
    unittest.main()
