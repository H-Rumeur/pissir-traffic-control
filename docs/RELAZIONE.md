# Sistema di Monitoraggio e Gestione del Traffico Ferroviario

**Corso:** PISSIR — Progetto finale a.a. 2025/26
**Autore:** _(nome, cognome, matricola)_

> I diagrammi sono scritti in Mermaid: sono visualizzati direttamente da GitHub, GitLab, IntelliJ e VS Code
> (estensione *Markdown Preview Mermaid*) e possono essere esportati in PNG/PDF con `mmdc` o con mermaid.live.

---

## Indice

1. [Specifiche funzionali](#1-specifiche-funzionali)
2. [Analisi delle scelte tecnologiche](#2-analisi-delle-scelte-tecnologiche)
3. [Scelta dell'approccio](#3-scelta-dellapproccio)
4. [Architettura del software](#4-architettura-del-software)
5. [Descrizione dell'implementazione](#5-descrizione-dellimplementazione)
6. [Validazione](#6-validazione)

---

## 1. Specifiche funzionali

### 1.1 Obiettivo

Realizzare un'architettura distribuita che monitori in tempo reale una rete ferroviaria: i sensori delle stazioni
rilevano ingressi e uscite dei treni, le stazioni inoltrano i dati a una centrale operativa (OCC) che calcola
ritardi e previsioni, memorizza lo storico, rileva le anomalie e rende la situazione consultabile da
amministratori e tecnici. I requisiti trasversali sono **scalabilità** (molte stazioni e sensori),
**affidabilità** (nessun transito perso) e **bassa latenza** (aggiornamento in tempo reale).

### 1.2 Attori

| Attore | Descrizione                                                                                          |
|---|------------------------------------------------------------------------------------------------------|
| Sensore | rileva il passaggio di un treno in ingresso (`in`) o in uscita (`out`) da una stazione               |
| Stazione | nodo locale che raccoglie gli eventi dei propri sensori, dialoga con la centrale e istruisce i treni |
| Treno | processo autonomo che si presenta ai sensori e riceve istruzioni, avvisi di guasto e di ritardo      |
| Tecnico | consulta traffico e tratte, invia squadre di operatori a riparare le stazioni guaste                 |
| Amministratore | consulta traffico e tratte, crea/modifica/elimina tratte, sopprime treni fermi in stazione           |

### 1.3 Requisiti funzionali

| # | Requisito | Dove è soddisfatto |
|---|---|---|
| F1 | Rilevare ingresso/uscita di un treno e il suo numero di convoglio; gestire stazioni di origine (solo uscita) e capolinea (solo ingresso) | `SensorNode`, `StationNode` |
| F2 | Caching locale in caso di disconnessione dalla centrale e reinvio al ripristino | `LocalBuffer` (file JSON) + QoS 1 + sessione persistente |
| F3 | Segnalare subito i guasti permanenti (binario rotto, deragliamento); durante il guasto la stazione trattiene i treni che vi entrano | `StationNode.segnalaGuasto`, comando `ATTENDI` |
| F4 | Procedura di ripristino: il tecnico invia gli operatori, la stazione torna operativa e rilascia i treni | `FaultManager.inviaSquadra` → `RIPRISTINO` |
| F5 | Rilevare il guasto di una stazione (fail-stop) e di un sensore | heartbeat centrale↔stazioni + Last Will; heartbeat stazione↔sensori |
| F6 | Ogni treno è un processo indipendente che conosce la prossima stazione e il tempo di percorrenza | `TrainAgent` (motore a eventi discreti) |
| F7 | Il treno riceve informazioni (guasti, ritardi) da stazioni e centrale | topic `ferrovia/treni/{treno}/comandi` |
| F8 | La centrale memorizza le tratte (andata e ritorno) e fornisce la prossima stazione | `Tratta`, `TrafficLogicEngine` |
| F9 | Calcolo di ritardi e previsioni di arrivo | `TrafficLogicEngine.suTransito`, `VistaService.previsioni` |
| F10 | Storico dei transiti e stato corrente della linea su DB | PostgreSQL, entità `Transito`, `Treno`, `Stazione`, `Guasto` |
| F11 | Allarmi automatici (es. treno fermo tra due stazioni) | `AlertService`, controllo periodico |
| F12 | Tecnico: situazione del traffico, tratte di un treno, treni attesi in ingresso/uscita in una stazione, invio operatori | viste *Treni*, *Stazioni* (drawer), *Guasti* |
| F13 | Amministratore: gestione delle tratte e soppressione dei treni fermi | viste *Tratte*, *Treni* |

### 1.4 Requisiti non funzionali

- **Sicurezza:** comunicazioni cifrate (TLS) su MQTT e HTTPS; autenticazione di tutti i client MQTT e
  autorizzazione per ruolo (ACL); utenti della web app con password cifrate e permessi per ruolo.
- **Affidabilità:** consegna *at least once* con deduplica lato centrale (idempotenza).
- **Tempo reale:** latenza end-to-end sensore → console inferiore al secondo (push SSE verso il browser).
- **Portabilità:** avvio con Docker + JDK 21 su Windows/Linux; nessuna configurazione di rete.

### 1.5 Varianti adottate

| Variante | Scelta | Penalità |
|---|---|---|
| 1 — SPA o web app | **SPA** (HTML/CSS/JavaScript moduli ES, nessun framework) | nessuna |
| 2 — OAuth2 o login tradizionale | **login tradizionale**: utenti nel DB della centrale, BCrypt, cookie di sessione | nessuna |
| 3 — DBMS o file JSON | **PostgreSQL** via JDBC/JPA (i nodi edge usano file JSON per il buffer locale) | nessuna |
| 4 — REST al posto di MQTT | non adottata: stazioni, sensori e treni usano solo MQTT | — |
| 5 — Postman al posto della UI | non adottata | — |
| 6 — niente TLS | non adottata: MQTT su TLS 1.2 (8883) e HTTPS (8443) | — |
| 7 — monitoraggio stazioni in un unico servizio | non adottata: un processo per stazione, sensori con client MQTT propri | — |

**Nessuna variante penalizzata.**

---

## 2. Analisi delle scelte tecnologiche

### 2.1 Vincoli di rete

1. **Installazione in reti private senza configurare gli apparati.** Stazioni e treni si trovano dietro NAT e
   firewall (reti di stazione, reti mobili a bordo). Qualunque soluzione che richieda connessioni *entranti*
   verso l'edge (la centrale che interroga le stazioni, server HTTP sulle stazioni) imporrebbe port forwarding
   o VPN. Una soluzione in cui **tutti i nodi aprono connessioni uscenti** verso un punto noto non richiede
   alcuna configurazione.
2. **Accesso dalla rete pubblica identico a quello interno.** La console è una web app servita dalla centrale
   su HTTPS: l'accesso è lo stesso da qualunque rete, con autenticazione applicativa.

### 2.2 Caratteristiche del traffico e vincoli di tempo reale

| Flusso | Frequenza | Dimensione | Requisito |
|---|---|---|---|
| Heartbeat sensore → stazione | 1 ogni 2 s per sensore | ~100 B | perdita tollerata (conta la presenza) |
| Heartbeat stazione → centrale | 1 ogni 3 s per stazione | ~200 B | perdita tollerata |
| Telemetria treno | 1 al secondo per treno | ~200 B | perdita tollerata, conta l'ultimo valore |
| Transiti | pochi al minuto per stazione | ~250 B | **nessuna perdita**, ordine, no duplicati |
| Richiesta/risposta prossima stazione | una per fermata | ~250 B | affidabile, < 1 s |
| Comandi e allarmi | sporadici | ~200 B | affidabile |

Il traffico è composto da **molti messaggi piccoli** con due classi di servizio: dati di stato ad alta frequenza
che possono essere persi (vale l'ultimo) e **eventi di business** che devono arrivare esattamente una volta.
I vincoli temporali sono *soft real-time* (secondi, non millisecondi).

### 2.3 Alternative considerate

| Tecnologia | Pro | Contro per questo progetto |
|---|---|---|
| **REST/HTTP polling** della centrale verso le stazioni | semplice, diffuso | connessioni entranti verso l'edge (NAT), latenza = periodo di polling, carico O(stazioni) anche a rete ferma |
| **REST push** delle stazioni verso la centrale | nessun problema di NAT in uscita | accoppiamento diretto (la centrale deve essere su), nessun canale per raggiungere treni e stazioni, affidabilità da implementare a mano (variante 4, −5 punti) |
| **WebSocket** diretti | full-duplex, bassa latenza | punto-punto: il routing dei messaggi (sensore→stazione→treno) resta da implementare; nessuna persistenza |
| **MQTT** (Mosquitto) | publish/subscribe con topic gerarchici, overhead minimo (header di 2 byte), QoS 0/1/2, sessioni persistenti, Last Will, TLS, pensato per reti instabili | un broker da gestire (singolo punto centrale, replicabile) |
| **AMQP** (RabbitMQ) | code durevoli, routing ricco, ack | protocollo più pesante per sensori e dispositivi, modello a code meno naturale per i "topic" di campo |
| **Kafka** | throughput altissimo, log replicato | sproporzionato (cluster, JVM, partizioni), non adatto a dispositivi edge |
| **CoAP** | UDP, pensato per sensori vincolati | niente pub/sub nativo con broker, affidabilità limitata |

---

## 3. Scelta dell'approccio

La scelta di fondo, indicata dal docente, è un **message broker**; tra i protocolli disponibili è stato scelto
**MQTT** con il broker **Eclipse Mosquitto**. I vantaggi rispetto alle alternative del capitolo 2:

- **Disaccoppiamento nello spazio e nel tempo.** Produttori e consumatori conoscono solo i topic, non gli
  indirizzi degli altri: si aggiungono stazioni o istanze della centrale senza modificare gli altri componenti.
  Con sessioni persistenti i messaggi sopravvivono all'assenza temporanea del destinatario.
- **Attraversamento di NAT/firewall.** Tutti i nodi aprono una connessione TCP/TLS **uscente** verso il broker:
  nessuna configurazione degli apparati di rete (vincolo 2.1.1).
- **Qualità del servizio per flusso.** QoS 0 per heartbeat e telemetria (l'ultimo valore basta), QoS 1 per
  transiti, guasti, richieste e comandi (consegna garantita). I duplicati del QoS 1 sono resi innocui da un
  identificativo univoco (`eventoId`, `richiestaId`) e da gestori idempotenti.
- **Rilevamento guasti nativo.** Il *keep-alive* del protocollo e il **Last Will and Testament** (messaggio
  pubblicato dal broker quando un client cade senza disconnettersi) permettono alla centrale di sapere entro
  un secondo che una stazione è caduta, senza attendere il timeout degli heartbeat.
- **Routing per topic.** Sensori, stazioni e treni sono connessi allo stesso broker ma ciascuno riceve solo i
  messaggi a sé destinati grazie alla gerarchia dei topic e alle ACL.
- **Scalabilità.** Il carico sulla centrale cresce con i soli eventi, non con il numero di nodi interrogati;
  il broker può essere replicato (bridge o cluster) e la centrale può usare *shared subscriptions* per
  distribuire l'ingestion su più istanze.

**Confronto con il campo multimediale.** Nello streaming (RTP/RTSP, WebRTC) si privilegia la tempestività: i
pacchetti in ritardo sono inutili e si scartano, e si usa UDP. Qui la situazione è opposta per gli eventi di
transito — conta la **completezza**, un transito tardivo è ancora utile (viene infatti marcato *differito*) — mentre
per telemetria e heartbeat vale una logica "multimediale": QoS 0, conta l'ultimo campione. MQTT permette di
scegliere il compromesso per ciascun flusso, cosa che un protocollo unico (tutto TCP affidabile o tutto UDP) non
consente.

Verso il browser si usa **HTTP/REST** per le interrogazioni e le azioni e **Server-Sent Events** per le notifiche
push: SSE è unidirezionale, passa per HTTP standard (proxy, TLS, cookie di sessione) e si riconnette
automaticamente, ed è sufficiente perché i comandi viaggiano già su REST.

---

## 4. Architettura del software

### 4.1 Vista d'insieme (formalismo a microservizi)

Ogni esagono è un servizio scritto nel progetto; sui lati sono indicate le interfacce di ingresso/uscita
(topic MQTT, API REST, database).

```mermaid
flowchart TB
    subgraph CLIENT["Client (browser)"]
        SPA["Web app SPA<br/>Amministratore / Tecnico"]
    end

    subgraph CORE["Livello Core — Centrale Operativa (occ-core-server)"]
        API{{"REST API + SSE<br/>/api/**"}}
        ING{{"Ingestion Service<br/>decodifica e valida"}}
        TLE{{"Traffic Logic Engine<br/>prossima stazione · ritardi · previsioni"}}
        FM{{"Fault Manager<br/>heartbeat · guasti · riparazioni"}}
        AL{{"Alerting<br/>allarmi"}}
        SE[["State Executor<br/>single writer + transazioni"]]
        DB[("PostgreSQL<br/>stazioni · tratte · treni<br/>transiti · guasti · allarmi · utenti")]
    end

    BROKER[/"Broker MQTT Mosquitto<br/>TLS 8883 · utenti · ACL"/]

    subgraph EDGE["Livello Edge"]
        direction LR
        subgraph ST["Nodo stazione (1 processo per stazione)"]
            LC{{"Logic Controller"}}
            LB[("Local Buffer<br/>JSON")]
            HB{{"Heartbeat Generator<br/>+ Sensor Watchdog"}}
        end
        SIN{{"Sensore IN"}}
        SOUT{{"Sensore OUT"}}
        TR{{"Treno (digital twin)<br/>motore a eventi discreti"}}
        TRS[("Stato locale<br/>JSON")]
    end

    SPA -- "HTTPS REST · SSE" --> API
    API --> SE
    ING --> SE
    SE --> TLE & FM
    TLE & FM --> AL
    TLE & FM & AL & API --- DB
    ING -- "subscribe" --- BROKER
    TLE & FM & AL -- "publish" --> BROKER

    BROKER <-- "uplink (sessione persistente, LWT)" --> LC
    LC --- LB
    HB --> BROKER
    BROKER <-- "rete di campo" --> LC
    SIN & SOUT <--> BROKER
    TR <--> BROKER
    TR --- TRS
```

**Scomposizione in servizi.** La centrale è un'unica applicazione Spring Boot scomposta in servizi interni con
responsabilità separate (Ingestion, Traffic Logic Engine, Fault Manager, Alerting, API): comunicano per chiamata
diretta e condividono il database. L'edge è invece composto da **processi indipendenti**: un processo per stazione
(che ospita i due sensori, ognuno con il proprio client MQTT, oppure li lascia a processi separati con
`--sensori=esterni`) e un processo per treno. Stazioni, sensori e treni **non si chiamano mai direttamente**:
tutta la comunicazione passa dal broker.

### 4.2 Interfacce: albero dei topic

| Topic | Produttore → Consumatore | QoS | Retained | Payload |
|---|---|---|---|---|
| `ferrovia/treni/registrazione` | treno → OCC | 1 | no | `TrainRegistration` |
| `ferrovia/treni/{treno}/telemetria` | treno → OCC | 0 | no | `TrainTelemetry` |
| `ferrovia/treni/{treno}/comandi` | stazione, OCC → treno | 1 | no | `TrainCommand` |
| `ferrovia/stazioni/{st}/sensori/{in\|out}/trigger` | treno → sensore | 1 | no | `SensorTrigger` |
| `ferrovia/stazioni/{st}/sensori/{in\|out}/eventi` | sensore → stazione | 1 | no | `SensorEvent` |
| `ferrovia/stazioni/{st}/sensori/{in\|out}/heartbeat` | sensore → stazione | 0 | no | `Heartbeat` |
| `ferrovia/stazioni/{st}/partenze` | treno → stazione | 1 | no | `DepartureRequest` |
| `ferrovia/stazioni/{st}/transiti` | stazione → OCC | 1 | no | `TransitEvent` |
| `ferrovia/stazioni/{st}/heartbeat` | stazione → OCC (+ LWT del broker) | 0 | **sì** | `Heartbeat` |
| `ferrovia/stazioni/{st}/guasti` | stazione → OCC | 1 | no | `FaultReport` |
| `ferrovia/occ/richieste/prossima-stazione` | stazione → OCC | 1 | no | `NextStationRequest` |
| `ferrovia/stazioni/{st}/risposte` | OCC → stazione | 1 | no | `NextStationResponse` |
| `ferrovia/stazioni/{st}/comandi` | OCC → stazione | 1 | no | `StationCommand` |
| `ferrovia/allarmi` | OCC → tutti | 1 | no | `Alert` |

Tutti i payload sono JSON (record Java in `pissir-common/Messages`); i timestamp sono epoch millis. Il file
`pissir-common/.../Topics.java` è l'unica fonte dei nomi dei topic, usata da tutti i moduli.

**Autorizzazione (ACL del broker).** `occ` legge e scrive `ferrovia/#`; `stazione` scrive e legge solo
`ferrovia/stazioni/#`, scrive richieste alla centrale e comandi ai treni; `treno` può solo annunciarsi, inviare
telemetria, presentarsi ai sensori, chiedere la partenza e leggere i propri comandi. Un treno compromesso non
può quindi falsificare transiti o heartbeat di stazione.

### 4.3 Interfacce REST della centrale

| Metodo e percorso | Ruolo | Funzione |
|---|---|---|
| `POST /api/auth/login`, `POST /api/auth/logout`, `GET /api/auth/me` | — | sessione (cookie HttpOnly, SameSite=Strict) |
| `GET /api/stato` | tutti | istantanea: KPI, stazioni, collegamenti, treni con previsioni, allarmi attivi |
| `GET /api/eventi` | tutti | flusso Server-Sent Events |
| `GET /api/treni/{codice}` | tutti | dettaglio treno, itinerario con orari effettivi/previsti |
| `POST /api/treni/{codice}/sopprimi` · `/riattiva` | ADMIN | soppressione di un treno fermo in stazione |
| `GET /api/stazioni/{nome}` | tutti | treni in arrivo, in sosta e previsti; transiti; guasti |
| `POST /api/stazioni/{nome}/simula-guasto` | ADMIN | (demo) chiede alla stazione di generare un guasto |
| `GET/POST /api/tratte`, `PUT/DELETE /api/tratte/{id}` | lettura: tutti · scrittura: ADMIN | gestione delle tratte |
| `GET /api/guasti` · `POST /api/guasti/{id}/intervento` | lettura: tutti · intervento: TECNICO | invio squadra |
| `GET /api/allarmi` · `POST /api/allarmi/{id}/presa-in-carico` | tutti | allarmi |
| `GET /api/transiti?treno=&stazione=&tipo=` | tutti | storico |

La documentazione OpenAPI interattiva è disponibile su `/api-docs.html`.

### 4.4 Thread e condivisione dello stato

| Componente | Thread | Cosa condividono |
|---|---|---|
| Sensore | thread di callback Paho + 1 scheduler (heartbeat) | flag `funzionante` (volatile) |
| Stazione | callback Paho di due client + **1 thread "logic controller"** (scheduler) | nulla: i callback accodano eventi sul thread unico, che è l'unico a toccare lo stato |
| Treno | callback Paho + **1 thread "motore"** | come sopra: ogni evento (partenza, arrivo, fine sosta, telemetria) è un task schedulato |
| Centrale | thread Tomcat (REST), callback Paho, scheduler Spring, **1 thread `occ-state`** | database; tutte le **scritture** passano dal thread `occ-state` (modello *single writer*), ciascuna nella propria transazione. Le letture REST restano concorrenti |

Il modello *single writer* evita aggiornamenti persi (es. un transito e il controllo periodico che salvano lo
stesso treno) senza lock espliciti, ed è naturale per un sistema a eventi.

### 4.5 Protocolli: diagrammi di sequenza

#### Avvio del treno e partenza dall'origine

```mermaid
sequenceDiagram
    autonumber
    participant T as Treno FR9510
    participant B as Broker
    participant S as Stazione Torino
    participant O as Centrale (OCC)
    T->>B: treni/registrazione {FR9510}
    B->>O: (inoltro)
    O->>O: legge la tratta di FR9510 dal DB
    O->>B: treni/FR9510/comandi {ASSEGNAZIONE, torino, ANDATA}
    B->>T: (inoltro)
    T->>B: stazioni/torino/partenze {FR9510, ANDATA}
    B->>S: (inoltro)
    S->>S: sosta standard (2 min simulati)
    S->>B: occ/richieste/prossima-stazione {richiestaId, torino, FR9510, ANDATA}
    B->>O: (inoltro)
    O->>B: stazioni/torino/risposte {OK, vercelli, 18 min}
    B->>S: (inoltro)
    S->>B: treni/FR9510/comandi {PROSSIMA_STAZIONE, vercelli, 18}
    B->>T: (inoltro)
    T->>B: stazioni/torino/sensori/out/trigger
    Note over T: evento ARRIVO schedulato tra 18 min simulati
```

#### Transito in una stazione intermedia

```mermaid
sequenceDiagram
    autonumber
    participant T as Treno
    participant IN as Sensore IN Vercelli
    participant S as Stazione Vercelli
    participant O as Centrale (OCC)
    participant W as Web app
    T->>IN: sensori/in/trigger
    IN->>S: sensori/in/eventi {INGRESSO, FR9510}
    S->>O: stazioni/vercelli/transiti {eventoId, INGRESSO, ts}
    O->>O: deduplica · calcolo ritardo = ts − arrivo previsto · salva Transito
    O-->>W: SSE "Treno FR9510 arrivato a Vercelli (+1 min)"
    O-->>T: comandi {AVVISO "Ritardo attuale: 3 min"} (solo se varia di ≥ 3 min)
    Note over S: dopo la sosta: richiesta prossima stazione (come sopra)
```

Se la risposta della centrale non arriva entro 5 s, la stazione ripete la richiesta con lo **stesso**
`richiestaId`: la risposta è idempotente e le risposte ritardate vengono ignorate.

#### Guasto permanente e ripristino

```mermaid
sequenceDiagram
    autonumber
    participant S as Stazione Alessandria
    participant O as Centrale (OCC)
    participant Tec as Tecnico (web app)
    participant T as Treno IC651
    S->>O: stazioni/alessandria/guasti {GUASTO_BINARIO}
    O->>O: Guasto SEGNALATO · stazione GUASTA · allarme CRITICO
    O-->>T: comandi {AVVISO "Guasto ad Alessandria"} (treni diretti lì)
    T->>S: sensori/in/trigger (il treno arriva)
    S->>T: comandi {ATTENDI "stazione fuori servizio"}
    Tec->>O: POST /api/guasti/1/intervento {squadra}
    O->>O: IN_RIPARAZIONE · timer riparazione
    O->>S: stazioni/alessandria/comandi {RIPRISTINO}
    S->>S: guasto rimosso · sensori riparati
    S->>O: richiesta prossima stazione per i treni trattenuti
    O->>S: risposte {OK, asti, 11}
    S->>T: comandi {PROSSIMA_STAZIONE}
```

#### Fail-stop di una stazione (heartbeat e Last Will)

```mermaid
sequenceDiagram
    autonumber
    participant S as Stazione Pavia
    participant B as Broker
    participant O as Centrale (OCC)
    S->>B: CONNECT (will = heartbeat {OFFLINE}, retained)
    loop ogni 3 s
        S->>B: stazioni/pavia/heartbeat {OPERATIVA, sensori, buffer} (retained)
        B->>O: (inoltro)
    end
    Note over S: il processo termina senza DISCONNECT
    B->>O: stazioni/pavia/heartbeat {OFFLINE} (Last Will)
    O->>O: stazione NON_RAGGIUNGIBILE · guasto · allarme CRITICO
    Note over O: se il broker non se ne accorge,<br/>il controllo periodico scatta dopo 10 s senza heartbeat
    S->>B: riavvio: CONNECT + heartbeat {OPERATIVA}
    B->>O: (inoltro)
    O->>O: guasto chiuso automaticamente · allarme rientrato
```

Lo stesso schema vale fra stazione e sensori: il *Sensor Watchdog* della stazione dichiara guasto un sensore
che tace da 6 s e lo segnala alla centrale (`SENSORE_IN` / `SENSORE_OUT`), che porta la stazione in stato
*degradato*.

#### Disconnessione della stazione dalla centrale (buffer locale)

```mermaid
sequenceDiagram
    autonumber
    participant IN as Sensore IN
    participant S as Stazione Genova
    participant F as buffer.json
    participant O as Centrale (OCC)
    Note over S,O: uplink interrotto
    IN->>S: eventi {INGRESSO, IC651} (rete di campo ancora attiva)
    S->>F: accoda {topic transiti, payload}
    Note over S,O: uplink ristabilito (connectComplete)
    S->>O: transiti {..., differito=true}
    O->>O: il ritardo usa il timestamp dell'evento, non quello di ricezione
    S->>F: rimuove il messaggio dopo il PUBACK
```

La stazione usa **due connessioni MQTT**: *campo* (sensori e treni) e *uplink* (centrale). La perdita del
collegamento con la centrale non impedisce quindi di continuare a gestire i treni localmente. Il buffer è
persistito su disco e sopravvive anche al riavvio del processo.

---

## 5. Descrizione dell'implementazione

### 5.1 Struttura del progetto

```
pissir-traffic-control/
├── pissir-common/     Topics, Messages (record JSON), MqttConnector (TLS), EdgeConfig, Json, Log
├── occ-core-server/   Spring Boot 4 · Java 21
│   ├── api/           controller REST, VistaService (viste e previsioni), gestione errori
│   ├── auth/          AuthService (BCrypt, sessioni), AuthInterceptor, @RuoliRichiesti
│   ├── mqtt/          MqttGateway (connessione), IngestionService (validazione e smistamento)
│   ├── traffic/       TrafficLogicEngine, RoutePlanner, TrattaService
│   ├── fault/         FaultManager
│   ├── alert/         AlertService
│   ├── core/          StateExecutor (single writer), LiveEventBus (SSE)
│   ├── model/ · repository/   entità JPA e repository Spring Data
│   └── resources/static/      web app (index.html, css, js/)
├── station-node/      StationNode, SensorNode, LocalBuffer, StationNodeApp (console)
├── train-agent/       TrainAgent, TrainStateStore, TrainAgentApp (console)
├── infra/             certificati, configurazione Mosquitto (TLS, passwd, ACL)
└── scripts/           setup, avvio e arresto su Windows
```

### 5.2 Classi principali

```mermaid
classDiagram
    direction LR
    class StationNode {
        -Map~String,TrenoInStazione~ treni
        -String guastoAttivo
        -LocalBuffer buffer
        -MqttClient campo
        -MqttClient uplink
        +avvia()
        +segnalaGuasto(tipo, descrizione)
        +simulaOffline(secondi)
        -suEventoSensore(SensorEvent)
        -suRichiestaPartenza(DepartureRequest)
        -richiediProssimaStazione(TrenoInStazione)
        -suRisposta(NextStationResponse)
        -controllaSensori()
        -inviaAllaCentrale(topic, payload, qos)
    }
    class SensorNode {
        -boolean funzionante
        +avvia()
        +guasta()
        +ripara()
        -rileva(SensorTrigger)
        -heartbeat()
    }
    class LocalBuffer {
        +aggiungi(Voce)
        +primo() Voce
        +rimuoviPrimo()
    }
    class TrainAgent {
        -Fase fase
        -String stazioneCorrente
        -String prossimaStazione
        +avvia()
        +blocca()
        +riparti()
        -suComando(TrainCommand)
        -parti(dest, minuti, direzione)
        -arriva()
        -invertiMarcia()
        -telemetria()
        -watchdog()
    }
    class IngestionService {
        -registra()
    }
    class TrafficLogicEngine {
        +suRegistrazione(TrainRegistration)
        +suRichiestaProssimaStazione(NextStationRequest)
        +suTransito(TransitEvent)
        +suTelemetria(TrainTelemetry)
        +sopprimi(codice, utente)
        ~controllaTreniFermi()
    }
    class FaultManager {
        +suHeartbeat(stazione, Heartbeat)
        +suSegnalazioneGuasto(FaultReport)
        +inviaSquadra(id, squadra, note, tecnico)
        ~controllaHeartbeat()
        ~completaRiparazione(id)
    }
    class AlertService {
        +apri(chiave, tipo, livello, msg, stazione, treno)
        +chiudi(chiave)
        +prendiInCarico(id, utente)
    }
    class StateExecutor {
        +submit(descrizione, Runnable)
        +call(Supplier) T
    }
    class RoutePlanner {
        +fermate(Tratta, direzione)$
        +tempo(rete, a, b)$
        +valida(fermate, rete)$
    }
    StationNode --> LocalBuffer
    StationNode ..> SensorNode : ripristino
    IngestionService --> StateExecutor
    IngestionService --> TrafficLogicEngine
    IngestionService --> FaultManager
    TrafficLogicEngine --> RoutePlanner
    TrafficLogicEngine --> AlertService
    FaultManager --> AlertService
```

**Modello dei dati (PostgreSQL).**

```mermaid
erDiagram
    STAZIONE ||--o{ COLLEGAMENTO : "estremo A/B"
    TRATTA }o--o{ STAZIONE : "fermate (ordinate)"
    TRENO }o--o| STAZIONE : "precedente / attuale / prossima"
    GUASTO }o--|| STAZIONE : riguarda
    TRANSITO }o--|| TRENO : "codiceTreno"
    STAZIONE {
        string nome UK
        string stato
        string sensoreIn
        string sensoreOut
        timestamp ultimoHeartbeat
        int messaggiInBuffer
    }
    COLLEGAMENTO {
        int tempoMinuti
        int lunghezzaKm
    }
    TRATTA {
        string codiceTreno UK
        string nome
        string categoria
    }
    TRENO {
        string codiceTreno UK
        string stato
        string direzione
        timestamp arrivoPrevisto
        int ritardoMinuti
        double progresso
    }
    TRANSITO {
        string eventoId UK
        string tipo
        timestamp timestampEvento
        boolean differito
        int ritardoMinuti
    }
    GUASTO {
        string tipo
        string origine
        string stato
        string squadra
        timestamp apertoIl
        timestamp risoltoIl
    }
    ALLARME {
        string chiave
        string tipo
        string livello
        boolean attivo
        string presoInCaricoDa
    }
    UTENTE {
        string username UK
        string passwordHash
        string ruolo
    }
```

### 5.3 Punti salienti

- **Motore a eventi discreti del treno.** Ogni transizione è un evento schedulato sul thread del motore:
  `PARTENZA` (trigger sul sensore OUT, calcolo della durata effettiva con fluttuazioni casuali e rallentamenti
  occasionali, schedulazione di `ARRIVO`), `ARRIVO` (trigger sul sensore IN), `INVERSIONE` al capolinea dopo
  5 minuti simulati. Il comando `blocca` cancella l'evento `ARRIVO` e memorizza il tempo di marcia già
  percorso; `riparti` lo rischedula per il tempo residuo. Il treno **non conosce la rete**: la prossima stazione
  gli viene comunicata dalla stazione in cui si trova (seconda opzione della specifica).
- **Ritardi.** Alla ricezione di un `INGRESSO` si confronta l'istante dell'evento con `arrivoPrevisto`
  (= partenza effettiva + tempo standard della tratta); all'`USCITA` si aggiunge l'eventuale sosta oltre quella
  standard. Il ritardo si azzera a ogni nuova corsa (uscita dalla prima fermata della direzione).
- **Previsioni.** Per ogni fermata residua: arrivo previsto alla prossima + Σ(sosta + percorrenza) delle tratte
  successive; mostrate nell'itinerario del treno e nell'elenco dei "transiti previsti" di ogni stazione.
- **Allarme "treno fermo tra due stazioni".** Controllo ogni 2 s: un treno in viaggio che supera l'arrivo
  previsto oltre la tolleranza (60 % del tempo di tratta, minimo 5 minuti simulati) genera un allarme critico,
  chiuso automaticamente all'ingresso nella stazione successiva. Gli allarmi hanno una *chiave* di condizione
  che impedisce i duplicati finché la condizione persiste.
- **Idempotenza.** `eventoId` univoco (vincolo UNIQUE su DB) per i transiti; `richiestaId` per il dialogo
  stazione–centrale; comandi ripetuti ignorati da treni e stazioni in base alla fase corrente.
- **Consegna dei messaggi accodati.** La centrale usa una sessione persistente (`cleanSession=false`): i
  messaggi QoS 1 pubblicati mentre è ferma vengono consegnati alla riconnessione. Poiché arrivano prima che le
  sottoscrizioni siano rinnovate, tutti i messaggi passano da un unico `messageArrived` che li smista in base ai
  filtri registrati (`MqttTopic.isMatched`).
- **Sicurezza.** PKI privata generata con OpenSSL (CA, certificato del broker con SAN `localhost`, keystore
  PKCS#12 per HTTPS); i client verificano il certificato del broker e il nome host. Utenti MQTT con password
  (hash PBKDF2 di Mosquitto) e ACL per ruolo; nessun accesso anonimo. Nella web app: password BCrypt, token di
  sessione casuale da 256 bit in cookie `HttpOnly; Secure; SameSite=Strict`, controllo dei ruoli lato server
  con l'annotazione `@RuoliRichiesti` (l'interfaccia nasconde i comandi non consentiti, ma è il server a
  imporre il vincolo).

### 5.4 Interfaccia utente

SPA senza dipendenze esterne (moduli ES, SVG inline), tema scuro "sala controllo" con tema chiaro alternativo,
layout responsive (sidebar a scomparsa sotto i 900 px).

| Vista | Contenuto |
|---|---|
| **Accesso** | credenziali, messaggi di errore, sessione scaduta |
| **Panoramica** | 6 indicatori (treni in circolazione, stazioni operative, ritardo medio, allarmi, guasti, transiti/ora); **schema della rete** in SVG con stazioni colorate per stato e treni animati lungo i binari in base alla telemetria; allarmi attivi con presa in carico; registro eventi in tempo reale; tabella dei treni |
| **Treni** | filtri (in viaggio, in stazione, anomalie, fuori servizio), ricerca, posizione con barra di avanzamento, ritardo, prossimo arrivo, arrivo al capolinea; pannello di dettaglio con itinerario (orari effettivi e previsti) e azioni dell'amministratore |
| **Stazioni** | stato del nodo, dei sensori, buffer locale, treni presenti; dettaglio con treni **in arrivo**, **in sosta**, **previsti** (requisito del tecnico) |
| **Storico transiti** | filtri per treno, stazione e tipo; evidenza dei transiti differiti; esportazione CSV |
| **Allarmi** | attivi e storico, livello, collegamenti a stazione e treno, presa in carico |
| **Guasti** | aperti e storico; il tecnico invia una squadra (con note) e segue lo stato fino alla risoluzione |
| **Tratte** | percorso e tempi; editor dell'amministratore che propone **solo stazioni collegate** e valida la sequenza prima dell'invio (la validazione è ripetuta dal server) |

Gli aggiornamenti arrivano via SSE (evento → notifica *toast* per allarmi e guasti + aggiornamento immediato) e
con un'istantanea periodica ogni 2,5 s, che mantiene coerente la vista anche se la connessione SSE cade.

---

## 6. Validazione

### 6.1 Test automatici

`mvnw test` esegue 13 test unitari (JUnit 5, Mockito), senza database né broker:

| Classe | Verifica |
|---|---|
| `RoutePlannerTest` (5) | inversione delle fermate al ritorno; tempi simmetrici; durata con soste; validazione di tratte non collegate, con stazioni ripetute o con una sola fermata |
| `TrafficLogicEngineTest` (6) | prossima stazione e tempo all'andata e al ritorno; capolinea; stazione fuori rotta; treno soppresso; treno senza tratta; eco del `richiestaId` |
| `LocalBufferTest` (2) | ordine FIFO; persistenza del buffer dopo il riavvio del processo |

### 6.2 Test di integrazione (sistema completo)

Eseguiti con broker TLS, PostgreSQL, centrale, 9 stazioni e 5 treni avviati con `scripts\avvia.ps1`.

| # | Scenario | Procedura | Risultato atteso | Esito |
|---|---|---|---|---|
| 1 | Ciclo completo di una corsa | avvio di un treno | registrazione → assegnazione → partenza → transiti a ogni stazione → capolinea → inversione di marcia | ✅ |
| 2 | Previsioni e ritardi | osservazione della vista Treni | ritardo accumulato coerente con i tempi effettivi; ETA aggiornate | ✅ |
| 3 | Guasto permanente | `Simula guasto` su Alessandria | allarme critico e toast; 3 treni trattenuti (`ATTENDI`) | ✅ |
| 4 | Ripristino | tecnico → *Invia squadra* | dopo 15 s `RIPRISTINO`, guasto RISOLTO, i 3 treni ripartono | ✅ |
| 5 | Fail-stop stazione | terminazione forzata del processo Pavia | stazione *non raggiungibile* entro 1 s (Last Will), allarme critico | ✅ |
| 6 | Ritorno online | riavvio di Pavia | guasto chiuso automaticamente, allarme rientrato | ✅ |
| 7 | Buffer locale | `offline 25` su Genova durante l'arrivo di un treno | transito salvato su file e reinviato alla riconnessione con `differito=true` | ✅ |
| 8 | Treno fermo in linea | `blocca` su un treno in viaggio | allarme critico "fermo tra Torino e Vercelli"; chiuso dopo `riparti` e arrivo | ✅ |
| 9 | Riavvio della centrale | arresto e riavvio dell'OCC con treni in marcia | i transiti avvenuti nel frattempo vengono consegnati dal broker (sessione persistente) | ✅ |
| 10 | Validazione tratte | creazione Torino → Genova | HTTP 400 "Non esiste un collegamento diretto…" | ✅ |

### 6.3 Test di sicurezza

| Verifica | Risultato |
|---|---|
| Richiesta API senza sessione | HTTP 401 |
| Tecnico che sopprime un treno (`POST /api/treni/FR9510/sopprimi`) | HTTP 403 |
| Amministratore che invia una squadra | HTTP 403 (azione del tecnico) |
| Connessione MQTT anonima o in chiaro sulla porta 1883 | rifiutata (solo listener TLS 8883 con autenticazione) |
| Verifica catena dei certificati (`openssl verify -CAfile ca.crt server.crt`) | OK |
| Password nel DB | solo hash BCrypt |

### 6.4 Limiti e sviluppi futuri

- Broker singolo: in produzione andrebbe replicato (bridge Mosquitto o broker in cluster) e la centrale
  scalata orizzontalmente con *shared subscriptions* (`$share/occ/...`) e sessioni utente su store condiviso.
- Occupazione dei binari: il numero di binari è memorizzato ma non limita l'accesso dei treni alla stazione.
- La modifica di una tratta durante la corsa termina la corsa se il treno si trova in una stazione non più
  prevista.
- Autenticazione dei dispositivi: attualmente per ruolo (utente/password); un passo successivo è il mutual
  TLS con un certificato per ogni stazione e treno.
