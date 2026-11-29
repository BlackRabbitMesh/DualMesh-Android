"""Local, ephemeral SSH server for the Android emulator smoke test."""
import base64
import hashlib
import socket
import subprocess
import threading

import paramiko


class Interaction(paramiko.ServerInterface):
    def __init__(self):
        self.pty=False
        self.ready=threading.Event()

    def get_allowed_auths(self,username):
        return "password"

    def check_auth_password(self,username,password):
        return paramiko.AUTH_SUCCESSFUL if username=="pi" and password=="fixturepass" else paramiko.AUTH_FAILED

    def check_channel_request(self,kind,chanid):
        return paramiko.OPEN_SUCCEEDED if kind=="session" else paramiko.OPEN_FAILED_ADMINISTRATIVELY_PROHIBITED

    def check_channel_pty_request(self,channel,term,width,height,pixelwidth,pixelheight,modes):
        self.pty=term in (b"xterm-256color","xterm-256color") and width>0 and height>0
        return self.pty

    def check_channel_shell_request(self,channel):
        self.ready.set()
        return self.pty


class Fixture:
    def __init__(self):
        self.key=paramiko.RSAKey.generate(2048)
        self.server=socket.socket()
        self.server.setsockopt(socket.SOL_SOCKET,socket.SO_REUSEADDR,1)
        self.server.bind(("127.0.0.1",2222))
        self.server.listen(1)
        self.shell=threading.Event()
        self.output=threading.Event()
        self.send_enter=threading.Event()
        threading.Thread(target=self.run,daemon=True).start()

    @property
    def fingerprint(self):
        digest=base64.b64encode(hashlib.sha256(self.key.asbytes()).digest()).decode().rstrip("=")
        return "SHA256:"+digest

    def run(self):
        with self.server:
            client,_=self.server.accept()
            with paramiko.Transport(client) as ssh:
                ssh.add_server_key(self.key)
                events=Interaction()
                ssh.start_server(server=events)
                channel=ssh.accept(20)
                if channel is None or not events.ready.wait(15) or not events.pty:
                    return
                self.shell.set()
                with channel:
                    channel.send(b"\x1b[32mDualMesh SSH fixture\x1b[0m\r\nPTY and ANSI are active.\r\npi@fixture:~$ ")
                    self.output.set()
                    channel.settimeout(15)
                    try:
                        line=bytearray()
                        while True:
                            data=channel.recv(1024)
                            if not data:
                                break
                            line.extend(data)
                            if len(line)>128:
                                break
                            if b"\r" in line:
                                command=line.partition(b"\r")[0]
                                if command!=b"echo dualmesh-execution-check":
                                    channel.send(b"\r\nUnexpected fixture command\r\n")
                                    break
                                result=subprocess.run(["/bin/sh","-c","echo dualmesh-execution-check"],
                                                      check=True,capture_output=True,timeout=5)
                                channel.send(b"\r\n"+result.stdout.replace(b"\n",b"\r\n")+b"pi@fixture:~$ ")
                                self.send_enter.set()
                                break
                    except OSError:
                        pass
                    threading.Event().wait(15)
