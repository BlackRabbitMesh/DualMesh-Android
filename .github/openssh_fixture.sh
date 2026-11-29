#!/bin/bash
set -euo pipefail
fixture="$RUNNER_TEMP/dualmesh-sshd"
mkdir -p "$fixture"
ssh-keygen -q -t rsa -b 3072 -N '' -f "$fixture/host"
sudo install -d -m 0755 /run/sshd
sudo useradd -m -s /bin/bash dualmeshfixture
printf '%s\n' dualmeshfixture:fixturepass | sudo chpasswd
sudo /usr/sbin/sshd -f /dev/null -h "$fixture/host" -E "$fixture/sshd.log" \
  -o Port=2222 -o ListenAddress=127.0.0.1 -o PasswordAuthentication=yes \
  -o PermitRootLogin=no -o AllowUsers=dualmeshfixture -o PidFile="$fixture/sshd.pid"
ssh-keygen -lf "$fixture/host.pub" | awk '{print $2}' > "$fixture/fingerprint"
