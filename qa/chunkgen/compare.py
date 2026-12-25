"""QA only: same-seed chunk comparison and timing of two Nether Depths jars on a real NeoForge server.

compare.py MODE --base JAR --new JAR --ftf JAR [--with-ftf] --out DIR
MODE is equal (one generation worker, chunks asked for one by one in a fixed order, every chunk hashed), time (default workers,
chunks asked for together, builds taking turns) or profile (one flight recording per build).
"""
import argparse
import array
import collections
import concurrent.futures
import gzip
import hashlib
import os
import re
import shutil
import statistics
import struct
import subprocess
import sys
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parents[1] / "scripts"))
import neoforge_server  # noqa: E402

NEOFORGE = "21.1.268"
OVERLAY = 'netherFloorOverlayDimensions = ["minecraft:overworld"]\n'
EQUAL_SEEDS = ["500500500", "-7294812093748123", "42"]
EQUAL_GRIDS = "a,300,300,6;b,-420,260,6;c,150,-610,6;d,520,-150,9;e,-250,-480,9"
TIME_SEED = "500500500"
TIME_GRIDS = "warm1,-300,-300,8;warm2,400,-300,8;m1,300,300,8;m2,-420,260,8;m3,150,-610,8"


def notice(title, text):
    print(f"::notice title={title}::" + text[:3900].replace("%", "%25").replace("\n", "%0A"), flush=True)


def build_probe(root, ftf):
    classes = root / "probe-classes"
    classes.mkdir()
    libraries = sorted((root / "libraries").rglob("*.jar"),
                       key=lambda p: (not p.name.startswith("neoforge-"), "slim" in p.name, str(p)))
    classpath = os.pathsep.join(str(p) for p in [*libraries, ftf])
    result = subprocess.run(["javac", "-proc:none", "-nowarn", "--release", "21", "-cp", classpath, "-d", str(classes),
                             *map(str, sorted((HERE / "src").rglob("*.java")))],
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    if result.returncode:
        notice("probe compile", result.stdout)
        raise SystemExit(result.stdout)
    jar = root / "ndprobe.jar"
    with zipfile.ZipFile(jar, "w") as archive:
        for folder in (classes, HERE / "resources"):
            for path in sorted(folder.rglob("*")):
                if path.is_file():
                    archive.write(path, path.relative_to(folder).as_posix())
    return jar


def run(root, jars, seed, jvm, preset=None, port=25599):
    shutil.rmtree(root / "world", ignore_errors=True)
    if preset:
        (root / "world" / "datapacks").mkdir(parents=True)
        shutil.copy(preset, root / "world" / "datapacks" / "freeterraforged-preset.zip")
    neoforge_server.set_mods(root, *jars)
    (root / "config").mkdir(exist_ok=True)
    (root / "config" / "netherdepths-overlay-server.toml").write_text(OVERLAY)
    (root / "server.properties").write_text(
        f"server-ip=127.0.0.1\nserver-port={port}\nonline-mode=false\nlevel-seed={seed}\nmax-tick-time=-1\n"
        "view-distance=6\nsimulation-distance=4\ndifficulty=easy\n")
    (root / "user_jvm_args.txt").write_text("\n".join(["-Xms6G", "-Xmx6G", *jvm]) + "\n")
    server = subprocess.Popen(["bash", "run.sh", "nogui"], cwd=root, stdin=subprocess.DEVNULL,
                              stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, errors="replace")
    try:
        stdout, _ = server.communicate(timeout=1500)
    except subprocess.TimeoutExpired:
        for pid in subprocess.run(["pgrep", "-x", "java"], capture_output=True, text=True).stdout.split():
            stacks = subprocess.run(["jstack", pid], capture_output=True, text=True).stdout.split("\n\n")
            notice("server stuck", "\n\n".join(s[:1700] for s in stacks if re.search(r'"(Server thread|Worker-)', s)))
            subprocess.run(["kill", "-9", pid])
        raise SystemExit("stuck")
    result = argparse.Namespace(stdout=stdout)
    lines = [line.split("NDPROBE ", 1)[1].rstrip() for line in result.stdout.splitlines() if "NDPROBE " in line]
    if "DONE" not in lines:
        tail = [l for l in result.stdout.splitlines() if re.search(r"FAILED|Exception|Caused by|ERROR|\tat ", l)][:25]
        notice("server failed", "\n".join(tail + result.stdout.splitlines()[-15:]))
        raise SystemExit(result.stdout[-6000:])
    return lines


def make_preset(root, ftf, probe):
    run(root, [ftf, probe], "1", ["-Dndprobe.preset=true"])
    output = root / "preset-work" / "output"
    target = root / "freeterraforged-preset.zip"
    with zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED) as archive:
        for path in sorted(output.rglob("*")):
            if path.is_file():
                archive.write(path, path.relative_to(output).as_posix())
    return target


def read(path):
    chunks = {}
    for line in Path(path).read_text().splitlines():
        grid, x, z, *parts = line.split(" ")
        chunks[(int(x), int(z))] = (grid, dict(part.rsplit(":", 1) for part in parts))
    return chunks


def difference(first, second):
    a, b = read(first), read(second)
    parts, where = collections.Counter(), []
    if a.keys() != b.keys():
        return f"DIFFERENT CHUNKS {len(a)} {len(b)}", False
    for key in a:
        found = [k for k in sorted(set(a[key][1]) | set(b[key][1])) if a[key][1].get(k) != b[key][1].get(k)]
        parts.update(found)
        if found:
            where.append(f"{a[key][0]} {key} {found}")
    clean = not parts
    return (f"{len(a)} chunks, {len(where)} differ" + ("" if clean else f"; by part {dict(parts)}; first {where[:6]}")), clean


def details(first, second, limit=7):
    """What exactly differs in the first few chunks that do."""
    a, b = read(first), read(second)
    keys = [k for k in a if k in b and a[k][1] != b[k][1]][:40]
    dumps = []
    for path in (first, second):
        found, names = {}, {}
        with gzip.open(f"{path}.gz", "rt") as lines:
            for line in lines:
                x, z, key, value = line.rstrip("\n").split("\t", 3)
                if key.startswith("#"):
                    names[int(key[1:])] = value
                elif (int(x), int(z)) in keys:
                    found[(int(x), int(z), key)] = value
        dumps.append((found, names))
    report, seen = [], collections.Counter()
    for x, z in keys:
        for key in sorted({k[2] for k in dumps[0][0] if k[:2] == (x, z)}):
            one, two = (d[0].get((x, z, key), "") for d in dumps)
            if one == two or key == "LastUpdate" or seen[key] >= limit:
                continue
            seen[key] += 1
            if key == "=blocks":
                flat = [[int(i) for run in text.split() for i in [run.split("*")[0]] * int(run.split("*")[1])] for text in (one, two)]
                cells = [i for i in range(len(flat[0])) if flat[0][i] != flat[1][i]]
                shown = [f"({x * 16 + (i & 15)},{(i >> 8) - 64},{z * 16 + (i >> 4 & 15)}) {dumps[0][1][flat[0][i]]}>{dumps[1][1][flat[1][i]]}"
                         for i in cells[:3]]
                report.append(f"{x},{z} blocks {len(cells)}: {shown}")
            else:
                at = next((i for i, (p, q) in enumerate(zip(one, two)) if p != q), min(len(one), len(two)))
                report.append(f"{x},{z} {key} ({len(one)}/{len(two)}): {one[max(0, at - 110):at + 50]} >> {two[at:at + 50]}")
    return "\n".join(report).replace("Block{minecraft:", "{")


def equal(root, common, base, new, preset, out, label, seeds, fixed):
    every = True
    kinds = set()
    for number, seed in enumerate(seeds):
        report = [f"seed {seed}"]
        files = {}
        arms = [("base", base), ("new", new)] + ([("again", base)] if number == 0 else [])
        for name, jar in arms:
            files[name] = out / f"{label}-{seed}-{name}.txt"
            lines = run(root, [*common, jar], seed,
                        ["-Dmax.bg.threads=1", f"-Dndprobe.grids={EQUAL_GRIDS}", "-Dndprobe.structureRadius=4",
                         f"-Dndprobe.out={files[name]}", f"-Dndprobe.fixedTies={str(fixed).lower()}"], preset)
            cpu = sum(float(re.search(r"threads_cpu_ms=([\d.]+)", l).group(1)) for l in lines if l.startswith("grid "))
            if name == "base":
                report += [l for l in lines if not l.startswith("grid ") and l != "DONE"]
                example = next(iter(read(files[name]).values()))[1]
                kinds = set(example)
            report.append(f"{name}: generation cpu {cpu:.0f} ms")
        if "again" in files:
            report.append("SAME BUILD TWICE: " + difference(files["base"], files["again"])[0])
        text, clean = difference(files["base"], files["new"])
        every &= clean
        report.append("BASE AGAINST NEW: " + text)
        notice(f"{label} equal {seed}", "\n".join(report))
        if "again" in files and not difference(files["base"], files["again"])[1]:
            notice(f"{label} details same build {seed}", details(files["base"], files["again"]))
        if not clean:
            notice(f"{label} details {seed}", details(files["base"], files["new"]))
    notice(f"{label} equal", ("every chunk identical" if every else "SOME CHUNKS DIFFER") + f"; compared per chunk: {sorted(kinds)}")


def repeat(root, common, base, new, preset, out, label, seed, rounds):
    """Both builds several times in fresh worlds: which chunks vary, and between which runs."""
    files, facts = [], {}
    for number in range(rounds):
        for name, jar in ([("base", base), ("new", new)] if number % 2 == 0 else [("new", new), ("base", base)]):
            path = out / f"{label}-{seed}-{name}{number}.txt"
            lines = run(root, [*common, jar], seed,
                        ["-Dmax.bg.threads=1", f"-Dndprobe.grids={EQUAL_GRIDS}", "-Dndprobe.structureRadius=4",
                         f"-Dndprobe.out={path}", "-Dndprobe.fixedTies=true"], preset)
            facts[f"{name}{number}"] = "; ".join(l for l in lines if l.startswith(("steady", "starts", "hashed"))) + \
                f"; cpu {sum(float(re.search(r'threads_cpu_ms=([0-9.]+)', l).group(1)) for l in lines if l.startswith('grid ')):.0f} ms"
            files.append((f"{name}{number}", path, read(path)))
    files.sort(key=lambda f: f[0])
    report = [f"seed {seed}, {rounds} fresh worlds per build, {len(files[0][2])} chunks each"]
    report += [f"{name}: {facts[name] if name in ('base0', 'new0') else facts[name].rsplit('; ', 1)[1]}" for name in sorted(facts)]
    quiet = len(report)
    order_only = collections.Counter()
    for key in files[0][2]:
        for part in ("=blocks", "=biomes", "structures", "=entities", "=bytes", "=raw_bytes"):
            seen = {}
            answers = [seen.setdefault(f[2][key][1].get(part), len(seen)) for f in files]
            if len(seen) > 1 and part == "=raw_bytes" and len({f[2][key][1].get("=bytes") for f in files}) == 1:
                order_only[tuple(f"{f[0]}={'ABCDEFGH'[a]}" for f, a in zip(files, answers))] += 1
            elif len(seen) > 1 and part != "=raw_bytes":
                report.append(f"{key} {part}: " + " ".join(f"{f[0]}={'ABCDEFGH'[a]}" for f, a in zip(files, answers)))
                if part in ("=blocks", "structures"):
                    other = next(i for i, a in enumerate(answers) if a)
                    mark = f"{key[0]},{key[1]} {part.lstrip('=')}"
                    report += ["  " + l[:330] for l in details(files[0][1], files[other][1], 40).split("\n") if l.startswith(mark)]
    if len(report) == quiet:
        report.append("no chunk's blocks, biomes, structures or bytes vary in any run")
    report += [f"same content, names saved in another order: {count} chunks {' '.join(runs)}" for runs, count in order_only.items()]
    notice(f"{label} repeat {seed}", "\n".join(report))


def variants(root, common, base, new, preset, out, label, seed, rounds, expire=None, real_ties=False, workers=1):
    """Many fresh worlds of both builds, two servers at once: every version of a chunk and how often each build made it.
    The names are content hashes, so several jobs can be added up."""
    twin = root.with_name("server-new")
    shutil.copytree(root, twin, symlinks=True)
    made = {"base": [], "new": []}
    clock = [f"-Dndprobe.expire={expire}"] if expire is not None else []
    said = collections.Counter()

    def generate(name, where, jar, port, number):
        path = out / f"{label}-{seed}-{name}{number}.txt"
        lines = run(where, [*common, jar], seed,
            [f"-Dmax.bg.threads={workers}", f"-Dndprobe.grids={EQUAL_GRIDS}", "-Dndprobe.structureRadius=4",
             f"-Dndprobe.out={path}", f"-Dndprobe.fixedTies={str(not real_ties).lower()}", "-Dndprobe.fixedBees=true", *clock], preset, port)
        made[name].append(read(path))
        said.update(f"{name} {l}" for l in lines if l.startswith("expire "))
    for number in range(rounds):
        with concurrent.futures.ThreadPoolExecutor(2) as pool:
            for job in [pool.submit(generate, "base", root, base, 25599, number), pool.submit(generate, "new", twin, new, 25598, number)]:
                job.result()
    report = [f"seed {seed}, {rounds} fresh worlds per build, {len(made['base'][0])} chunks each"]
    report += [f"{line} x{n}" for line, n in sorted(said.items())]
    for part in ("=blocks", "=bytes"):
        for name in made:
            whole = collections.Counter(hashlib.sha256("".join(f"{k}{v[1].get(part)}" for k, v in sorted(f.items())).encode())
                                        .hexdigest()[:8] for f in made[name])
            report.append(f"whole world {part} {name}: " + " ".join(f"{h}x{n}" for h, n in sorted(whole.items())))
    first = len(report)
    for part in ("=blocks", "=biomes", "structures", "=entities", "=bytes"):
        for key in made["base"][0]:
            counts = {name: collections.Counter(str(f[key][1].get(part))[:5] for f in made[name]) for name in made}
            if len({*counts["base"], *counts["new"]}) > 1:
                show = {name: " ".join(f"{h}x{n}" for h, n in sorted(c.items())) for name, c in counts.items()}
                report.append(f"{key[0]},{key[1]} {part} base[{show['base']}] new[{show['new']}]")
    if len(report) == first:
        report.append("every world identical, both builds: blocks, biomes, structures, entities, bytes")
    notice(f"{label} variants {seed}" + (" real ties" if real_ties else "") + (f" {workers} workers" if workers != 1 else ""), "\n".join(report))


def trace(root, common, base, new, preset, out, label, seed, at, expire=None):
    """Where one block's history parts: the chunks around it after every generation step, in both builds."""
    block = [int(n) for n in at.split(",")]
    events = {}
    # Both servers at once, each in its own folder.
    twin = root.with_name("server-new")
    shutil.copytree(root, twin, symlinks=True)

    def generate(name, where, jar, port):
        run(where, [*common, jar], seed,
            ["-Dmax.bg.threads=1", f"-Dndprobe.grids={EQUAL_GRIDS}", "-Dndprobe.structureRadius=4",
             f"-Dndprobe.out={out / (name + '.txt')}", "-Dndprobe.fixedTies=true", f"-Dndprobe.trace={at}",
             f"-Dndprobe.traceOut={out / f'trace-{name}.gz'}", *([f"-Dndprobe.expire={expire}"] if expire is not None else [])], preset, port)
    with concurrent.futures.ThreadPoolExecutor(2) as pool:
        for job in [pool.submit(generate, "base", root, base, 25599), pool.submit(generate, "new", twin, new, 25598)]:
            job.result()
    for name in ("base", "new"):
        steps, notes = [], []
        with gzip.open(out / f"trace-{name}.gz") as f:
            def text():
                return f.read(struct.unpack(">H", f.read(2))[0]).decode()
            while (kind := text()) != "E":
                if kind == "S":
                    step = text()
                    x, z = struct.unpack(">ii", f.read(8))
                    steps.append((step, x, z, array.array("i", f.read(4 * 128 * 256))))
                    notes.append(f"-- {len(steps)} {step}: {x},{z}")
                else:
                    notes.append(text())
        events[name] = steps, notes
    left, right = events["base"][0], events["new"][0]
    report = [f"steps {len(left)} and {len(right)}, same order {[s[:3] for s in left] == [s[:3] for s in right]}"]
    known = set()
    for number, (a, b) in enumerate(zip(left, right), 1):
        if a[3] != b[3]:
            cells = [(a[1] * 16 + (i & 15), (i >> 8) - 64, a[2] * 16 + ((i >> 4) & 15)) for i in range(len(a[3])) if a[3][i] != b[3][i]]
            fresh = [c for c in cells if c not in known]
            if fresh:
                known.update(fresh)
                ids = [(a[3][i], b[3][i]) for i in range(len(a[3])) if a[3][i] != b[3][i]][:6]
                report.append(f"{number} {a[0]}: chunk {a[1]},{a[2]} {len(cells)} differ, {len(fresh)} new {fresh[:8]} ids (big endian) {[(struct.unpack('>I', struct.pack('<i', p))[0], struct.unpack('>I', struct.pack('<i', q))[0]) for p, q in ids]}")
    notice(f"{label} trace steps", "\n".join(report)[:3900])
    for name in events:
        notes = events[name][1]
        writes = [f"after {next((n for n in reversed(notes[:i]) if n.startswith('--')), 'start')} | {l}" for i, l in enumerate(notes) if l.startswith("write")]
        notice(f"{label} trace writes {name}", "\n".join(l[:900] for l in writes)[:3900])
    keep = {name: [l for l in events[name][1] if l.startswith(("weight", "carveTop", "biomes", "feature", "place"))] for name in events}
    differ = [f"{i}: {p} | {q}" for i, (p, q) in enumerate(zip(keep["base"], keep["new"])) if p != q]
    kinds = {name: collections.Counter(l.split()[0] for l in keep[name]) for name in keep}
    moved = collections.Counter(d.split()[1] for d in differ)
    notice(f"{label} trace kinds", f"asked {dict(kinds['base'])} and {dict(kinds['new'])}, differ {dict(moved)}\n"
           + "\n".join(d[:400] for kind in moved for d in [e for e in differ if e.split()[1] == kind][:6]))
    notice(f"{label} trace field", f"{len(keep['base'])} and {len(keep['new'])} answers, {len(differ)} differ in order\n" + "\n".join(differ[:18]) + "\nbase column: "
           + "; ".join(l for l in keep["base"] if f" {block[0]},{block[2]} " in l or f" {block[0]},{block[1]},{block[2]} " in l)[:900] + "\nnew column: "
           + "; ".join(l for l in keep["new"] if f" {block[0]},{block[2]} " in l or f" {block[0]},{block[1]},{block[2]} " in l)[:900])


def timing(root, common, base, new, preset, label, rounds):
    figures = collections.defaultdict(lambda: collections.defaultdict(list))
    for number in range(rounds):
        order = [("base", base), ("new", new)]
        for name, jar in (order if number % 2 == 0 else order[::-1]):
            lines = run(root, [*common, jar], TIME_SEED, ["-Dndprobe.parallel=true", f"-Dndprobe.grids={TIME_GRIDS}"], preset)
            total = collections.Counter()
            for line in lines:
                match = re.match(r"grid (m\d) chunks=(\d+) wall_ms=([\d.]+) threads_cpu_ms=([\d.]+)", line)
                if match:
                    total.update(chunks=int(match[2]), wall=float(match[3]), cpu=float(match[4]))
            for key in ("wall", "cpu"):
                figures[key][name].append(total[key] / total["chunks"])
    report = [f"{rounds} fresh worlds per build, 3 areas of 17x17 new chunks each after 2 warm-up areas, seed {TIME_SEED}, "
              f"{os.cpu_count()} cpus, ms per chunk"]
    for key, arms in figures.items():
        middle = {name: statistics.median(values) for name, values in arms.items()}
        report.append(f"{key}: base median {middle['base']:.2f} {[round(v, 2) for v in arms['base']]}, new median "
                      f"{middle['new']:.2f} {[round(v, 2) for v in arms['new']]}, change {100 * (middle['new'] / middle['base'] - 1):+.1f}%")
    notice(f"{label} time", "\n".join(report))


def profile(root, common, base, new, preset, out, label):
    for name, jar in (("base", base), ("new", new)):
        recording = out / f"{label}-{name}.jfr"
        run(root, [*common, jar], TIME_SEED,
            ["-Dndprobe.parallel=true", f"-Dndprobe.grids={TIME_GRIDS}", "-XX:+UnlockDiagnosticVMOptions", "-XX:+DebugNonSafepoints", "-XX:FlightRecorderOptions=stackdepth=200",
             f"-XX:StartFlightRecording=filename={recording},settings=profile,dumponexit=true"], preset)
        printed = subprocess.Popen(["java", "-Xmx2G", str(Path(__file__).with_name("JfrStacks.java")), str(recording)],
                                   stdout=subprocess.PIPE, text=True)
        total, inside, forge = 0, 0, 0
        own, entry, leaf = collections.Counter(), collections.Counter(), collections.Counter()
        inclusive = collections.Counter()
        for line in printed.stdout:
            thread, *stack = line.rstrip("\n").split("\t")
            if not (thread.startswith("Worker-") or thread == "Server thread"):
                continue
            frames = [tuple(f.replace("/", ".").split("#", 1)) for f in stack]
            total += 1
            forge += any("freeterraforged" in t for t, _ in frames)
            # Mixin handlers are merged into Minecraft's classes, but every one of them calls into the mod.
            mine = [f"{t.rsplit('.', 1)[1]}.{m}" for t, m in frames if "brooswitminecraft.netherdepths" in t]
            if mine:
                inside += 1
                own[mine[0]] += 1
                entry[mine[-1]] += 1
                inclusive.update(set(mine))
                leaf[f"{frames[0][0].rsplit('.', 1)[-1]}.{frames[0][1]}"] += 1

        if printed.wait() != 0:
            raise SystemExit("the recording could not be read")

        def top(counter, n):
            return ", ".join(f"{k} {100 * v / total:.1f}" for k, v in counter.most_common(n))
        notice(f"{label} profile {name}", f"{total} samples, stacks holding Nether Depths {100 * inside / total:.1f}%, "
               f"FreeTerraForged {100 * forge / total:.1f}% (percent of all samples below)\n"
               f"first own frame: {top(own, 22)}\nINCLUSIVE: {top(inclusive, 30)}\noutermost: {top(entry, 14)}\nleaf: {top(leaf, 16)}")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=["equal", "time", "profile", "ties", "stability", "repeat", "trace", "variants"])
    parser.add_argument("--base", required=True, type=Path)
    parser.add_argument("--new", required=True, type=Path)
    parser.add_argument("--ftf", required=True, type=Path)
    parser.add_argument("--with-ftf", action="store_true")
    parser.add_argument("--seed", type=int, help="only this one of the equality seeds, counted from 0")
    parser.add_argument("--chunks", default="", help="ties: x,z;x,z")
    parser.add_argument("--fixed-ties", action="store_true", help="biome ties and bee nests decided the same way every time")
    parser.add_argument("--rounds", type=int, default=5)
    parser.add_argument("--expire", type=int, help="variants with FreeTerraForged: stop its cache timer, drop its cache every N chunks")
    parser.add_argument("--real-ties", action="store_true", help="variants: biome ties as Minecraft settles them")
    parser.add_argument("--workers", type=int, default=1, help="variants: generation workers")
    parser.add_argument("--out", required=True, type=Path)
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    root = args.out.resolve() / "server"
    root.mkdir()
    neoforge_server.install(root, NEOFORGE, {})
    probe = build_probe(root, args.ftf.resolve())
    label = "ftf" if args.with_ftf else "plain"
    preset = make_preset(root, args.ftf, probe) if args.with_ftf else None
    common = [probe, args.ftf] if args.with_ftf else [probe]
    out = args.out.resolve()
    if args.mode == "equal":
        equal(root, common, args.base, args.new, preset, out, label, [EQUAL_SEEDS[args.seed]] if args.seed is not None else EQUAL_SEEDS, args.fixed_ties)
    elif args.mode in ("ties", "stability"):
        for name, jar in (("base", args.base), ("new", args.new)):
            lines = run(root, [*common, jar], EQUAL_SEEDS[args.seed or 0], ["-Dmax.bg.threads=1", f"-Dndprobe.{args.mode}={args.chunks}"], preset)
            notice(f"{label} {args.mode} {EQUAL_SEEDS[args.seed or 0]} {name}", "\n".join(l for l in lines if l != "DONE"))
    elif args.mode == "repeat":
        repeat(root, common, args.base, args.new, preset, out, label, EQUAL_SEEDS[args.seed or 0], args.rounds)
    elif args.mode == "variants":
        variants(root, common, args.base, args.new, preset, out, label, EQUAL_SEEDS[args.seed or 0], args.rounds, args.expire, args.real_ties, args.workers)
    elif args.mode == "trace":
        trace(root, common, args.base, args.new, preset, out, label, EQUAL_SEEDS[args.seed or 0], args.chunks, args.expire)
    elif args.mode == "time":
        timing(root, common, args.base, args.new, preset, label, args.rounds)
    else:
        profile(root, common, args.base, args.new, preset, out, label)


if __name__ == "__main__":
    main()
