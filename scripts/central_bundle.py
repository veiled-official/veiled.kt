import hashlib
import sys
import zipfile
from pathlib import Path

repository, output = map(Path, sys.argv[1:3])
relative = Path("lol/veiled/veiled-kt/1.0.0")
directory = repository / relative
stem = "veiled-kt-1.0.0"
names = [stem + suffix for suffix in (".pom", ".jar", "-sources.jar", "-javadoc.jar")]
with zipfile.ZipFile(output, "w", zipfile.ZIP_DEFLATED) as bundle:
    for name in names:
        for filename in (name, name + ".asc"):
            data = (directory / filename).read_bytes()
            if not data:
                raise ValueError("Empty artifact: " + filename)
            entry = str(relative / filename).replace("\\", "/")
            bundle.writestr(entry, data)
            for algorithm in ("md5", "sha1", "sha256", "sha512"):
                bundle.writestr(entry + "." + algorithm, hashlib.new(algorithm, data).hexdigest())
