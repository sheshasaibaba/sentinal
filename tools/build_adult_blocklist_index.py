#!/usr/bin/env python3
"""
Compile a hosts/domain blocklist file (e.g., BlockListProject porn.txt) plus Sentinel's
curated built-in adult domains into a zero-heap memory-mappable sorted 64-bit hash binary
asset (`adult_domains_v1.bin`).

Binary format (Big-Endian):
  Bytes 0..3:  Magic ASCII "SNTL"
  Bytes 4..7:  uint32 version = 1
  Bytes 8..11: uint32 count = N
  Bytes 12..:  N * 8-byte unsigned 64-bit hashes (first 8 bytes of SHA-256 of normalized UTF-8
               domain), sorted in ascending unsigned 64-bit order.

Usage:
  python3 tools/build_adult_blocklist_index.py \
      --input /home/sheshasaibaba/Downloads/porn.txt \
      --curated-kt core/data/src/main/kotlin/com/sentinel/app/core/data/repository/BlocklistRepository.kt \
      --output core/blocker/src/main/assets/adult_domains_v1.bin
"""

import argparse
import hashlib
import os
import re
import struct
import sys


MAGIC = b"SNTL"
VERSION = 1


def normalize_domain(raw: str) -> str:
    s = raw.strip().lower()
    if not s or s.startswith("#"):
        return ""
    parts = s.split()
    if len(parts) >= 2 and parts[0] in ("0.0.0.0", "127.0.0.1", "::", "::1"):
        dom = parts[1]
    else:
        dom = parts[0]
    dom = dom.split("#", 1)[0].strip().strip(".")
    if dom.startswith("www."):
        dom = dom[4:]
    if "." not in dom or " " in dom:
        return ""
    try:
        dom = dom.encode("idna").decode("ascii").lower()
    except UnicodeError:
        return ""
    return dom


def extract_curated_adult_domains(kt_path: str) -> set[str]:
    if not kt_path or not os.path.exists(kt_path):
        return set()
    with open(kt_path, "r", encoding="utf-8") as f:
        text = f.read()
    m = re.search(r"val\s+adultDomains\s*:\s*Set<String>\s*=\s*setOf\((.*?)\)", text, re.S)
    if not m:
        return set()
    raw_items = re.findall(r'"([^"]+)"', m.group(1))
    out = set()
    for item in raw_items:
        norm = normalize_domain(item)
        if norm:
            out.add(norm)
    return out


def collapse_redundant_subdomains(domains: set[str]) -> set[str]:
    sorted_by_depth = sorted(domains, key=lambda d: (d.count("."), d))
    roots: set[str] = set()
    for d in sorted_by_depth:
        labels = d.split(".")
        covered = False
        for i in range(1, len(labels)):
            parent = ".".join(labels[i:])
            if parent in roots:
                covered = True
                break
        if not covered:
            roots.add(d)
    return roots


def domain_hash64(domain: str) -> int:
    digest = hashlib.sha256(domain.encode("utf-8")).digest()
    return struct.unpack(">Q", digest[:8])[0]


def main() -> int:
    parser = argparse.ArgumentParser(description="Build Sentinel binary adult domain hash index.")
    parser.add_argument("--input", required=True, help="Path to hosts/domain list (e.g., porn.txt)")
    parser.add_argument("--curated-kt", default="", help="Optional BlocklistRepository.kt to merge adultDomains")
    parser.add_argument("--output", required=True, help="Output .bin asset path")
    args = parser.parse_args()

    domains: set[str] = set()
    with open(args.input, "r", encoding="utf-8", errors="ignore") as f:
        for line in f:
            norm = normalize_domain(line)
            if norm:
                domains.add(norm)

    curated = extract_curated_adult_domains(args.curated_kt)
    domains.update(curated)

    roots = collapse_redundant_subdomains(domains)
    hashes = sorted(domain_hash64(d) for d in roots)
    unique_hashes = sorted(set(hashes))
    if len(unique_hashes) != len(hashes):
        print(f"WARNING: {len(hashes) - len(unique_hashes)} 64-bit hash collisions deduplicated.", file=sys.stderr)

    os.makedirs(os.path.dirname(os.path.abspath(args.output)), exist_ok=True)
    with open(args.output, "wb") as out:
        out.write(MAGIC)
        out.write(struct.pack(">II", VERSION, len(unique_hashes)))
        out.write(struct.pack(f">{len(unique_hashes)}Q", *unique_hashes))

    size_mb = os.path.getsize(args.output) / (1024 * 1024)
    print(
        f"Built {args.output}: {len(domains):,} unique domains -> "
        f"{len(roots):,} collapsed roots -> {len(unique_hashes):,} 64-bit hashes ({size_mb:.2f} MB)"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
