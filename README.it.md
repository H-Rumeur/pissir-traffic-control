# PISSIR · Monitoraggio e gestione del traffico ferroviario

> 🇬🇧 English version: [README.md](README.md)

Sistema distribuito a tre livelli (edge → broker MQTT → centrale operativa) per il monitoraggio in tempo reale
di una rete ferroviaria simulata. Ogni stazione, ogni sensore e ogni treno è un processo indipendente che
comunica solo tramite topic MQTT su TLS; la centrale operativa (OCC) espone API REST e una web app per
amministratori e tecnici.

| Modulo | Ruolo | Tecnologie |
|---|---|---|
| `pissir-common` | Contratto di comunicazione: topic, messaggi JSON, connettore MQTT/TLS | Java 21, Eclipse Paho, Jackson |
| `occ-core-server` | Centrale operativa: ingestion, traffic logic engine, fault manager, alerting, REST, web app | Spring Boot 4, JPA, PostgreSQL |
| `station-node` | Nodo stazione (logic controller, buffer locale persistente, heartbeat) + sensori IN/OUT | Java 21, Paho |
| `train-agent` | Digital twin del treno con motore a eventi discreti | Java 21, Paho |
| `infra/` | Broker Mosquitto (TLS, utenti, ACL), certificati | Docker, OpenSSL |

La relazione tecnica è in [`docs/RELAZIONE.md`](docs/RELAZIONE.md).

## Requisiti

- Windows 10/11 con **Docker Desktop** avviato
- **JDK 21** (anche quello scaricato da IntelliJ in `%USERPROFILE%\.jdks`)
- **Git for Windows** (fornisce `bash` e `openssl` usati per generare i certificati)

Maven non è necessario: il progetto include il Maven Wrapper (`mvnw.cmd`).

## Avvio rapido

```powershell
powershell -ExecutionPolicy Bypass -File scripts/setup.ps1     # una volta: certificati, utenti MQTT, Docker, build + test
powershell -ExecutionPolicy Bypass -File scripts/avvia.ps1     # centrale + 9 stazioni + 5 treni, ognuno nella sua finestra
powershell -ExecutionPolicy Bypass -File scripts/ferma.ps1     # arresta tutti i processi Java della simulazione
```

`avvia.ps1 -Minimizzate` apre le finestre ridotte a icona; `-SenzaTreni` avvia solo centrale e stazioni.

La console web è su **https://localhost:8443** (documentazione API interattiva: `/api-docs.html`).
Il certificato è firmato dalla CA privata del progetto: il browser mostra un avviso finché la CA non viene
considerata attendibile. Per eliminarlo (solo sul proprio PC di sviluppo):

```powershell
certutil -user -addstore Root infra\certs\ca.crt
```

### Credenziali di sviluppo

Definite in `occ-core-server/src/main/resources/application.yml` (`occ.utenti-iniziali`) e sovrascrivibili con le
variabili `OCC_ADMIN_PASSWORD` / `OCC_TECNICO_PASSWORD`. Gli utenti MQTT (`occ`, `stazione`, `treno`) sono in
`infra/mosquitto/genera-passwd.sh`.

| Utente | Ruolo | Può |
|---|---|---|
| `admin` | Amministratore | vedere il traffico, creare/modificare/eliminare tratte, sopprimere e riattivare treni, simulare guasti (demo) |
| `tecnico` | Tecnico | vedere il traffico e le tratte, inviare squadre a riparare le stazioni guaste |

## Scenari dimostrativi

Nelle finestre dei processi si digitano comandi (`aiuto` per l'elenco).

| Scenario | Come | Cosa si osserva |
|---|---|---|
| Guasto permanente | finestra stazione: `guasto DERAGLIAMENTO` (oppure admin → Stazioni → *Simula guasto*) | allarme critico, treni **trattenuti** in quella stazione; il tecnico invia una squadra da *Guasti*; a riparazione completata la stazione riceve `RIPRISTINO` e rilascia i treni |
| Guasto sensore (fail-stop) | finestra stazione: `sensore in stop` | dopo 6 s la stazione segnala il sensore silente → stazione *degradata*, allarme |
| Caduta della stazione | chiudere la finestra della stazione | il broker pubblica il *Last Will*: la centrale marca subito la stazione *non raggiungibile*; riaprendola il guasto si chiude da solo |
| Disconnessione dalla centrale | finestra stazione: `offline 30` | i transiti finiscono nel buffer locale (file `data/stazione-*/buffer.json`) e vengono reinviati alla riconnessione (marcati *differiti* nello storico) |
| Treno fermo in linea | finestra treno: `blocca` (poi `riparti`) | superata la tolleranza sull'orario previsto: allarme "treno fermo tra A e B" |
| Modifica di una tratta | admin → Tratte → *Modifica* | l'editor propone solo stazioni collegate; il treno segue il nuovo itinerario dalla fermata successiva |

## Configurazione

| Variabile | Default | Significato |
|---|---|---|
| `MQTT_URL` | `ssl://localhost:8883` | broker (tutti i componenti) |
| `MQTT_CA` | `infra/certs/ca.crt` (cercato risalendo dalla working dir) | CA per la verifica TLS |
| `MQTT_USER` / `MQTT_PASSWORD` | per componente | credenziali MQTT |
| `SIM_MS_PER_MINUTO` | `1000` | ms reali per minuto simulato (**uguale** su centrale e agenti) |
| `SIM_SOSTA_MINUTI` | `2` | sosta standard in stazione |
| `DB_URL` | `jdbc:postgresql://localhost:5433/pissir_occ` | database (porta 5433 per non collidere con un PostgreSQL locale) |
| `OCC_HTTPS` | abilitato se esiste `infra/certs/occ-https.p12` | `false` per servire la web app in HTTP su 8080 |

## Avvio da IntelliJ IDEA

1. Aprire la cartella del progetto e ricaricare Maven (finestra *Maven* → *Reload All Maven Projects*):
   devono comparire i moduli `pissir-common`, `occ-core-server`, `station-node`, `train-agent`. SDK: JDK 21.
2. Avviare Docker (`docker compose up -d`) e generare i certificati una volta (`scripts\setup.ps1`).
3. Nel menu delle configurazioni di esecuzione (cartella **PISSIR**, file in `.run/`) scegliere:
   - **Simulazione completa**: centrale + 9 stazioni + 5 treni, ognuno con la propria console;
   - **Rete senza treni** e poi **Tutti i treni** (o i singoli `Treno …`) per avviarli in un secondo momento;
   - le singole `Stazione …` / `Treno …` per riavviare un componente.

   I comandi di simulazione (`aiuto`, `guasto`, `offline 30`, `blocca`…) si digitano nella console della
   stazione o del treno. L'ordine di avvio non conta: i componenti ritentano la connessione e la registrazione.

## Avvio dei singoli componenti (terminale)

```powershell
java -jar occ-core-server\target\occ-core-server.jar
java -jar station-node\target\station-node.jar --stazione=torino             # stazione + sensori
java -jar station-node\target\station-node.jar --stazione=torino --sensori=esterni
java -jar station-node\target\station-node.jar --stazione=torino --sensore=in   # sensore come processo separato
java -jar train-agent\target\train-agent.jar --treno=FR9510
```

## Test

```powershell
.\mvnw.cmd test
```

Test unitari su calcolo della prossima stazione, validazione delle tratte e persistenza del buffer locale.
