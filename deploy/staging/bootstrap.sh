#!/bin/bash
# Prepares a fresh Ubuntu 24.04 VM (Oracle Cloud Ampere A1, arm64) for the staging server. Run it
# once, as the default user ubuntu, over SSH (docs/deploy-staging.md, step 5):
#
#   bash bootstrap.sh "ssh-ed25519 AAAA... ecr-staging-deploy" 203.0.113.10
#
# The first argument is the PUBLIC key of the key pair that GitHub uses to deploy (its private key
# becomes the secret STAGING_SSH_KEY). The second, optional, is the public IP address of the VM, for
# the line of STAGING_SSH_KNOWN_HOSTS that it prints at the end.
#
# It can run again at any time: every step first checks whether it is done. It:
#   - installs Docker Engine and the Compose plugin from Docker's own repository (key checked),
#   - creates the user deploy (member of the group docker, no password, this one key only),
#   - allows SSH with keys only, no root login, only the users ubuntu and deploy,
#   - opens TCP 80 and 443 in the firewall of the VM; everything else stays closed except SSH,
#   - bans addresses that keep failing at SSH (fail2ban),
#   - installs security updates every day by itself (unattended-upgrades),
#   - creates /srv/ecr, where the deploy workflow puts the compose file and the settings,
#   - prints the host key, for STAGING_SSH_KNOWN_HOSTS.
set -euo pipefail

if [[ $EUID -ne 0 ]]; then
  exec sudo --preserve-env=DEBIAN_FRONTEND bash "$0" "$@"
fi

export DEBIAN_FRONTEND=noninteractive

step() { printf '\n== %s\n' "$1"; }
fail() {
  printf 'bootstrap.sh: %s\n' "$1" >&2
  exit 1
}

deploy_key="${1:-}"
public_ip="${2:-}"
[[ -n $deploy_key ]] || fail 'give the public SSH key for the user deploy as the first argument (see the top of this file).'
[[ -z $public_ip || $public_ip =~ ^[0-9]{1,3}(\.[0-9]{1,3}){3}$ ]] || fail 'the second argument must be the public IPv4 address of the VM.'

# shellcheck source=/dev/null
. /etc/os-release
[[ ${ID:-} == ubuntu && ${VERSION_ID:-} == 24.04 ]] || fail "this script is for Ubuntu 24.04, not ${PRETTY_NAME:-this system}."

# --- The key of deploy: one line, a modern type, not the key of root --------------------------------
[[ $deploy_key =~ ^(ssh-ed25519|ecdsa-sha2-nistp(256|384|521)|sk-ssh-ed25519@openssh\.com|sk-ecdsa-sha2-nistp256@openssh\.com|ssh-rsa)\ [A-Za-z0-9+/=]+(\ [[:print:]]*)?$ ]] \
  || fail 'the first argument must be one public key line, such as "ssh-ed25519 AAAA... comment", without options.'
key_file="$(mktemp)"
trap 'rm -f "$key_file"' EXIT
printf '%s\n' "$deploy_key" > "$key_file"
key_info="$(ssh-keygen -l -f "$key_file" 2> /dev/null)" || fail 'the first argument is not an SSH public key (the contents of the .pub file).'
key_bits="$(awk '{print $1}' <<< "$key_info")"
key_type="$(awk '{print $NF}' <<< "$key_info")"
case "$key_type" in
  "(ED25519)" | "(ECDSA)" | "(ED25519-SK)" | "(ECDSA-SK)") ;;
  "(RSA)") ((key_bits >= 3072)) || fail 'an RSA key must have at least 3072 bits; an ed25519 key is better.' ;;
  *) fail "keys of the type $key_type are not accepted; use ssh-keygen -t ed25519." ;;
esac

apt_get() { apt-get -o DPkg::Lock::Timeout=300 -y -q "$@"; }

step 'Packages of Ubuntu'
apt_get update
apt_get install ca-certificates curl gnupg fail2ban python3-systemd unattended-upgrades

# --- Firewall of the VM ---------------------------------------------------------------------------
# Oracle's Ubuntu images use iptables rules in /etc/iptables/rules.v4 that allow only SSH, and Oracle
# warns not to use UFW on them (it can stop the VM from booting). There, 80 and 443 are added right
# after the rule for SSH, in the file and in the running rules (without a reload, which would also
# remove the rules of Docker); the REJECT at the end keeps closing everything else. On another
# Ubuntu without that file, UFW does the same. The ports must also be open in the security list of
# the VCN (docs/deploy-staging.md).
step 'Firewall: SSH, HTTP and HTTPS only'
web_rule=(-p tcp -m state --state NEW -m multiport --dports "80,443" -j ACCEPT)
if [[ -f /etc/iptables/rules.v4 ]]; then
  if ! grep -q -- '--dports 80,443 -j ACCEPT' /etc/iptables/rules.v4; then
    grep -q -- '-A INPUT .*--dport 22 -j ACCEPT' /etc/iptables/rules.v4 \
      || fail '/etc/iptables/rules.v4 has no rule for SSH to put the web ports after; open 80 and 443 by hand.'
    cp -a /etc/iptables/rules.v4 "/etc/iptables/rules.v4.before-ecr.$(date +%Y%m%d%H%M%S)"
    sed -i '0,/-A INPUT .*--dport 22 -j ACCEPT/s//&\n-A INPUT -p tcp -m state --state NEW -m multiport --dports 80,443 -j ACCEPT/' \
      /etc/iptables/rules.v4
  fi
  # The running rules too, without reloading the file.
  if ! iptables -C INPUT "${web_rule[@]}" 2> /dev/null; then
    ssh_line="$(iptables -L INPUT --line-numbers -n | awk '/dpt:22( |$)/ {print $1; exit}')"
    [[ -n $ssh_line ]] || fail 'the running firewall has no rule for SSH; open 80 and 443 by hand.'
    iptables -I INPUT "$((ssh_line + 1))" "${web_rule[@]}"
  fi
else
  apt_get install ufw
  ufw default deny incoming > /dev/null
  ufw default allow outgoing > /dev/null
  ufw limit 22/tcp > /dev/null
  ufw allow 80/tcp > /dev/null
  ufw allow 443/tcp > /dev/null
  ufw --force enable > /dev/null
fi
printf 'Open: 22, 80 and 443 (TCP). Of the containers, only Caddy publishes ports (80 and 443).\n'

# --- Docker ---------------------------------------------------------------------------------------
# From Docker's repository, as https://docs.docker.com/engine/install/ubuntu/ describes, with the
# fingerprint of Docker's signing key checked before anything is installed from it.
step 'Docker Engine and Docker Compose'
docker_fingerprint=9DC858229FC7DD38854AE2D88D81803C0EBFCD88
install -m 0755 -d /etc/apt/keyrings
if [[ ! -s /etc/apt/keyrings/docker.asc ]]; then
  curl -fsSL --proto '=https' --tlsv1.2 https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc.new
  grep -q "^fpr:::::::::${docker_fingerprint}:" <<< "$(gpg --show-keys --with-colons /etc/apt/keyrings/docker.asc.new)" \
    || fail "Docker's signing key does not have the expected fingerprint. Stopped; nothing was installed from it."
  mv /etc/apt/keyrings/docker.asc.new /etc/apt/keyrings/docker.asc
  chmod a+r /etc/apt/keyrings/docker.asc
fi
cat > /etc/apt/sources.list.d/docker.sources << SOURCES
Types: deb
URIs: https://download.docker.com/linux/ubuntu
Suites: ${UBUNTU_CODENAME:-$VERSION_CODENAME}
Components: stable
Architectures: $(dpkg --print-architecture)
Signed-By: /etc/apt/keyrings/docker.asc
SOURCES
apt_get update
apt_get install docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin

# Log rotation for every container, containers that keep running while Docker is updated, and no
# process in a container that can gain privileges. Left alone if someone has changed it.
if [[ ! -f /etc/docker/daemon.json ]]; then
  cat > /etc/docker/daemon.json << 'DAEMON'
{
  "log-driver": "json-file",
  "log-opts": { "max-size": "10m", "max-file": "5" },
  "live-restore": true,
  "no-new-privileges": true
}
DAEMON
  systemctl restart docker
elif ! grep -q '"no-new-privileges": true' /etc/docker/daemon.json; then
  printf 'Note: /etc/docker/daemon.json exists and was not changed.\n'
fi
systemctl enable --now docker > /dev/null
docker --version
docker compose version

# --- The user deploy ------------------------------------------------------------------------------
# Only the deploy workflow logs in as deploy, with its own key. Membership of the group docker is as
# powerful as root on this VM: keep STAGING_SSH_KEY only in GitHub. "restrict" switches off port
# forwarding, agent forwarding and terminals for this key; commands and scp still work.
step 'The user deploy'
if ! id deploy > /dev/null 2>&1; then
  useradd --create-home --shell /bin/bash deploy
fi
passwd --lock deploy > /dev/null
usermod --append --groups docker deploy
install -d -m 0700 -o deploy -g deploy /home/deploy/.ssh
printf 'restrict %s\n' "$deploy_key" > /home/deploy/.ssh/authorized_keys
chown deploy:deploy /home/deploy/.ssh/authorized_keys
chmod 0600 /home/deploy/.ssh/authorized_keys
printf 'deploy: %s\n' "$key_info"

step '/srv/ecr'
install -d -m 0750 -o deploy -g deploy /srv/ecr

# --- SSH ------------------------------------------------------------------------------------------
# Before 50-cloud-init.conf, because the first value that sshd reads wins. Checked with sshd -t
# before it is used, so a mistake cannot lock you out; your current session stays open anyway.
step 'SSH: keys only, no root, only ubuntu and deploy'
id ubuntu > /dev/null 2>&1 || fail 'there is no user ubuntu; change AllowUsers in this script first.'
[[ -s /home/ubuntu/.ssh/authorized_keys ]] || fail 'ubuntu has no SSH key; passwords are about to be switched off.'
cat > /etc/ssh/sshd_config.d/00-ecr-hardening.conf << 'SSHD'
# Written by deploy/staging/bootstrap.sh.
PasswordAuthentication no
KbdInteractiveAuthentication no
PermitRootLogin no
PubkeyAuthentication yes
AuthenticationMethods publickey
AllowUsers ubuntu deploy
LoginGraceTime 30
X11Forwarding no
AllowAgentForwarding no
AllowTcpForwarding no
SSHD
chmod 0644 /etc/ssh/sshd_config.d/00-ecr-hardening.conf
sshd -t || fail 'the SSH settings are not valid; remove /etc/ssh/sshd_config.d/00-ecr-hardening.conf.'
systemctl reload-or-restart ssh

step 'fail2ban for SSH'
cat > /etc/fail2ban/jail.d/ecr-sshd.local << 'JAIL'
# Written by deploy/staging/bootstrap.sh: an address with 5 failed logins in 10 minutes waits 1 hour.
[sshd]
enabled = true
backend = systemd
maxretry = 5
findtime = 10m
bantime = 1h
JAIL
systemctl enable fail2ban > /dev/null
systemctl restart fail2ban

step 'Security updates every day'
cat > /etc/apt/apt.conf.d/20auto-upgrades << 'APT'
APT::Periodic::Update-Package-Lists "1";
APT::Periodic::Unattended-Upgrade "1";
APT
systemctl enable --now unattended-upgrades > /dev/null
printf 'Ubuntu security updates install by themselves. A kernel update needs a reboot: sudo reboot.\n'

# --- For STAGING_SSH_KNOWN_HOSTS ------------------------------------------------------------------
step 'The host key of this VM'
host_key="$(awk '{print $1, $2}' /etc/ssh/ssh_host_ed25519_key.pub)"
ssh-keygen -l -f /etc/ssh/ssh_host_ed25519_key.pub
printf '\nPut this line in the secret STAGING_SSH_KNOWN_HOSTS (GitHub -> Settings -> Environments -> staging):\n\n'
printf '%s %s\n\n' "${public_ip:-<public IP of the VM>}" "$host_key"
printf 'Done. Next: docs/deploy-staging.md, step 6.\n'
