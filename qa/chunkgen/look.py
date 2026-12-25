"""Prints the bytecode of some FreeTerraForged classes as packed annotations: which of its answers depend on what is cached."""
import base64, re, subprocess, sys, zipfile, zlib

jar, pattern, start = sys.argv[1], re.compile(sys.argv[2]), int(sys.argv[3])
names = [n[:-6] for n in zipfile.ZipFile(jar).namelist() if n.endswith(".class")]
text = "\n".join(names) if sys.argv[2] == "LIST" else subprocess.run(
    ["javap", "-p", "-c", "-constants", "-cp", jar, *[n.replace("/", ".") for n in names if pattern.search(n)]], capture_output=True, text=True).stdout
text = re.sub(r"^ +\d+: ", " ", text, flags=re.M)
text = re.sub(r" +#\d+(, +\d+)? +// ", " ", text)
packed = base64.b64encode(zlib.compress(text.encode(), 9)).decode()
parts = [packed[i:i + 3900] for i in range(0, len(packed), 3900)]
print("parts", len(parts), "characters", len(text))
for i, part in list(enumerate(parts))[start:start + 10]:
    print(f"::notice title=look {i + 1}/{len(parts)}::{part}")
