"""CI-only check of the /netherdepths commands on a real NeoForge dedicated server.

1. The shipped jar has no class that registers a command, and holds everything else the QA build does.
2. With the shipped jar and the overlay on, the console does not know any /netherdepths command, while
   vanilla's /locate finds an overlay structure.
3. With the QA build in its place, every /netherdepths command answers.

Usage: python3 scripts/check_shipped_commands.py <mod jar> --qa-build <jar>
"""
import argparse
import tempfile
import zipfile
from pathlib import Path

import neoforge_server as neoforge

OVERLAY_CONFIG = 'netherFloorOverlayDimensions = ["minecraft:overworld"]\n'
# The overlay structures that can start in any of the band's biomes.
STRUCTURES = ("fortress", "portal_frame")
# In the band, in the middle of the chunks that are force-loaded below.
AT = "execute positioned 0 -40 0 run "
COMMANDS = {
    "netherdepths features 3": r"Nether features in the band, \d+ loaded chunks",
    "netherdepths exposedfluids 3": r"Scanned \d+ loaded chunks",
    "netherdepths structures 3": r"Overlay Nether fossil in minecraft:overworld: ",
    "netherdepths fortress 3": r"Overlay fortress in minecraft:overworld: ",
    "netherdepths spire 3": r"Loaded chunks scanned within 3 chunks: \d+; spires referenced",
    "netherdepths spire candidates 0": r"Nether Spire in minecraft:overworld: can start here",
    "netherdepths portalframe 3": r"Overlay unlit portal frame in minecraft:overworld: ",
    "netherdepths portalframe returnpick": r"Run this in the Nether",
    "netherdepths portalframe place unlit": r"Placed a unlit portal frame|Refused: no unlit portal frame",
    "netherdepths portalframe place lit": r"Placed a lit portal|Refused: no lit portal",
}


def entries(jar):
    with zipfile.ZipFile(jar) as archive:
        return {name for name in archive.namelist() if not name.endswith("/")}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("mod")
    parser.add_argument("--qa-build", required=True)
    args = parser.parse_args()

    shipped = neoforge.command_classes(args.mod)
    if shipped:
        raise SystemExit(f"The shipped jar registers commands: {shipped}")
    if not neoforge.command_classes(args.qa_build):
        raise SystemExit("The QA build registers no command")
    extra = entries(args.qa_build) - entries(args.mod)
    if not extra or entries(args.mod) - entries(args.qa_build) or any("Command" not in name for name in extra):
        raise SystemExit(f"The QA build must be the shipped mod plus its command classes; it adds {sorted(extra)}")

    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as directory:
        root = Path(directory)
        neoforge.install(root, neoforge.neo_version(Path(__file__).resolve().parent.parent),
                         {"level-seed": "500500500", "online-mode": "false", "max-tick-time": "-1"})
        (root / "config").mkdir(exist_ok=True)
        (root / "config" / "netherdepths-overlay-server.toml").write_text(OVERLAY_CONFIG)

        neoforge.set_mods(root, args.mod)
        with neoforge.Server(root) as server:
            for command in COMMANDS:
                server.run(command, neoforge.NO_SUCH_COMMAND)
            for name in STRUCTURES:
                answer = server.run(f"{AT}locate structure netherdepths:nether_floor_overlay_{name}",
                                    r"The nearest \S+ is at|Could not find a structure|There is no structure", 180)
                if not answer.group(0).startswith("The nearest"):
                    raise RuntimeError(f"No overlay {name} near spawn: {answer.group(0)}")
        print("Verified: the shipped jar has no command, and its overlay structures generate", flush=True)

        neoforge.set_mods(root, args.qa_build)
        with neoforge.Server(root) as server:
            server.run("forceload add -48 -48 63 63", r"[Mm]arked|No chunks", 180)
            for command, answer in COMMANDS.items():
                server.run(AT + command, answer, 120)
        print("Verified: every check command answers in the QA build", flush=True)


if __name__ == "__main__":
    main()
