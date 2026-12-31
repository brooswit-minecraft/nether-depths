"""QA only: stops a real server again and again right after far chunks were released, and says why a stop hangs."""
import argparse
import random
import re
import shutil
import subprocess
import sys
import tempfile
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "scripts"))
import check_settled  # noqa: E402
import check_shipped_commands as check  # noqa: E402
import neoforge_server as neoforge  # noqa: E402


class Quiet(neoforge.Server):
    def _read(self):
        for line in self.process.stdout:
            clean = neoforge.FORMATTING.sub("", line)
            self.log.append(clean)
            self.lines.put(clean)
        self.lines.put(None)


def java_pid(root):
    for pid in subprocess.run(["pgrep", "java"], capture_output=True, text=True).stdout.split():
        if Path(f"/proc/{pid}/cwd").resolve() == Path(root).resolve():
            return pid
    raise RuntimeError("no server process")


def stop(server, root):
    """Seconds the stop took, or None when it hung; prints what hung."""
    started = time.monotonic()
    server.send("stop")
    while time.monotonic() - started < 25:
        if server.process.poll() is not None:
            return time.monotonic() - started
        time.sleep(0.1)
    print("##[group]HUNG: thread dumps", flush=True)
    for _ in range(3):
        print(subprocess.run(["jstack", "-l", java_pid(root)], capture_output=True, text=True).stdout, flush=True)
        time.sleep(3)
    time.sleep(12)
    print("##[endgroup]\n##[group]Server log\n" + "".join(server.log[-700:]) + "##[endgroup]", flush=True)
    deadline = started + 120
    while time.monotonic() < deadline:
        if server.process.poll() is not None:
            print(f"late: stopped after {time.monotonic() - started:.1f}s", flush=True)
            return time.monotonic() - started
        time.sleep(0.5)
    return None


def quick(server, pause):
    x, z = -13832, 13784
    server.run(f"forceload add {x - 48} {z - 48} {x + 48} {z + 48}", r"[Mm]arked")
    deadline = time.monotonic() + 180
    while not server.test(f"if loaded {x} 64 {z}"):
        if time.monotonic() > deadline:
            raise RuntimeError("no chunk")
        time.sleep(0.2)
    server.run("forceload remove all", r"[Uu]nmarked")
    time.sleep(pause)


def same_as_check(server, pause):
    for name in check.STRUCTURES:
        sites = [check.locate(server, name, origin) for origin in check.ORIGINS]
        if name == "spire":
            spires = sites
    for site in spires:
        check.check_spire_stands(server, site)
    time.sleep(pause)


def settled(server, pause):
    """The same steps with the candidate fix: waits for all of a Spire's chunks before letting go of them."""
    before, check.check_spire_stands = check.check_spire_stands, check_settled.check_spire_stands
    try:
        same_as_check(server, pause)
    finally:
        check.check_spire_stands = before


def vanilla_check(server, pause):
    """The check's steps with Minecraft's own structures, for a server without the mod."""
    sites = []
    for name in ("trial_chambers", "ancient_city", "village_plains", "ruined_portal", "mineshaft"):
        for ox, oz in check.ORIGINS:
            found = server.run(f"execute positioned {ox} 100 {oz} run locate structure minecraft:{name}",
                               r"The nearest minecraft:\S+ is at \[(-?\d+), \S+, (-?\d+)\]|Could not find a structure", 180)
            if name == "trial_chambers":
                sites.append((int(found.group(1)), int(found.group(2))))
    for x, z in sites:
        server.run(f"forceload add {x - 48} {z - 48} {x + 48} {z + 48}", r"[Mm]arked|No chunks", 60)
        while not server.test(f"if loaded {x} 64 {z}"):
            time.sleep(1)
        for y in range(60):
            server.test(f"if block {x} {y} {z} minecraft:polished_basalt")
        server.run("forceload remove all", r"[Uu]nmarked")
    time.sleep(pause)


STEPS = {"quick": quick, "check": same_as_check, "settled": settled, "vanilla": vanilla_check}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=list(STEPS))
    parser.add_argument("--minutes", type=float, default=45)
    parser.add_argument("--jars", nargs="*", default=[])
    args = parser.parse_args()
    end = time.monotonic() + args.minutes * 60
    took, hangs = [], 0
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as directory:
        root = Path(directory)
        neoforge.install(root, neoforge.neo_version(Path(__file__).resolve().parents[2]),
                         {"level-seed": "500500500", "online-mode": "false", "max-tick-time": "-1"})
        neoforge.set_mods(root, *args.jars)
        while time.monotonic() < end and hangs < 6:
            shutil.rmtree(root / "world", ignore_errors=True)
            (root / "config").mkdir(exist_ok=True)
            (root / "config" / "netherdepths-overlay-server.toml").write_text(check.OVERLAY_CONFIG)
            pause = random.choice([0, 0, 0.05, 0.2, 0.5])
            server = Quiet(root)
            try:
                server._wait(neoforge.READY, 300, "reaching ready")
                STEPS[args.mode](server, pause)
                seconds = stop(server, root)
            finally:
                server._kill()
            if seconds is None or seconds > 25:
                hangs += 1
            took.append(seconds)
            print(f"stop {len(took)}: pause {pause}, {'HUNG' if seconds is None else f'{seconds:.1f}s'}", flush=True)
    done = [s for s in took if s is not None]
    summary = f"{args.mode}: {len(took)} stops, {hangs} hung, longest finished {max(done, default=0):.1f}s"
    print(f"::notice::{summary}", flush=True)


if __name__ == "__main__":
    main()
