"""Capture Build 7 screens on an Android emulator in both themes."""
from pathlib import Path
import os
import re
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGE = os.environ.get("DUALMESH_ANDROID_PACKAGE", "com.dualmesh.hub")


def adb(*args, output=None):
    return subprocess.run(["adb", *args], check=True, stdout=output, timeout=55)


def find(label, click=False, attempts=8):
    for _ in range(attempts):
        try:
            adb("shell","rm","-f","/sdcard/dualmesh-window.xml",output=subprocess.DEVNULL)
            adb("shell","uiautomator","dump","/sdcard/dualmesh-window.xml",output=subprocess.DEVNULL)
            result=adb("shell","cat","/sdcard/dualmesh-window.xml",output=subprocess.PIPE)
            tree=ET.fromstring(result.stdout)
        except (subprocess.CalledProcessError,subprocess.TimeoutExpired,ET.ParseError):
            time.sleep(1)
            continue
        match = label.casefold()
        candidates = []
        for node in tree.iter("node"):
            desc, text = node.get("content-desc", "").casefold(), node.get("text", "").casefold()
            starts = any(value.startswith(match + delimiter) for value in (desc, text) for delimiter in (", ", "\n"))
            if desc != match and text != match and not starts:
                continue
            left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds", "")))
            if right <= left or bottom <= top:
                continue
            priority = 0 if desc == match else 1 if desc.startswith(match + ", ") else 2
            candidates.append((priority, left, top, right, bottom))
        if candidates:
            _, left, top, right, bottom = min(candidates, key=lambda candidate: candidate[0])
            if click:
                adb("shell", "input", "tap", str((left+right)//2), str((top+bottom)//2))
                time.sleep(.65)
            return
        time.sleep(.7)
    adb("logcat","-d","-s","AndroidRuntime:E","DualMesh:E",output=None)
    raise RuntimeError(f"Missing visible control: {label}")


def tap(label):
    return find(label,click=True)


def shot(folder, name):
    with (folder / (name + ".png")).open("wb") as output:
        adb("exec-out", "screencap", "-p", output=output)


def back():
    adb("shell","input","keyevent","4")
    time.sleep(.65)


def launch_main():
    for attempt in range(2):
        adb("shell","input","keyevent","224")
        adb("shell","wm","dismiss-keyguard")
        adb("shell","am","force-stop",PACKAGE)
        adb("shell","am","start","-W","-n",PACKAGE+"/.MainActivity")
        try:
            find("My Nodes", attempts=6)
            return
        except RuntimeError:
            if attempt==0:
                continue
            folder=Path("screenshots")/"diagnostics"
            folder.mkdir(parents=True,exist_ok=True)
            shot(folder,"main-activity")
            adb("shell","dumpsys","window","displays")
            raise


def capture(name, size):
    folder=Path("screenshots") / name
    folder.mkdir(parents=True,exist_ok=True)
    adb("shell","wm","density","160")
    adb("shell","wm","size",size)
    launch_main()
    tap("My Nodes")
    find("Frequency")
    shot(folder,"01-home")
    tap("Reception · open packet monitor")
    shot(folder,"10-packet-monitor")
    back()
    tap("Chats")
    shot(folder,"02-chats")
    tap("USA direct reception")
    find("USA · Direct Reception")
    shot(folder,"14-direct-reception")
    back()
    tap("Public")
    shot(folder,"03-conversation")
    back()
    tap("Nodes")
    shot(folder,"04-nodes")
    tap("Map")
    shot(folder,"05-map")
    tap("Settings")
    shot(folder,"06-more")
    tap_scrolling("Bots")
    find("Could not load rules")
    shot(folder,"07-bots")
    back()
    tap_scrolling("Radio configuration")
    shot(folder,"08-radio-configuration")
    back()
    find("Pi credentials")
    shot(folder,"09-settings")
    tap_scrolling("Pi terminal")
    find("SSH command")
    shot(folder,"15-pi-terminal")
    back()
    tap_scrolling("MeshMapper coverage")
    find("Load USA coverage")
    find("Load Philly coverage")
    shot(folder,"12-meshmapper-coverage")
    back()


def tap_scrolling(label, click=True):
    geometry=adb("shell","wm","size",output=subprocess.PIPE).stdout.decode()
    width,height=map(int,re.findall(r"(\d+)x(\d+)",geometry)[-1])
    for attempt in range(4):
        try:
            find(label,click=click,attempts=2)
            return
        except RuntimeError:
            if attempt==3:
                raise
            adb("shell","input","swipe",str(width//2),str(int(height*.77)),str(width//2),str(int(height*.34)),"400")


def verify_ssh(launch=launch_main):
    fixture=Path(os.environ["RUNNER_TEMP"])/"dualmesh-sshd"
    fingerprint=(fixture/"fingerprint").read_text().strip()
    adb("reverse","tcp:2222","tcp:2222")
    adb("shell","wm","size","400x820")
    launch()
    tap("Settings")
    tap_scrolling("Pi terminal")
    tap("New SSH connection")
    tap("22")
    adb("shell","input","keyevent","123","67","67")
    adb("shell","input","text","2222")
    tap("pi")
    adb("shell","input","keyevent","123","67","67")
    adb("shell","input","text","dualmeshfixture")
    tap("Password or private-key passphrase")
    adb("shell","input","text","fixturepass")
    for attempt in range(3):
        try:
            ime=adb("shell","dumpsys","input_method",output=subprocess.PIPE).stdout
            break
        except subprocess.CalledProcessError:
            if attempt==2:
                raise
            adb("wait-for-device")
            time.sleep(1)
    if b"mInputShown=true" in ime or b"mIsInputViewShown=true" in ime:
        back()
    tap("Connect")
    try:
        find("Verify SSH host key")
        tree=ET.fromstring(adb("shell","cat","/sdcard/dualmesh-window.xml",output=subprocess.PIPE).stdout)
        if not any(fingerprint in node.get("text","") for node in tree.iter("node")):
            raise RuntimeError("Presented SSH fingerprint differs from the known OpenSSH fixture key")
        shot(Path("screenshots")/"standard-dark","13-ssh-host-verification")
        tap("Fingerprint verified")
        find("dualmeshfixture@127.0.0.1:2222")
        tap("SSH command")
        adb("shell","input","text","echo%sdualmesh-execution-check")
        tap("Run")
        find("dualmesh-execution-check", attempts=5)
    except RuntimeError:
        shot(Path("screenshots")/"standard-dark","11-ssh-failure")
        ui=adb("shell","cat","/sdcard/dualmesh-window.xml",output=subprocess.PIPE)
        tree=ET.fromstring(ui.stdout)
        for node in tree.iter("node"):
            label=node.get("text","")
            if label.startswith(("Disconnected","Connecting","SSH","Pi terminal","dualmeshfixture")):
                print(label)
        subprocess.run(["sudo","cat",str(fixture/"sshd.log")],check=False)
        raise
    shot(Path("screenshots")/"standard-dark","11-ssh-fixture")
    adb("reverse","--remove","tcp:2222")
    print("Verified Android JSch authentication, verified host fingerprint, shell command execution and xterm PTY output.")


def set_fixture_endpoint(port):
    adb("shell","am","force-stop",PACKAGE)
    adb("shell","run-as",PACKAGE,"mkdir","-p","shared_prefs")
    prefs=(f'<?xml version="1.0" encoding="utf-8"?><map><string name="url">'
           f'https://127.0.0.1:{port}</string></map>').encode()
    subprocess.run(["adb","shell","-T","run-as "+PACKAGE+" sh -c 'cat > shared_prefs/hub.xml'"],
                   input=prefs,check=True,timeout=15)


def verify_keyboard():
    for attempt in range(5):
        try:
            state = adb("shell", "dumpsys", "input_method", output=subprocess.PIPE).stdout
            if b"mInputShown=true" in state or b"mIsInputViewShown=true" in state:
                return
        except subprocess.CalledProcessError:
            adb("wait-for-device")
        time.sleep(.5)
    raise RuntimeError("Android did not display the message composer keyboard")


def capture_connected():
    fixture=Path(os.environ["RUNNER_TEMP"])/"dualmesh-pi-fixture"
    cert=fixture/"server.crt"
    fingerprint=subprocess.check_output(["openssl","x509","-subject_hash_old","-noout","-in",str(cert)],text=True).strip()
    # Trust this ephemeral CA exclusively in the disposable emulator's user store.
    adb("root")
    adb("wait-for-device")
    adb("push",str(cert),"/data/local/tmp/dualmesh-fixture.crt")
    target=f"/data/misc/user/0/cacerts-added/{fingerprint}.0"
    adb("shell","mkdir","-p","/data/misc/user/0/cacerts-added")
    adb("shell","cp","/data/local/tmp/dualmesh-fixture.crt",target)
    adb("shell","chmod","644",target)
    adb("shell","restorecon","-R","/data/misc/user/0/cacerts-added")
    adb("reverse","tcp:8443","tcp:8443")
    set_fixture_endpoint(8443)
    try:
        for theme,night in (("light","no"),("dark","yes")):
            folder=Path("screenshots")/("connected-test-"+theme)
            folder.mkdir(parents=True,exist_ok=True)
            adb("shell","cmd","uimode","night",night)
            adb("shell","wm","size","400x820")
            launch_main()
            tap("My Nodes")
            find("TEST USA radio")
            shot(folder,"my-nodes-usa")
            tap("Philly")
            find("TEST Philly radio")
            shot(folder,"my-nodes-philly")
            tap("USA")
            tap("Reception · open packet monitor")
            tap_scrolling("USA · GRP_TXT",click=False)
            shot(folder,"live-traffic")
            tap("USA · GRP_TXT")
            tap_scrolling("Public · TEST: Synthetic reception",click=False)
            shot(folder,"packet-details")
            back()
            back()
            tap("Chats")
            tap("USA direct reception")
            find("TEST USA Second Hop")
            shot(folder,"direct-reception")
            back()
            tap("Nodes")
            find("TEST USA Repeater")
            shot(folder,"nodes")
            tap_scrolling("TEST USA Room")
            find("Copy public key")
            shot(folder,"room-server")
            back()
            tap_scrolling("TEST USA Sensor")
            find("Copy public key")
            shot(folder,"sensor")
            back()
            tap_scrolling("TEST USA Repeater")
            find("Copy public key")
            shot(folder,"contact-details")
            tap("Repeater administration")
            find("Verify repeater login")
            shot(folder,"repeater-network")
            tap("State")
            find("Status and round-trip time")
            shot(folder,"repeater-state")
            tap("Console")
            find("Run")
            shot(folder,"repeater-console")
            tap("Radio")
            tap_scrolling("Enter radio settings")
            find("Review settings")
            shot(folder,"repeater-radio-editor")
            back()
            back()
            back()
            tap("Chats")
            shot(folder,"chats")
            tap("Public")
            find("Connected fixture message")
            shot(folder,"conversation")
            tap("Message composer")
            verify_keyboard()
            find("Send message")
            shot(folder,"conversation-keyboard")
            back()
            tap("Back")
            tap("Map")
            find("Center phone GPS")
            time.sleep(2)
            tap("Fit all markers")
            time.sleep(1)
            shot(folder,"map")
            tap("Settings")
            shot(folder,"settings")
            tap_scrolling("Appearance")
            find("System")
            shot(folder,"settings-appearance")
            back()
            tap_scrolling("Notifications")
            find("Background messaging")
            shot(folder,"settings-notifications")
            back()
            tap_scrolling("Bots")
            find("!fixture")
            shot(folder,"bots")
            tap("!fixture")
            find("Preview")
            shot(folder,"bot-editor")
            back()
            back()
            tap_scrolling("Radio configuration")
            tap("Channel management")
            find("#fixture")
            shot(folder,"channels")
            tap("#fixture")
            find("Review channel")
            shot(folder,"channel-editor")
            back()
            back()
            tap("Radio information")
            find("Configure radio")
            tap("Configure radio")
            find("Review settings")
            shot(folder,"radio-editor")
            back()
            back()
    finally:
        adb("shell","rm","-f",target,"/data/local/tmp/dualmesh-fixture.crt")
        adb("reverse","--remove","tcp:8443")
        set_fixture_endpoint(1)


if __name__ == "__main__":
    adb("install","-r","emulator-app/emulator.apk")
    adb("shell","settings","put","secure","show_ime_with_hard_keyboard","1")
    adb("shell","pm","grant",PACKAGE,"android.permission.POST_NOTIFICATIONS")
    set_fixture_endpoint(1)
    (Path("screenshots")/"standard-dark").mkdir(parents=True,exist_ok=True)
    adb("shell","cmd","uimode","night","yes")
    verify_ssh()
    capture_connected()
    adb("shell","cmd","uimode","night","no")
    capture("compact-light","320x640")
    capture("standard-light","400x820")
    adb("shell","cmd","uimode","night","yes")
    capture("standard-dark","400x820")
    capture("wide-dark","720x960")
    Path("screenshots/README.txt").write_text(
        "Actual Android API 35 emulator captures. No physical Pi/radios were attached.\n"
        "Standard captures use an offline Pi. Connected-test captures use synthetic, visibly TEST-labeled data from local HTTPS Pi API endpoints.\n"
        "The terminal capture connects to a local ephemeral OpenSSH fixture, not to the physical Pi.\n")
