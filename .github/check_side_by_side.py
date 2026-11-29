"""Verify both installed packages and independently approve the test device."""
import os
from pathlib import Path
import sqlite3
import subprocess
import time

from capture_android import adb, find, tap

PRODUCTION = "com.dualmesh.hub"
TEST = PRODUCTION + ".test"


def run():
    folder = Path(os.environ["RUNNER_TEMP"]) / "dualmesh-pi-fixture"
    cert = folder / "server.crt"
    hashed = subprocess.check_output(["openssl", "x509", "-subject_hash_old", "-noout", "-in", str(cert)], text=True).strip()
    target = f"/data/misc/user/0/cacerts-added/{hashed}.0"
    adb("install", "dist/production.apk")
    adb("install", "dist/DualMesh-HUB-TEST.apk")
    for package in (PRODUCTION, TEST):
        path = adb("shell", "pm", "path", package, output=subprocess.PIPE).stdout
        assert path.startswith(b"package:"), (package, path)
        output = adb("shell", "dumpsys", "package", package, output=subprocess.PIPE).stdout.decode()
        assert f"{package}.updates" in output, package
    adb("root")
    adb("wait-for-device")
    adb("push", str(cert), "/data/local/tmp/dualmesh-fixture.crt")
    adb("shell", "mkdir", "-p", "/data/misc/user/0/cacerts-added")
    adb("shell", "cp", "/data/local/tmp/dualmesh-fixture.crt", target)
    adb("shell", "chmod", "644", target)
    adb("shell", "restorecon", "-R", "/data/misc/user/0/cacerts-added")
    adb("reverse", "tcp:8443", "tcp:8443")
    adb("shell", "pm", "grant", TEST, "android.permission.POST_NOTIFICATIONS")
    # Use the emulator's root shell to seed its test endpoint without making the published APK debuggable.
    prefs = f"/data/user/0/{TEST}/shared_prefs"
    adb("shell", "mkdir", "-p", prefs)
    subprocess.run(["adb", "shell", "-T", f"cat > {prefs}/hub.xml"],
                   input=b'<map><string name="url">https://127.0.0.1:8443</string></map>',
                   check=True, timeout=15)
    adb("shell", f"chown -R $(stat -c %u:%g /data/user/0/{TEST}) {prefs} && restorecon -R {prefs}")
    adb("shell", "am", "start", "-W", "-n", f"{TEST}/{PRODUCTION}.ComposeActivity")
    tap("Pair with the Pi to send")
    tap("Request pairing")
    for _ in range(30):
        with sqlite3.connect(folder / "fixture.db") as db:
            if db.execute("UPDATE paired_devices SET approved=? WHERE approved IS NULL", (int(time.time()),)).rowcount:
                break
        time.sleep(1)
    else:
        raise AssertionError("The test APK did not request its own pairing.")
    find("Forget pairing on this phone")
    adb("shell", "am", "force-stop", TEST)
    adb("shell", "am", "start", "-W", "-n", f"{TEST}/{PRODUCTION}.ComposeActivity")
    find("Chats")
    # Force the independently paired app through authenticated sync, then verify the production app remains installed.
    find("Public")
    assert adb("shell", "pm", "path", PRODUCTION, output=subprocess.PIPE).stdout.startswith(b"package:")
    print("Both APKs coexist with separate provider authorities. The test APK paired with the HTTPS Pi fixture.")


if __name__ == "__main__":
    run()
