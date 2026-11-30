import struct
import unittest

from inspect_apk_signing import (
    PROOF_OF_ROTATION_ATTR,
    ROTATION_MIN_SDK_ATTR,
    V2_BLOCK_ID,
    V3_BLOCK_ID,
    V31_BLOCK_ID,
    inspect,
)


def lp(value):
    return struct.pack("<I", len(value)) + value


def attribute(attr_id, value):
    return lp(struct.pack("<I", attr_id) + value)


def scheme(digests=None, certificate=b"CERT", attributes=b"", v3=False):
    digests = lp(b"digest") if digests is None else digests
    signed = lp(digests) + lp(lp(certificate))
    if v3:
        signed += struct.pack("<II", 24, 0x7FFFFFFF)
    signed += lp(attributes)
    signer = lp(signed) + b"signatures-and-key"
    return lp(lp(signer))


def apk(entries):
    pairs = b"".join(struct.pack("<Q", 4 + len(value)) + struct.pack("<I", block_id) + value
                     for block_id, value in entries)
    block_size = len(pairs) + 24
    block = struct.pack("<Q", block_size) + pairs + struct.pack("<Q", block_size) + b"APK Sig Block 42"
    eocd = b"PK\x05\x06" + b"\x00" * 12 + struct.pack("<II", len(block), 0) + b"\x00" * 2
    return block + eocd


class ApkSigningInspection(unittest.TestCase):
    def test_v3_without_lineage_cannot_upgrade_to_a_new_signer(self):
        data = apk([(V2_BLOCK_ID, scheme()), (V3_BLOCK_ID, scheme(v3=True))])
        report = inspect(data)
        self.assertEqual(set(report["schemes"]), {"v2", "v3"})
        self.assertEqual(report["schemes"]["v3"]["min_sdk"], 24)
        self.assertEqual(report["schemes"]["v3"]["max_sdk"], 0x7FFFFFFF)
        self.assertFalse(report["rotation_capable"])
        self.assertFalse(report["in_place_upgrade_to_new_signer_possible"])

    def test_rotation_attributes_are_detected(self):
        attributes = (attribute(PROOF_OF_ROTATION_ATTR, b"lineage") +
                      attribute(ROTATION_MIN_SDK_ATTR, struct.pack("<i", 33)))
        data = apk([(V3_BLOCK_ID, scheme(attributes=attributes, v3=True)),
                    (V31_BLOCK_ID, scheme(attributes=attributes, v3=True))])
        report = inspect(data)
        self.assertTrue(report["v31_present"])
        self.assertTrue(report["schemes"]["v3"]["proof_of_rotation"])
        self.assertEqual(report["schemes"]["v3"]["rotation_min_sdk"], 33)
        self.assertTrue(report["in_place_upgrade_to_new_signer_possible"])


if __name__ == "__main__":
    unittest.main()
