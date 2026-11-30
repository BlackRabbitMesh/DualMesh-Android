"""Selector regressions distilled from the physical Samsung hierarchy."""
from contextlib import redirect_stdout
import io
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

from android_comparison import (connection_warnings, content_signature, control, hierarchy,
                                labels, launch_command, main, navigation)

PACKAGE = "com.dualmesh.hub.test"


class UnavailableDevice:
    def __init__(self, serial=None):
        self.serial = serial

    def adb(self, *args):
        return b""

    def replay(self, package, path):
        raise RuntimeError("unavailable")

    def snapshot(self, package):
        raise RuntimeError("unavailable")


def screen(body):
    return hierarchy(f"<hierarchy>{body}</hierarchy>".encode(), PACKAGE)


def node(inner="", *, text="", desc="", clickable=False, selected=False, checkable=False, box="[0,0][200,100]"):
    return (f'<node package="{PACKAGE}" text="{text}" content-desc="{desc}" bounds="{box}" '
            f'clickable="{str(clickable).lower()}" selected="{str(selected).lower()}" '
            f'checkable="{str(checkable).lower()}" enabled="true">{inner}</node>')


def footer(radio):
    return "".join(node(node(node(text=name, box=f"[{i*100},900][{i*100+90},930]")),
                        clickable=i != 0, selected=i == 0, box=f"[{i*100},880][{i*100+95},950]")
                   for i, name in enumerate(("Chats", "Nodes", "Map", radio, "Settings")))


class CaptureTest(unittest.TestCase):
    def test_footer_resolves_nonclickable_labels_through_grandparents(self):
        for radio in ("My node", "My Nodes", "Radios"):
            nodes = screen(node(text="Chats", clickable=True) + footer(radio))
            self.assertEqual(len(navigation(nodes)), 5)
            self.assertEqual(labels(control(nodes, "My Nodes")), [radio])
            self.assertEqual(control(nodes, "Chats")["bounds"], "[0,900][90,930]")

    def test_footer_cannot_prove_changed_screen(self):
        self.assertEqual(content_signature(screen(node(text="Search conversations") + footer("Radios"))),
                         content_signature(screen(node(text="Search conversations") + footer("My Nodes"))))

    def test_discovers_contact_from_row_without_tapping_favorite(self):
        rows = node(node(text="Philly"), clickable=True) + node(
            node(desc="Toggle favorite for Local Repeater", clickable=True) + node(text="Local Repeater")
            + node(text="USA · Direct · 12.5 dB"), clickable=True)
        self.assertEqual(labels(control(screen(rows), "@node")), ["Local Repeater"])

    def test_discovers_conversation_and_channel_without_fixture_names(self):
        self.assertEqual(labels(control(screen(node(node(text="Fred") + node(text="Philly"), clickable=True)),
                                        "@conversation")), ["Fred"])
        self.assertEqual(labels(control(screen(node(node(text="#community") + node(text="Slot 2"), clickable=True)),
                                        "@channel")), ["#community"])

    def test_checkable_row_is_never_selected(self):
        self.assertIsNone(control(screen(node(node(text="Notifications"), clickable=True, checkable=True)), "Notifications"))

    def test_reports_network_failures(self):
        message = "failed to connect to Pi after 5000ms"
        self.assertEqual(connection_warnings(screen(node(text=message))), [message])

    def test_reports_retained_readings_from_the_repair_branch(self):
        stale = screen(node(text="Pi connection unavailable") +
                       node(text="Showing the last reported radio readings") +
                       node(text="Status unavailable"))
        self.assertEqual(connection_warnings(stale), [
            "Pi connection unavailable", "Showing the last reported radio readings", "Status unavailable"])

    def test_connected_status_is_not_a_failure(self):
        self.assertEqual(connection_warnings(screen(node(text="Connected to Pi") +
                                                    node(text="Paired to https://10.109.146.5:8080"))), [])

    def test_shipped_hub_launcher_is_started_by_component(self):
        self.assertEqual(launch_command(PACKAGE),
                         ["shell", "am", "start", "-n", PACKAGE + "/com.dualmesh.hub.ComposeActivity"])

    def test_reference_package_uses_its_manifest_launcher_component(self):
        self.assertEqual(launch_command("app.kiekr"),
                         ["shell", "am", "start", "-n", "app.kiekr/app.kiekr.MainActivity"])

    def test_required_capture_fails_when_screen_is_unavailable(self):
        argv = ["android_comparison.py", "--app", "dualmesh", "--run-label", "emulator-fixture",
                "--only", "chats", "--output", "/unused", "--require", "chats"]
        with tempfile.TemporaryDirectory() as folder:
            argv[argv.index("/unused")] = folder
            with patch.object(sys, "argv", argv), patch("android_comparison.Device", UnavailableDevice):
                with redirect_stdout(io.StringIO()):
                    self.assertEqual(main(), 1)

    def test_manifest_pins_reference_bytes(self):
        manifest = json.loads((Path(__file__).parent / "comparison_manifest.json").read_text(encoding="utf8"))
        self.assertRegex(manifest["kiekr_sha256"], r"^[0-9a-f]{64}$")
        self.assertTrue(manifest["baseline_test_release"].startswith("dualmesh-hub-"))
        self.assertTrue(manifest["development_baseline_test_release"].startswith("dualmesh-hub-"))
        self.assertTrue(manifest["production_release"].startswith("dualmesh-hub-"))
        self.assertRegex(manifest["expected_test_signer_digest"], r"^[0-9a-f]{64}$")
        self.assertIsInstance(manifest["test_signer_bootstrap"], bool)


if __name__ == "__main__":
    unittest.main()
