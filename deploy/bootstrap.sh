#!/bin/bash
# Prepares a fresh Ubuntu 24.04 server from any provider: Docker, swap, small
# logs, automatic security updates and the login keys. Safe to run again.
set -euo pipefail
cd "$(dirname "$0")/.."
export DEBIAN_FRONTEND=noninteractive

apt-get update
apt-get install -y docker.io docker-compose-v2 git curl openssl cron unattended-upgrades

# Without a limit, container logs fill the disk.
if [ ! -f /etc/docker/daemon.json ]; then
  cat > /etc/docker/daemon.json <<'JSON'
{
  "log-driver": "json-file",
  "log-opts": { "max-size": "10m", "max-file": "3" }
}
JSON
  systemctl restart docker
fi
systemctl enable docker

# Swap turns a short memory peak into a slow moment instead of a crash.
if [ ! -f /swapfile ]; then
  fallocate -l 2G /swapfile
  chmod 600 /swapfile
  mkswap /swapfile
  echo '/swapfile none swap sw 0 0' >> /etc/fstab
  echo 'vm.swappiness=10' > /etc/sysctl.d/90-swap.conf
  sysctl -p /etc/sysctl.d/90-swap.conf
fi
swapon -a

# The login keys are made here and never leave the server. A new server gets
# new keys, which only means that everyone signs in again.
if [ ! -f jwt-private.pem ]; then
  (umask 077 && openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out jwt-private.pem)
fi
if [ ! -f jwt-public.pem ]; then
  openssl pkey -in jwt-private.pem -pubout -out jwt-public.pem
fi
