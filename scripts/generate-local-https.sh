#!/usr/bin/env bash
set -euo pipefail

# Generates a local-only self-signed PKCS12 certificate with LAN IP + localhost SANs
# so mobile browsers (Android Chrome / iOS Safari) can use Secure Context APIs
# (navigator.getBattery, navigator.deviceMemory, Wake Lock, UA Client Hints) over HTTPS.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
CONFIG_DIR="${PROJECT_ROOT}/config"
KEYSTORE_FILE="${CONFIG_DIR}/local-keystore.p12"
HTTPS_PROPS_FILE="${CONFIG_DIR}/local-https.properties"

mkdir -p "${CONFIG_DIR}"

LAN_IP="${1:-$(ipconfig getifaddr en0 2>/dev/null || ipconfig getifaddr en1 2>/dev/null || echo 127.0.0.1)}"
KEYSTORE_PASS="${TELEMETRY_HTTPS_KEYSTORE_PASSWORD:-$(openssl rand -hex 16)}"

rm -f "${KEYSTORE_FILE}"

keytool -genkeypair \
  -alias network-monitor \
  -keyalg RSA \
  -keysize 2048 \
  -validity 365 \
  -storetype PKCS12 \
  -keystore "${KEYSTORE_FILE}" \
  -storepass "${KEYSTORE_PASS}" \
  -keypass "${KEYSTORE_PASS}" \
  -dname "CN=${LAN_IP}, OU=LocalDev, O=NetworkMonitor, L=Local, ST=Local, C=US" \
  -ext "SAN=IP:${LAN_IP},IP:127.0.0.1,DNS:localhost"

cat > "${HTTPS_PROPS_FILE}" <<EOF
# Auto-generated local HTTPS configuration (gitignored - contains local dev keystore password)
telemetry.https.enabled=true
telemetry.https.port=8443
telemetry.https.key-store-path=config/local-keystore.p12
telemetry.https.key-store-password=${KEYSTORE_PASS}
telemetry.https.key-alias=network-monitor
# Keep false so default QR opens fast on HTTP :8081 without cert warnings; set true to make QR encode HTTPS :8443
telemetry.https.prefer-https-pairing=false
EOF

chmod 600 "${KEYSTORE_FILE}" "${HTTPS_PROPS_FILE}"

echo "Generated local HTTPS keystore: ${KEYSTORE_FILE}"
echo "SANs: IP:${LAN_IP}, IP:127.0.0.1, DNS:localhost"
echo "Wrote gitignored config: ${HTTPS_PROPS_FILE}"
echo "Restart the Spring Boot server, then open https://${LAN_IP}:8443/mobile.html"
