#!/bin/bash
# pve-mobile-qr — à lancer en root sur un nœud Proxmox VE.
# Crée un token API pour PVE Mobile et affiche un QR code à scanner avec l'appli
# (ou avec l'appareil photo du téléphone). Rien n'est envoyé sur Internet.
#
#   bash pve-mobile-qr.sh [--user root@pam] [--host IP_ou_nom] [--readonly]
#
# --readonly : utilisateur dédié pvemobile@pve avec le rôle PVEAuditor (consultation seule).
set -euo pipefail

USER_ID="root@pam"; HOST=""; READONLY=0
while [ $# -gt 0 ]; do
  case "$1" in
    --user) USER_ID="$2"; shift 2 ;;
    --host) HOST="$2"; shift 2 ;;
    --readonly) READONLY=1; shift ;;
    -h|--help) sed -n '2,9p' "$0"; exit 0 ;;
    *) echo "Option inconnue : $1" >&2; exit 1 ;;
  esac
done

[ "$(id -u)" = 0 ] || { echo "À lancer en root sur le nœud Proxmox." >&2; exit 1; }
command -v pveum >/dev/null || { echo "pveum introuvable : ce n'est pas un nœud Proxmox VE." >&2; exit 1; }
command -v qrencode >/dev/null || { echo "Installation de qrencode…"; apt-get install -y -qq qrencode >/dev/null; }

if [ "$READONLY" = 1 ]; then
  USER_ID="pvemobile@pve"
  grep -q "\"$USER_ID\"" <<<"$(pveum user list --output-format json)" || pveum user add "$USER_ID" --comment "PVE Mobile (lecture seule)"
  pveum acl modify / --users "$USER_ID" --roles PVEAuditor
fi

TOKEN="pvemobile$(date +%y%m%d%H%M)"
SECRET=$(pveum user token add "$USER_ID" "$TOKEN" --privsep 0 --comment "PVE Mobile" --output-format json \
  | python3 -c 'import json,sys; print(json.load(sys.stdin)["value"])')

[ -n "$HOST" ] || HOST=$(hostname -I | awk '{print $1}')
CERT=/etc/pve/local/pveproxy-ssl.pem; [ -f "$CERT" ] || CERT=/etc/pve/local/pve-ssl.pem
FP=$(openssl x509 -in "$CERT" -noout -fingerprint -sha256 | cut -d= -f2)

URL=$(python3 - "$HOST" "$USER_ID" "$TOKEN" "$SECRET" "$FP" "$(hostname)" <<'PY'
import sys, urllib.parse as u
host, user, tok, sec, fp, name = sys.argv[1:]
print("pvemobile://add?" + u.urlencode({"name": name, "host": host, "port": "8006", "user": user, "tokenid": tok, "secret": sec, "fp": fp}))
PY
)

echo
qrencode -t ansiutf8 -m 2 "$URL"
echo
echo "Token créé : $USER_ID!$TOKEN (privilèges de $USER_ID)"
echo "Scanne ce QR code dans PVE Mobile : + → Scanner un QR code."
echo "Pour le révoquer plus tard : pveum user token remove $USER_ID $TOKEN"
echo "⚠ Ce QR code contient le secret du token : ne le partage pas et efface l'écran (clear) après le scan."
