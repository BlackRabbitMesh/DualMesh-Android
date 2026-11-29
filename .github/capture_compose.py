"""Verify the Compose launcher against the isolated, dual-radio HTTPS fixture."""
import os
from pathlib import Path
import sqlite3
import subprocess
import time

from capture_android import PACKAGE, adb, back, find, set_fixture_endpoint, shot, tap, tap_scrolling, verify_keyboard, verify_ssh


def launch():
    adb("shell", "am", "start", "-W", "-n", PACKAGE + "/.ComposeActivity")
    find("Chats")


def run():
    fixture = Path(os.environ["RUNNER_TEMP"]) / "dualmesh-pi-fixture"
    cert = fixture / "server.crt"
    fingerprint = subprocess.check_output(["openssl", "x509", "-subject_hash_old", "-noout", "-in", str(cert)], text=True).strip()
    target = f"/data/misc/user/0/cacerts-added/{fingerprint}.0"
    adb("install", "-r", "emulator-app/emulator.apk")
    adb("shell", "pm", "grant", PACKAGE, "android.permission.POST_NOTIFICATIONS")
    adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "1")
    adb("root")
    adb("wait-for-device")
    adb("push", str(cert), "/data/local/tmp/dualmesh-fixture.crt")
    adb("shell", "mkdir", "-p", "/data/misc/user/0/cacerts-added")
    adb("shell", "cp", "/data/local/tmp/dualmesh-fixture.crt", target)
    adb("shell", "chmod", "644", target)
    adb("shell", "restorecon", "-R", "/data/misc/user/0/cacerts-added")
    adb("reverse", "tcp:8443", "tcp:8443")
    set_fixture_endpoint(8443)
    launch()
    tap("Pair with the Pi to send")
    tap("Request pairing")
    approval = None
    for _ in range(25):
        with sqlite3.connect(fixture / "fixture.db") as db:
            approval = db.execute("SELECT id FROM paired_devices WHERE approved IS NULL").fetchone()
            if approval:
                db.execute("UPDATE paired_devices SET approved=? WHERE id=?", (int(time.time()), approval[0]))
                break
        time.sleep(1)
    if approval is None:
        raise AssertionError("The phone did not request pairing")
    find("Forget pairing on this phone")
    back()
    adb("shell", "am", "force-stop", PACKAGE)
    launch()
    tap("Both")
    find("Public")
    # Prove that the authenticated phone can queue a message on one selected network.
    tap("USA")
    tap("Public")
    find("Connected fixture message")
    tap("Message")
    adb("shell", "input", "text", "paired%sfixture%smessage")
    tap("Send message")
    sent = False
    for _ in range(20):
        with sqlite3.connect(fixture / "fixture.db") as db:
            rows = db.execute("SELECT radio FROM outbox WHERE body='paired fixture message'").fetchall()
        if rows:
            assert rows == [("USA",)], rows
            sent = True
            break
        time.sleep(1)
    assert sent, "The authenticated Compose composer did not queue its message"
    adb("shell", "am", "force-stop", PACKAGE)
    launch()
    tap("Both")
    for name, size, night in (("compact-light", "360x740", "no"), ("standard-dark", "412x880", "yes"),
                              ("wide-light", "720x1000", "no")):
        folder = Path("screenshots") / name
        folder.mkdir(parents=True, exist_ok=True)
        adb("shell", "wm", "density", "160")
        adb("shell", "wm", "size", size)
        adb("shell", "cmd", "uimode", "night", night)
        adb("shell", "am", "force-stop", PACKAGE)
        launch()
        find("Public")
        shot(folder, "chats")
        tap("Public")
        find("Connected fixture message")
        shot(folder, "conversation")
        if name == "standard-dark":
            tap("Message")
            verify_keyboard()
            find("Send message")
            shot(folder, "keyboard")
            back()
        back()
        tap("Nodes")
        find("TEST USA Repeater")
        shot(folder, "nodes")
        tap("My Nodes")
        find("TEST USA radio")
        shot(folder, "radios")
        if name == "wide-light":
            tap("LoRa radio")
            find("Choose preset")
            shot(folder, "radio-settings")
            back()
        tap("Map")
        find("Fit nodes")
        time.sleep(4)
        tap("Fit nodes")
        shot(folder, "native-map")
        tap("Settings")
        find("Pi connection")
        shot(folder, "settings")
        if name == "wide-light":
            tap_scrolling("Discovered channels")
            find("Search heard channels")
            tap("Philly")
            find("Listening candidates")
            shot(folder, "channel-discovery")
            back()
            tap_scrolling("GPS and notifications")
            find("Background messaging")
            find("Start GPS")
            shot(folder, "device-settings")
            back()
        tap("Live Traffic")
        find("Pause")
        shot(folder, "traffic-dashboard")
        tap_scrolling("USA · GRP_TXT", click=False)
        shot(folder, "traffic")
        back()
    adb("shell", "am", "force-stop", PACKAGE)
    adb("shell", "cmd", "uimode", "night", "yes")
    verify_ssh(launch)
    print("Verified one-time approval, retained pairing after force-stop, dual-network fixtures and Compose navigation.")


if __name__ == "__main__":
    run()
