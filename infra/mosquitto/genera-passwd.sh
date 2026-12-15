#!/usr/bin/env bash
# Crea il file password (hash PBKDF2-SHA512) degli utenti MQTT usando mosquitto_passwd del container.
# Le password sono quelle di sviluppo usate come default dai componenti (sovrascrivibili con variabili
# d'ambiente MQTT_USER / MQTT_PASSWORD): cambiarle qui e nei componenti per un'installazione reale.
set -euo pipefail
cd "$(dirname "$0")"
export MSYS_NO_PATHCONV=1

OCC_PASS="${MQTT_OCC_PASSWORD:-occ-pissir}"
STAZIONE_PASS="${MQTT_STAZIONE_PASSWORD:-stazione-pissir}"
TRENO_PASS="${MQTT_TRENO_PASSWORD:-treno-pissir}"

rm -f passwd
touch passwd
docker run --rm -v "$(pwd -W 2>/dev/null || pwd):/m" eclipse-mosquitto:2.0 sh -c "
  mosquitto_passwd -b /m/passwd occ '$OCC_PASS' &&
  mosquitto_passwd -b /m/passwd stazione '$STAZIONE_PASS' &&
  mosquitto_passwd -b /m/passwd treno '$TRENO_PASS'"
echo "File passwd generato ($(wc -l < passwd) utenti)"
