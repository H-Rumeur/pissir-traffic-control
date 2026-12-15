#!/usr/bin/env bash
# Genera la PKI di sviluppo del progetto:
#   certs/ca.crt, ca.key          autorità di certificazione privata (i client si fidano solo di questa)
#   certs/server.crt, server.key  certificato del broker Mosquitto (SAN: localhost, 127.0.0.1, mosquitto)
#   certs/occ-https.p12           keystore HTTPS della centrale operativa (Spring Boot)
# Uso: bash infra/genera-certificati.sh      (richiede openssl, incluso in Git for Windows)
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p certs
cd certs
export MSYS_NO_PATHCONV=1   # Git Bash: non convertire "/CN=..." in un percorso Windows

GIORNI=825
PASS_P12="${OCC_KEYSTORE_PASSWORD:-pissir-https}"

cat > san.cnf <<'EOF'
[req]
distinguished_name = dn
[dn]
[ca_ext]
basicConstraints = critical, CA:TRUE
keyUsage = critical, keyCertSign, cRLSign
subjectKeyIdentifier = hash
[ext]
basicConstraints = CA:FALSE
keyUsage = digitalSignature, keyEncipherment
extendedKeyUsage = serverAuth
subjectAltName = DNS:localhost, DNS:mosquitto, DNS:mosquitto-broker, IP:127.0.0.1
EOF

# evita di dipendere da un openssl.cnf di sistema (su Windows spesso assente o di altri programmi)
export OPENSSL_CONF="$(pwd -W 2>/dev/null || pwd)/san.cnf"

echo "==> CA"
openssl req -x509 -newkey rsa:2048 -nodes -days $GIORNI -keyout ca.key -out ca.crt \
  -extensions ca_ext -subj "/C=IT/O=PISSIR UPO/CN=PISSIR Development CA"

emetti() { # $1 = nome file, $2 = CN
  openssl req -newkey rsa:2048 -nodes -keyout "$1.key" -out "$1.csr" -subj "/C=IT/O=PISSIR UPO/CN=$2"
  openssl x509 -req -in "$1.csr" -CA ca.crt -CAkey ca.key -CAcreateserial -days $GIORNI \
    -extfile san.cnf -extensions ext -out "$1.crt"
  rm -f "$1.csr"
}

echo "==> certificato broker MQTT"
emetti server localhost

echo "==> certificato HTTPS centrale operativa"
emetti occ-https localhost
openssl pkcs12 -export -in occ-https.crt -inkey occ-https.key -certfile ca.crt \
  -name occ -out occ-https.p12 -passout "pass:$PASS_P12"

rm -f san.cnf ca.srl
chmod 644 server.key   # il broker gira come utente "mosquitto" nel container
echo "Certificati generati in $(pwd)"
