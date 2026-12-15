#!/usr/bin/env bash
# One-time setup of the public demo on a fresh Ubuntu 24.04 or Amazon Linux 2023 server (2 GB RAM is enough), run as a
# sudo-capable user (ubuntu or ec2-user):
#
#   curl -fsSL https://raw.githubusercontent.com/vvarjun/RentMove/main/deploy/demo/setup-server.sh -o setup.sh
#   less setup.sh && bash setup.sh
#
# It installs Docker from the distribution's packages, adds swap for the image builds, clones the repository to /opt/rentmove,
# writes .env.prod with fresh secrets, starts everything behind Caddy (HTTPS on <ip>.sslip.io unless DEMO_HOST is set)
# and schedules the nightly reset. Re-running it updates the code and rebuilds; existing secrets are kept.
set -euo pipefail
REPO="${REPO:-https://github.com/vvarjun/RentMove.git}"
BRANCH="${BRANCH:-main}"
DIR=/opt/rentmove

if ! swapon --show | grep -q /swapfile; then
  sudo fallocate -l 2G /swapfile && sudo chmod 600 /swapfile && sudo mkswap /swapfile >/dev/null && sudo swapon /swapfile
  echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab >/dev/null
fi

if ! command -v docker >/dev/null; then
  if command -v apt-get >/dev/null; then
    sudo apt-get update -qq
    sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq docker.io docker-compose-v2 git cron
  else
    # Amazon Linux 2023 packages Docker but not the Compose plugin: take it from Docker's GitHub release, checksum verified.
    sudo dnf install -y -q docker git cronie
    sudo systemctl enable --now docker crond
    arch=$(uname -m); base=https://github.com/docker/compose/releases/latest/download/docker-compose-linux-$arch
    tmp=$(mktemp -d); curl -fsSL "$base" -o "$tmp/docker-compose"; curl -fsSL "$base.sha256" -o "$tmp/sum"
    (cd "$tmp" && sha256sum -c --quiet <(awk '{print $1"  docker-compose"}' sum))
    sudo install -D -m 755 "$tmp/docker-compose" /usr/local/lib/docker/cli-plugins/docker-compose; rm -rf "$tmp"
  fi
  sudo usermod -aG docker "$USER"
fi

if [ -d "$DIR/.git" ]; then
  sudo git -C "$DIR" fetch -q origin "$BRANCH" && sudo git -C "$DIR" checkout -q -B "$BRANCH" FETCH_HEAD
else
  sudo git clone -q -b "$BRANCH" "$REPO" "$DIR"
fi
sudo chown -R "$USER" "$DIR"
cd "$DIR"

if [ ! -f .env.prod ]; then
  ip=$(curl -fsS https://checkip.amazonaws.com | tr -d '[:space:]')
  host="${DEMO_HOST:-rentmove.${ip//./-}.sslip.io}"
  umask 077
  cat > .env.prod <<ENV
DB_PASSWORD=$(openssl rand -hex 24)
JWT_SECRET=$(openssl rand -base64 48 | tr -d '\n')
DEMO_HOST=$host
CORS_ORIGIN=https://$host
PUBLIC_URL=https://$host
SPRING_PROFILES_ACTIVE=
ENV
fi

sudo docker compose -f docker-compose.prod.yml -f deploy/demo/docker-compose.demo.yml --env-file .env.prod up -d --build

# 03:00 India time every night: back to fresh demo data.
# (`|| true`: on a fresh server there is no crontab yet, and grep finds nothing to keep.)
{ crontab -l 2>/dev/null | grep -v reset-demo.sh || true; echo "30 21 * * * sudo $DIR/deploy/demo/reset-demo.sh >> $DIR/reset.log 2>&1"; } | crontab -
echo "Demo starting at https://$(grep ^DEMO_HOST= .env.prod | cut -d= -f2) (the API needs about a minute)."
