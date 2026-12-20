#!/usr/bin/env bash
# Linux/macOS verzia tools/make-signing.ps1 – jeden kľúč pre APK aj .rpk.
set -euo pipefail
ALIAS=${ALIAS:-mibandnav}; STORE=${STORE:-keys/miband-nav.jks}
read -rsp "Heslo ku keystore (min. 6 znakov): " PASS; echo
mkdir -p "$(dirname "$STORE")"
[ -f "$STORE" ] || keytool -genkeypair -keystore "$STORE" -storetype PKCS12 -alias "$ALIAS" -keyalg RSA \
  -keysize 2048 -validity 10000 -storepass "$PASS" -keypass "$PASS" -dname "CN=MiBand Navigator, O=dev, C=SK"
P12=$(mktemp -u).p12
keytool -importkeystore -srckeystore "$STORE" -srcstorepass "$PASS" -srcalias "$ALIAS" \
  -destkeystore "$P12" -deststoretype PKCS12 -deststorepass "$PASS" -noprompt
for k in debug release; do
  mkdir -p "vela/sign/$k"
  # čisté PEM bez "Bag Attributes" hlavičiek
  openssl pkcs12 -in "$P12" -passin "pass:$PASS" -nokeys | openssl x509 -out "vela/sign/$k/certificate.pem"
  openssl pkcs12 -in "$P12" -passin "pass:$PASS" -nocerts -nodes | openssl pkey -out "vela/sign/$k/private.pem"
done
rm -f "$P12"
keytool -list -v -keystore "$STORE" -storepass "$PASS" -alias "$ALIAS" | grep SHA256
