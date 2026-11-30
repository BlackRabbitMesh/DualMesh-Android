#!/usr/bin/env python3
"""Report APK signing schemes and rotation capability without Android SDK tools.

This reads the APK Signing Block only. It does not verify signatures; use apksigner
in CI for verification. Its purpose is to make signer-migration decisions auditable.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import struct
from pathlib import Path
from typing import Any

V2_BLOCK_ID = 0x7109871A
V3_BLOCK_ID = 0xF05368C0
V31_BLOCK_ID = 0x1B93AD61
STRIPPING_PROTECTION_ATTR = 0xBEEFF00D
PROOF_OF_ROTATION_ATTR = 0x3BA06F8C
ROTATION_MIN_SDK_ATTR = 0x559F8B02
ROTATION_ON_DEV_RELEASE_ATTR = 0xC2A6B3BA
ATTR_NAMES = {
    STRIPPING_PROTECTION_ATTR: "stripping-protection",
    PROOF_OF_ROTATION_ATTR: "proof-of-rotation",
    ROTATION_MIN_SDK_ATTR: "rotation-min-sdk",
    ROTATION_ON_DEV_RELEASE_ATTR: "rotation-on-dev-release",
}
SIGNING_BLOCK_MAGIC = b"APK Sig Block 42"


class SigningBlockError(ValueError):
    """Raised when the APK Signing Block cannot be located or parsed."""


def _u32(data: bytes, offset: int) -> int:
    if offset + 4 > len(data):
        raise SigningBlockError("truncated uint32")
    return struct.unpack_from("<I", data, offset)[0]


def _u64(data: bytes, offset: int) -> int:
    if offset + 8 > len(data):
        raise SigningBlockError("truncated uint64")
    return struct.unpack_from("<Q", data, offset)[0]


def _length_prefixed(data: bytes, offset: int = 0) -> tuple[bytes, int]:
    size = _u32(data, offset)
    start = offset + 4
    end = start + size
    if end > len(data):
        raise SigningBlockError("length-prefixed value exceeds buffer")
    return data[start:end], end


def signing_blocks(data: bytes) -> dict[int, bytes]:
    """Return the ID/value pairs in an APK Signing Block."""
    eocd = data.rfind(b"PK\x05\x06")
    if eocd < 0:
        raise SigningBlockError("APK end-of-central-directory record not found")
    directory_size = _u32(data, eocd + 12)
    directory_offset = _u32(data, eocd + 16)
    if directory_offset == 0xFFFFFFFF or directory_size == 0xFFFFFFFF:
        raise SigningBlockError("ZIP64 APKs are not supported by this inspector")
    footer = directory_offset - 24
    if footer < 0 or data[footer + 8 : footer + 24] != SIGNING_BLOCK_MAGIC:
        raise SigningBlockError("APK Signing Block not found")
    block_size = _u64(data, footer)
    block_start = directory_offset - block_size - 8
    if block_start < 0 or _u64(data, block_start) != block_size:
        raise SigningBlockError("APK Signing Block size mismatch")
    result: dict[int, bytes] = {}
    offset = block_start + 8
    while offset < footer:
        entry_size = _u64(data, offset)
        offset += 8
        if entry_size < 4 or offset + entry_size > footer:
            raise SigningBlockError("malformed APK Signing Block entry")
        entry_id = _u32(data, offset)
        result[entry_id] = data[offset + 4 : offset + entry_size]
        offset += entry_size
    return result


def _attributes(data: bytes) -> list[dict[str, Any]]:
    result: list[dict[str, Any]] = []
    offset = 0
    while offset < len(data):
        attribute, offset = _length_prefixed(data, offset)
        if len(attribute) < 4:
            raise SigningBlockError("additional attribute is too short")
        attr_id = _u32(attribute, 0)
        value = attribute[4:]
        item: dict[str, Any] = {
            "id": f"0x{attr_id:08x}",
            "name": ATTR_NAMES.get(attr_id, "unknown"),
            "value_hex": value.hex(),
        }
        if attr_id == ROTATION_MIN_SDK_ATTR and len(value) >= 4:
            item["value_int"] = struct.unpack_from("<i", value, 0)[0]
        result.append(item)
    return result


def _parse_scheme(block: bytes, scheme: str) -> dict[str, Any]:
    signers, _ = _length_prefixed(block)
    signer, _ = _length_prefixed(signers)
    signed_data, offset = _length_prefixed(signer)
    digests, offset = _length_prefixed(signed_data, 0)
    certificates, offset = _length_prefixed(signed_data, offset)
    digest_count = 0
    digest_offset = 0
    while digest_offset < len(digests):
        _, digest_offset = _length_prefixed(digests, digest_offset)
        digest_count += 1
    info: dict[str, Any] = {
        "signer_count": 1,
        "digest_count": digest_count,
        "signer_digests_sha256": [],
        "attributes": [],
    }
    certificate_offset = 0
    while certificate_offset < len(certificates):
        certificate, certificate_offset = _length_prefixed(certificates, certificate_offset)
        if certificate:
            info["signer_digests_sha256"].append(hashlib.sha256(certificate).hexdigest())
    if scheme == "v2":
        attributes, _ = _length_prefixed(signed_data, offset)
    else:
        min_sdk = _u32(signed_data, offset)
        max_sdk = _u32(signed_data, offset + 4)
        info["min_sdk"] = min_sdk
        info["max_sdk"] = max_sdk
        attributes, _ = _length_prefixed(signed_data, offset + 8)
    info["attributes"] = _attributes(attributes)
    ids = {item["id"] for item in info["attributes"]}
    info["proof_of_rotation"] = f"0x{PROOF_OF_ROTATION_ATTR:08x}" in ids
    info["rotation_min_sdk"] = next(
        (
            item.get("value_int")
            for item in info["attributes"]
            if item["id"] == f"0x{ROTATION_MIN_SDK_ATTR:08x}"
        ),
        None,
    )
    return info


def inspect(data: bytes) -> dict[str, Any]:
    """Inspect signing schemes and rotation capability in APK bytes."""
    blocks = signing_blocks(data)
    schemes: dict[str, Any] = {}
    for block_id, scheme in ((V2_BLOCK_ID, "v2"), (V3_BLOCK_ID, "v3"), (V31_BLOCK_ID, "v3.1")):
        if block_id in blocks:
            schemes[scheme] = _parse_scheme(blocks[block_id], scheme)
    rotation_capable = any(
        scheme.get("proof_of_rotation") or scheme.get("rotation_min_sdk") is not None
        for scheme in schemes.values()
    )
    return {
        "schemes": schemes,
        "v31_present": "v3.1" in schemes,
        "rotation_capable": rotation_capable,
        "in_place_upgrade_to_new_signer_possible": rotation_capable,
    }


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--json", action="store_true", help="emit JSON instead of human-readable text")
    args = parser.parse_args()
    report = inspect(args.apk.read_bytes())
    if args.json:
        print(json.dumps(report, indent=2))
        return
    for name, scheme in report["schemes"].items():
        digests = ", ".join(scheme["signer_digests_sha256"]) or "none-parsed"
        attrs = ", ".join(item["name"] for item in scheme["attributes"]) or "none"
        scope = ""
        if "min_sdk" in scheme:
            scope = f" (SDK {scheme['min_sdk']}..{scheme['max_sdk']})"
        print(f"{name}{scope}: signer SHA-256 {digests}; attributes {attrs}")
    print(f"rotation capable: {report['rotation_capable']}")
    print(f"new signer can upgrade installed app: {report['in_place_upgrade_to_new_signer_possible']}")


if __name__ == "__main__":
    main()
