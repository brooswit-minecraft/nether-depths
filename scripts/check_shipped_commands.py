"""CI-only check of the /netherdepths commands on a real NeoForge dedicated server.

1. The shipped jar has no class that registers a command, and holds everything else the QA build does.
2. With the shipped jar, the overlay on and every other setting at its default, the console does not know
   any /netherdepths command, and vanilla's /locate finds a Spire and the other overlay structures. The
   chunks at each located Spire are then generated, and the Spire must really stand there.
3. With the QA build in its place, every /netherdepths command answers, and its own list of Spire sites
   has the sites /locate gave.

Usage: python3 scripts/check_shipped_commands.py <mod jar> --qa-build <jar>
"""
import argparse
import tempfile
import time
import zipfile
from itertools import product
from pathlib import Path

import neoforge_server as neoforge

OVERLAY_CONFIG = 'netherFloorOverlayDimensions = ["minecraft:overworld"]\n'
# Places to search from, far enough apart for each to have its own nearest Spire.
ORIGINS = ((0, 0), (12000, 0), (-12000, 12000))
# Found from every origin.
STRUCTURES = ("spire", "fortress", "portal_frame", "bastion_remnant", "ruined_portal")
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


def locate(server, name, origin):
    """The x and z where vanilla's /locate finds this overlay structure, searching from the surface, or None."""
    structure = f"netherdepths:nether_floor_overlay_{name}"
    found = server.run(f"execute positioned {origin[0]} 100 {origin[1]} run locate structure {structure}",
                       rf"The nearest {structure} is at \[(-?\d+), ~, (-?\d+)\]|Could not find a structure|There is no structure",
                       180)
    return (int(found.group(1)), int(found.group(2))) if found.group(1) else None


def check_spire_stands(server, site):
    """Generates the chunks at a located Spire and looks for its centre column, which runs from root to tip.

    Every chunk must be there, not only the centre one, before they are let go: Minecraft can stop for ever
    ("Saving worlds" is its last line) when `stop` finds chunks that were let go while still generating.
    """
    x, z = site
    server.run(f"forceload add {x - 48} {z - 48} {x + 48} {z + 48}", r"[Mm]arked|No chunks", 60)
    deadline = time.monotonic() + 240
    for chunk in product(range(x - 48, x + 49, 16), range(z - 48, z + 49, 16)):
        while not server.test(f"if loaded {chunk[0]} 64 {chunk[1]}"):
            if time.monotonic() > deadline:
                raise RuntimeError(f"The chunk at {chunk}, for the Spire at {site}, did not generate")
            time.sleep(1)
    column = [y for y in range(0, 60) if server.test(f"if block {x} {y} {z} minecraft:polished_basalt")]
    if len(column) < 40:
        raise RuntimeError(f"/locate gave a Spire at {site}, but its centre column has only {len(column)} of its blocks")
    server.run("forceload remove all", r"[Uu]nmarked")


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
            spires = []
            for name in STRUCTURES:
                sites = [locate(server, name, origin) for origin in ORIGINS]
                print(f"/locate {name} from {ORIGINS}: {sites}", flush=True)
                if not all(sites):
                    raise RuntimeError(f"/locate did not find an overlay {name}: {sites}")
                if name == "spire":
                    spires = sites
            for site in spires:
                check_spire_stands(server, site)
        print("Verified: the shipped jar has no command, /locate finds its overlay structures, "
              f"and a Spire stands at each of {spires}", flush=True)

        neoforge.set_mods(root, args.qa_build)
        with neoforge.Server(root) as server:
            server.run("forceload add -48 -48 63 63", r"[Mm]arked|No chunks", 180)
            for command, answer in COMMANDS.items():
                server.run(AT + command, answer, 120)
            for x, z in spires:
                server.run(f"execute positioned {x} 100 {z} run netherdepths spire candidates 0",
                           rf"site x {x} z {z} .*SPIRE: ", 120)
            # Not required: fossils only start in a soul sand valley where the band is deep. The counts say why.
            fossils = [locate(server, "nether_fossil", origin) for origin in ORIGINS]
            print(f"/locate nether_fossil from {ORIGINS}: {fossils}", flush=True)
            server.run("netherdepths structures 0", r"Start attempts since the server started: .*fossil biome")
        print("Verified: every check command answers in the QA build, and it lists the same Spires", flush=True)


if __name__ == "__main__":
    main()
