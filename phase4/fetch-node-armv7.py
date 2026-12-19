#!/usr/bin/env python3
"""Fetch the Node.js 24 runtime for the sidecar (armv7 default; aarch64
for the Android 8/8.1 arm64 fallback, where the Bun sidecar needs API 28).

Bun has no Android arm32 target, so the 32-bit sidecar runs the same
server bundle (build-sidecar-node.ts) on Node.js. Upstream Node does
not publish Android binaries; the Termux project builds Node LTS for
Android arm (bionic, /system/bin/linker) from the official nodejs.org
sources with a maintained patch set. This script downloads the
official Termux .deb packages, verifies each SHA256 against the
signed-repo package index, extracts only the runtime libraries, and
renames versioned sonames (libssl.so.4 -> libssl.so) so Android's
installer extracts them from jniLibs (it only extracts lib*.so).
Renaming is done by patching the exact strings inside .dynstr to the
shorter name; RUNPATH is rewritten to $ORIGIN the same way.

Output: phase4/out-armv7/node-libs/ (gitignored) with libnode.so
(the executable) plus its dependency libraries and cacert.pem.
Long term this should be replaced by building Node from source with
our own prefix and small-icu; see ANDROID_PORT.md.
"""

import gzip
import hashlib
import io
import json
import struct
import sys
import tarfile
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ARCH = sys.argv[1] if len(sys.argv) > 1 else "arm"
assert ARCH in ("arm", "aarch64"), ARCH
OUT = ROOT / "phase4" / ("out-armv7" if ARCH == "arm" else "out-arm64-node") / "node-libs"
BASE = "https://packages.termux.dev/apt/termux-main/"
INDEX = BASE + f"dists/stable/main/binary-{ARCH}/Packages.gz"
PACKAGES = ["nodejs-lts", "libc++", "openssl", "c-ares", "libicu",
            "libsqlite", "zlib", "ca-certificates"]


def fetch(url: str) -> bytes:
    req = urllib.request.Request(url, headers={"User-Agent": "opencode-infinite-build"})
    with urllib.request.urlopen(req) as resp:
        return resp.read()


def parse_index(data: bytes) -> dict:
    pkgs = {}
    for stanza in gzip.decompress(data).decode().split("\n\n"):
        fields = {}
        for line in stanza.splitlines():
            if ": " in line and not line.startswith(" "):
                key, value = line.split(": ", 1)
                fields[key] = value
        if "Package" in fields:
            pkgs[fields["Package"]] = fields
    return pkgs


def deb_files(data: bytes):
    """Yield (name, bytes) for regular files in a .deb's data.tar.*"""
    assert data[:8] == b"!<arch>\n", "not a .deb"
    off = 8
    while off < len(data):
        header = data[off:off + 60]
        name = header[0:16].decode().strip()
        size = int(header[48:58].decode().strip())
        body = data[off + 60:off + 60 + size]
        if name.startswith("data.tar"):
            with tarfile.open(fileobj=io.BytesIO(body)) as tar:
                for member in tar.getmembers():
                    if member.isfile():
                        yield member.name, tar.extractfile(member).read()
            return
        off += 60 + size + (size % 2)


def patch_dynstr(blob: bytearray, replacements: dict) -> int:
    """Replace exact NUL-terminated strings in ELF string tables.

    Only shorter-or-equal replacements are supported (the new string
    is NUL-padded); that covers soname de-versioning and RUNPATH.
    """
    assert blob[:4] == b"\x7fELF" and blob[4] in (1, 2), "expected ELF"
    is64 = blob[4] == 2
    if is64:
        e_shoff = struct.unpack_from("<Q", blob, 0x28)[0]
        e_shentsize = struct.unpack_from("<H", blob, 0x3A)[0]
        e_shnum = struct.unpack_from("<H", blob, 0x3C)[0]
    else:
        e_shoff = struct.unpack_from("<I", blob, 0x20)[0]
        e_shentsize = struct.unpack_from("<H", blob, 0x2E)[0]
        e_shnum = struct.unpack_from("<H", blob, 0x30)[0]
    patched = 0
    for i in range(e_shnum):
        sh = e_shoff + i * e_shentsize
        sh_type = struct.unpack_from("<I", blob, sh + 4)[0]
        if sh_type != 3:  # SHT_STRTAB
            continue
        if is64:
            sh_offset, sh_size = struct.unpack_from("<QQ", blob, sh + 24)
        else:
            sh_offset, sh_size = struct.unpack_from("<II", blob, sh + 16)
        section = bytes(blob[sh_offset:sh_offset + sh_size])
        for old, new in replacements.items():
            needle = old.encode() + b"\0"
            start = 0
            while True:
                pos = section.find(needle, start)
                if pos == -1:
                    break
                # Must be a whole string, not a suffix of a longer one.
                if pos == 0 or section[pos - 1] == 0:
                    assert len(new) <= len(old), (old, new)
                    at = sh_offset + pos
                    blob[at:at + len(old)] = new.encode().ljust(len(old), b"\0")
                    patched += 1
                start = pos + 1
    return patched


def main() -> int:
    OUT.mkdir(parents=True, exist_ok=True)
    index = parse_index(fetch(INDEX))
    manifest = {}
    files = {}
    for name in PACKAGES:
        entry = index[name]
        url = BASE + entry["Filename"]
        data = fetch(url)
        digest = hashlib.sha256(data).hexdigest()
        if digest != entry["SHA256"]:
            print(f"SHA256 mismatch for {name}: {digest} != {entry['SHA256']}",
                  file=sys.stderr)
            return 1
        manifest[name] = {"version": entry["Version"], "sha256": digest,
                          "filename": entry["Filename"]}
        print(f"{name} {entry['Version']} sha256 ok ({len(data)} bytes)")
        for path, content in deb_files(data):
            files[path.lstrip("./")] = content

    prefix = "data/data/com.termux/files/usr/"
    libs = {}
    for path, content in files.items():
        if path == prefix + "bin/node":
            libs["libnode.so"] = bytearray(content)
        elif path.startswith(prefix + "lib/") and ".so" in Path(path).name:
            libs[Path(path).name] = bytearray(content)
        elif path.endswith("etc/tls/cert.pem") or path.endswith("share/ca-certificates/cacert.pem"):
            (OUT / "cacert.pem").write_bytes(content)

    # De-version sonames: libssl.so.4 -> libssl.so, libicui18n.so.79 -> libicui18n.so
    renames = {}
    for name in list(libs):
        base, dot, suffix = name.partition(".so.")
        if dot and suffix.replace(".", "").isdigit():
            renames[name] = base + ".so"
    replacements = dict(renames)
    # DT_NEEDED usually carries only the major version (libz.so.1,
    # libicui18n.so.79) while files carry the full version; map every
    # truncation of the version suffix to the de-versioned name too.
    for name, target in renames.items():
        parts = name.split(".")
        for cut in range(len(parts) - 1, 1, -1):
            replacements[".".join(parts[:cut])] = target
    # Keep only the runtime closure of libnode.so.
    keep = {"libnode.so", "libc++_shared.so", "libcares.so", "libcrypto.so",
            "libssl.so", "libicudata.so", "libicui18n.so", "libicuuc.so",
            "libsqlite3.so", "libz.so"}
    libs = {n: b for n, b in libs.items() if renames.get(n, n) in keep}
    replacements["/data/data/com.termux/files/usr/lib"] = "$ORIGIN"
    replacements["/data/data/com.termux/files/usr/lib:"
                 "/data/data/com.termux/files/usr/lib"] = "$ORIGIN"

    for name, blob in libs.items():
        count = patch_dynstr(blob, replacements)
        target = renames.get(name, name)
        (OUT / target).write_bytes(blob)
        print(f"{name} -> {target} ({len(blob)} bytes, {count} strings patched)")

    (OUT / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n")
    print(f"wrote {len(libs)} libraries to {OUT}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
