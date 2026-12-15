package com.upo.pissir.station;

import com.upo.pissir.common.EdgeConfig;
import com.upo.pissir.common.Json;
import com.upo.pissir.common.Log;
import com.upo.pissir.common.Messages.Comando;
import com.upo.pissir.common.Messages.ComandoStazione;
import com.upo.pissir.common.Messages.DepartureRequest;
import com.upo.pissir.common.Messages.Esito;
import com.upo.pissir.common.Messages.FaultReport;
import com.upo.pissir.common.Messages.Heartbeat;
import com.upo.pissir.common.Messages.NextStationRequest;
import com.upo.pissir.common.Messages.NextStationResponse;
import com.upo.pissir.common.Messages.SensorEvent;
import com.upo.pissir.common.Messages.StationCommand;
import com.upo.pissir.common.Messages.StatoNodo;
import com.upo.pissir.common.Messages.TipoTransito;
import com.upo.pissir.common.Messages.TrainCommand;
import com.upo.pissir.common.Messages.TransitEvent;
import com.upo.pissir.common.MqttConnector;
import com.upo.pissir.common.Topics;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Nodo stazione. Componenti interni:
 * <ul>
 *   <li><b>Logic Controller</b>: macchina a stati dei treni presenti in stazione. Tutta la logica gira
 *       su un unico thread ({@link #loop}): i callback MQTT si limitano ad accodare eventi, quindi non
 *       servono lock.</li>
 *   <li><b>Local Buffer</b>: {@link LocalBuffer}, persiste i messaggi per la centrale durante le
 *       disconnessioni.</li>
 *   <li><b>Heartbeat Generator</b>: keepalive verso la centrale + Last Will "OFFLINE".</li>
 *   <li><b>Sensor Watchdog</b>: controlla gli heartbeat dei sensori (fail-stop).</li>
 * </ul>
 * Usa due connessioni MQTT distinte: <i>campo</i> (sensori e treni, rete locale di stazione) e
 * <i>uplink</i> (centrale). Così si può simulare la perdita del collegamento con la centrale senza
 * perdere il controllo dei sensori.
 */
public class  StationNode {

    static final long PERIODO_HEARTBEAT_MS = 3000;
    static final long TIMEOUT_SENSORE_MS = 3 * SensorNode.PERIODO_HEARTBEAT_MS;
    static final long RETRY_RICHIESTA_MS = 5000;

    /** Fasi di un treno all'interno della stazione. */
    enum Fase { SOSTA, ATTESA_CENTRALE, ATTESA_GUASTO, VIA_LIBERA }

    static final class TrenoInStazione {
        final String codice;
        String direzione;
        Fase fase;
        String richiestaId;
        TrainCommand ultimoComando;
        final long arrivo = System.currentTimeMillis();

        TrenoInStazione(String codice, String direzione) {
            this.codice = codice;
            this.direzione = direzione;
        }
    }

    private final String nome;
    private final String tag;
    private final MqttConnector.Opzioni opzioni;
    private final long msPerMinuto;
    private final int sostaMinuti;
    private final LocalBuffer buffer;
    private final ScheduledExecutorService loop;

    private MqttClient campo;
    private MqttClient uplink;
    private MqttConnector.Opzioni opzioniUplink;

    private final Map<String, TrenoInStazione> treni = new LinkedHashMap<>();
    private final Map<String, Long> ultimoHeartbeatSensore = new LinkedHashMap<>();
    private final Map<String, Boolean> sensoreOk = new LinkedHashMap<>();
    private String guastoAttivo;          // tipo del guasto permanente in corso, null se nessuno
    private String descrizioneGuasto;
    private volatile boolean offlineSimulato;
    private Runnable suRipristino = () -> { };

    public StationNode(String nome, MqttConnector.Opzioni opzioni) {
        this.nome = nome;
        this.tag = "STAZIONE " + nome.toUpperCase();
        this.opzioni = opzioni;
        this.msPerMinuto = EdgeConfig.msPerMinuto();
        this.sostaMinuti = Integer.parseInt(EdgeConfig.get("sim.sosta-minuti", "2"));
        this.buffer = new LocalBuffer(EdgeConfig.dataDir().resolve("stazione-" + nome).resolve("buffer.json"), tag);
        this.loop = Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, "stazione-" + nome));
        for (String s : new String[]{Topics.SENSORE_IN, Topics.SENSORE_OUT}) {
            ultimoHeartbeatSensore.put(s, System.currentTimeMillis());
            sensoreOk.put(s, true);
        }
    }

    // =====================================================================================  avvio

    public void avvia() throws MqttException {
        // --- uplink verso la centrale: sessione persistente + Last Will retained "OFFLINE"
        Heartbeat testamento = new Heartbeat(nome, StatoNodo.OFFLINE, Map.of(), 0);
        opzioniUplink = opzioni.sessionePersistente()
                .conLastWill(Topics.heartbeatStazione(nome), Json.toBytes(testamento), true);
        uplink = MqttConnector.crea("stazione-" + nome + "-uplink", opzioniUplink);
        uplink.setTimeToWait(5000);
        uplink.setCallback(new MqttCallbackExtended() {
            @Override public void connectComplete(boolean reconnect, String uri) {
                if (reconnect) Log.info(tag, "uplink con la centrale ristabilito");
                accoda(() -> { inviaHeartbeat(); svuotaBuffer(); });
            }
            @Override public void connectionLost(Throwable cause) {
                Log.warn(tag, "uplink con la centrale perso: i messaggi verranno salvati nel buffer locale");
            }
            @Override public void messageArrived(String topic, MqttMessage message) { }
            @Override public void deliveryComplete(IMqttDeliveryToken token) { }
        });
        MqttConnector.connettiConRetry(uplink, opzioniUplink, tag + "/uplink");
        uplink.subscribe(Topics.risposteStazione(nome), 1,
                (t, m) -> accoda(() -> suRisposta(Json.parse(m.getPayload(), NextStationResponse.class))));
        uplink.subscribe(Topics.comandiStazione(nome), 1,
                (t, m) -> accoda(() -> suComando(Json.parse(m.getPayload(), StationCommand.class))));

        // --- rete di campo: sensori e treni
        campo = MqttConnector.crea("stazione-" + nome + "-campo", opzioni);
        MqttConnector.connettiConRetry(campo, opzioni, tag + "/campo");
        for (String s : new String[]{Topics.SENSORE_IN, Topics.SENSORE_OUT}) {
            campo.subscribe(Topics.eventiSensore(nome, s), 1,
                    (t, m) -> accoda(() -> suEventoSensore(Json.parse(m.getPayload(), SensorEvent.class))));
            campo.subscribe(Topics.heartbeatSensore(nome, s), 0,
                    (t, m) -> accoda(() -> ultimoHeartbeatSensore.put(s, System.currentTimeMillis())));
        }
        campo.subscribe(Topics.partenze(nome), 1,
                (t, m) -> accoda(() -> suRichiestaPartenza(Json.parse(m.getPayload(), DepartureRequest.class))));

        loop.scheduleAtFixedRate(protetto(this::inviaHeartbeat), 0, PERIODO_HEARTBEAT_MS, TimeUnit.MILLISECONDS);
        loop.scheduleAtFixedRate(protetto(this::controllaSensori), TIMEOUT_SENSORE_MS, 1000, TimeUnit.MILLISECONDS);
        loop.scheduleAtFixedRate(protetto(this::svuotaBuffer), 2, 2, TimeUnit.SECONDS);
        Log.info(tag, "nodo stazione operativo (sosta standard " + sostaMinuti + " min simulati)");
    }

    // =====================================================================================  eventi dal campo

    private void suEventoSensore(SensorEvent ev) {
        if (TipoTransito.INGRESSO.equals(ev.tipo())) {
            inviaTransito(ev);
            accogliTreno(ev.codiceTreno(), ev.direzione(), "arrivato");
        } else if (TipoTransito.USCITA.equals(ev.tipo())) {
            inviaTransito(ev);
            treni.remove(ev.codiceTreno());
            Log.info(tag, "treno " + ev.codiceTreno() + " partito");
        }
    }

    /**
     * Un treno fermo chiede istruzioni: succede alla stazione di origine (il treno non è mai "entrato")
     * oppure se il treno non ha ricevuto risposta (comando perso, sensore IN guasto, nodo riavviato).
     */
    private void suRichiestaPartenza(DepartureRequest req) {
        TrenoInStazione t = treni.get(req.codiceTreno());
        if (t == null) {
            accogliTreno(req.codiceTreno(), req.direzione(), "in partenza");
            return;
        }
        t.direzione = req.direzione();
        if (t.ultimoComando != null && (t.fase == Fase.ATTESA_GUASTO || t.fase == Fase.VIA_LIBERA)) {
            inviaAlTreno(t.codice, t.ultimoComando); // comando probabilmente perso: lo ripetiamo
        }
    }

    private void accogliTreno(String codice, String direzione, String motivo) {
        TrenoInStazione t = treni.computeIfAbsent(codice, c -> new TrenoInStazione(c, direzione));
        t.direzione = direzione;
        Log.info(tag, "treno " + codice + " " + motivo + " (" + direzione + ")");
        if (guastoAttivo != null) {
            trattieni(t);
            return;
        }
        t.fase = Fase.SOSTA;
        loop.schedule(protetto(() -> richiediProssimaStazione(t)), sostaMinuti * msPerMinuto, TimeUnit.MILLISECONDS);
    }

    private void trattieni(TrenoInStazione t) {
        t.fase = Fase.ATTESA_GUASTO;
        t.richiestaId = null;
        comanda(t, new TrainCommand(Comando.ATTENDI, nome, null, 0, t.direzione,
                "Stazione " + nome.toUpperCase() + " fuori servizio (" + guastoAttivo + "): attendere il ripristino",
                System.currentTimeMillis()));
        Log.warn(tag, "treno " + t.codice + " trattenuto: guasto in corso");
    }

    // =====================================================================================  dialogo con la centrale

    private void richiediProssimaStazione(TrenoInStazione t) {
        if (treni.get(t.codice) != t || t.fase == Fase.ATTESA_GUASTO || t.fase == Fase.VIA_LIBERA) return;
        if (guastoAttivo != null) {
            trattieni(t);
            return;
        }
        if (t.fase != Fase.ATTESA_CENTRALE || t.richiestaId == null) {
            t.fase = Fase.ATTESA_CENTRALE;
            t.richiestaId = UUID.randomUUID().toString();
        }
        NextStationRequest req = new NextStationRequest(t.richiestaId, nome, t.codice, t.direzione, System.currentTimeMillis());
        boolean inviata = MqttConnector.pubblica(uplink, Topics.richiesteProssimaStazione(), req, 1, false);
        if (!inviata) Log.warn(tag, "centrale non raggiungibile: richiesta per " + t.codice + " ritentata tra poco");
        // se la risposta non arriva entro il timeout, la richiesta viene ripetuta (stesso id: idempotente)
        String id = t.richiestaId;
        loop.schedule(protetto(() -> {
            if (treni.get(t.codice) == t && t.fase == Fase.ATTESA_CENTRALE && id.equals(t.richiestaId)) {
                richiediProssimaStazione(t);
            }
        }), RETRY_RICHIESTA_MS, TimeUnit.MILLISECONDS);
    }

    private void suRisposta(NextStationResponse r) {
        TrenoInStazione t = treni.get(r.codiceTreno());
        if (t == null || t.fase != Fase.ATTESA_CENTRALE || !r.richiestaId().equals(t.richiestaId)) return;
        if (guastoAttivo != null) {
            trattieni(t);
            return;
        }
        long ora = System.currentTimeMillis();
        switch (r.esito()) {
            case Esito.OK -> {
                t.fase = Fase.VIA_LIBERA;
                comanda(t, new TrainCommand(Comando.PROSSIMA_STAZIONE, nome, r.prossimaStazione(),
                        r.tempoPercorrenzaMin(), r.direzione(), "Via libera per " + r.prossimaStazione().toUpperCase(), ora));
                Log.info(tag, "via libera a " + t.codice + " -> " + r.prossimaStazione() + " (" + r.tempoPercorrenzaMin() + " min)");
                // se il sensore OUT è guasto l'uscita non verrà rilevata: si libera comunque il posto
                loop.schedule(protetto(() -> { if (treni.get(t.codice) == t && t.fase == Fase.VIA_LIBERA) treni.remove(t.codice); }),
                        60, TimeUnit.SECONDS);
            }
            case Esito.SOPPRESSO -> {
                treni.remove(t.codice);
                comanda(t, new TrainCommand(Comando.SOPPRESSO, nome, null, 0, t.direzione, r.messaggio(), ora));
            }
            default -> { // CAPOLINEA, FUORI_ROTTA, SCONOSCIUTO: il treno termina qui la corsa
                treni.remove(t.codice);
                comanda(t, new TrainCommand(Comando.CAPOLINEA, nome, null, 0, t.direzione, r.messaggio(), ora));
                Log.info(tag, "treno " + t.codice + ": " + r.messaggio());
            }
        }
    }

    private void suComando(StationCommand cmd) {
        switch (cmd.tipo()) {
            case ComandoStazione.RIPRISTINO -> ripristina(cmd.messaggio());
            case ComandoStazione.SIMULA_GUASTO -> segnalaGuasto(
                    cmd.riferimento() != null ? cmd.riferimento() : "GUASTO_BINARIO",
                    cmd.messaggio() != null ? cmd.messaggio() : "Guasto simulato dalla centrale");
            default -> Log.warn(tag, "comando sconosciuto dalla centrale: " + cmd.tipo());
        }
    }

    // =====================================================================================  guasti

    /** Guasto permanente (rottura binario, deragliamento...): segnalato subito alla centrale. */
    public void segnalaGuasto(String tipo, String descrizione) {
        if (guastoAttivo != null) {
            Log.warn(tag, "guasto già in corso: " + guastoAttivo);
            return;
        }
        guastoAttivo = tipo;
        descrizioneGuasto = descrizione;
        Log.warn(tag, "GUASTO PERMANENTE: " + tipo + " - " + descrizione);
        inviaAllaCentrale(Topics.guastiStazione(nome), new FaultReport(nome, tipo, descrizione, System.currentTimeMillis()), 1);
        treni.values().stream().filter(t -> t.fase == Fase.SOSTA || t.fase == Fase.ATTESA_CENTRALE).forEach(this::trattieni);
        inviaHeartbeat();
    }

    private void ripristina(String messaggio) {
        Log.info(tag, "RIPRISTINO ricevuto dalla centrale" + (messaggio != null ? ": " + messaggio : ""));
        guastoAttivo = null;
        descrizioneGuasto = null;
        suRipristino.run();
        sensoreOk.replaceAll((k, v) -> true);
        ultimoHeartbeatSensore.replaceAll((k, v) -> System.currentTimeMillis());
        for (TrenoInStazione t : treni.values()) {
            if (t.fase == Fase.ATTESA_GUASTO) {
                t.fase = Fase.SOSTA;
                richiediProssimaStazione(t);
            }
        }
        inviaHeartbeat();
    }

    /** Watchdog dei sensori: se un sensore tace oltre il timeout è considerato guasto (fail-stop). */
    private void controllaSensori() {
        long ora = System.currentTimeMillis();
        for (Map.Entry<String, Long> e : ultimoHeartbeatSensore.entrySet()) {
            String s = e.getKey();
            boolean vivo = ora - e.getValue() <= TIMEOUT_SENSORE_MS;
            if (vivo == sensoreOk.get(s)) continue;
            sensoreOk.put(s, vivo);
            if (!vivo) {
                Log.warn(tag, "sensore " + s.toUpperCase() + " silente da oltre " + TIMEOUT_SENSORE_MS / 1000 + " s: segnalato come guasto");
                inviaAllaCentrale(Topics.guastiStazione(nome), new FaultReport(nome, "SENSORE_" + s.toUpperCase(),
                        "Nessun keepalive dal sensore di " + (Topics.SENSORE_IN.equals(s) ? "ingresso" : "uscita"), ora), 1);
            } else {
                Log.info(tag, "sensore " + s.toUpperCase() + " di nuovo attivo");
            }
            inviaHeartbeat();
        }
    }

    // =====================================================================================  uplink + buffer

    private void inviaTransito(SensorEvent ev) {
        TransitEvent tr = new TransitEvent(UUID.randomUUID().toString(), nome, ev.codiceTreno(), ev.tipo(),
                ev.direzione(), ev.timestamp(), false);
        inviaAllaCentrale(Topics.transiti(nome), tr, 1);
    }

    /**
     * Invio affidabile verso la centrale: se l'uplink non è disponibile (o ci sono già messaggi in coda,
     * per non alterare l'ordine) il messaggio va nel buffer locale persistente.
     */
    private void inviaAllaCentrale(String topic, Object payload, int qos) {
        if (buffer.vuoto() && MqttConnector.pubblica(uplink, topic, payload, qos, false)) return;
        buffer.aggiungi(new LocalBuffer.Voce(topic, Json.toString(payload), qos));
        Log.warn(tag, "messaggio salvato nel buffer locale (" + buffer.dimensione() + " in coda)");
    }

    private void svuotaBuffer() {
        if (buffer.vuoto() || !uplink.isConnected()) return;
        int inviati = 0;
        while (!buffer.vuoto()) {
            LocalBuffer.Voce v = buffer.primo();
            Object payload = v.payload();
            if (v.topic().endsWith("/transiti")) { // marca i transiti come differiti
                TransitEvent tr = Json.parse(v.payload(), TransitEvent.class);
                payload = new TransitEvent(tr.eventoId(), tr.stazione(), tr.codiceTreno(), tr.tipo(), tr.direzione(), tr.timestamp(), true);
            } else {
                payload = Json.parse(v.payload(), Map.class);
            }
            if (!MqttConnector.pubblica(uplink, v.topic(), payload, v.qos(), false)) break;
            buffer.rimuoviPrimo();
            inviati++;
        }
        if (inviati > 0) Log.info(tag, "buffer locale: " + inviati + " messaggi reinviati alla centrale");
    }

    private void inviaHeartbeat() {
        Map<String, String> dettagli = new LinkedHashMap<>();
        dettagli.put("sensore.in", sensoreOk.get(Topics.SENSORE_IN) ? StatoNodo.OK : StatoNodo.KO);
        dettagli.put("sensore.out", sensoreOk.get(Topics.SENSORE_OUT) ? StatoNodo.OK : StatoNodo.KO);
        dettagli.put("buffer", String.valueOf(buffer.dimensione()));
        dettagli.put("treni", String.join(",", treni.keySet()));
        if (guastoAttivo != null) dettagli.put("guasto", guastoAttivo);
        // retained: sovrascrive l'eventuale Last Will "OFFLINE" rimasto sul broker
        MqttConnector.pubblica(uplink, Topics.heartbeatStazione(nome),
                new Heartbeat(nome, statoCorrente(), dettagli, System.currentTimeMillis()), 0, true);
    }

    private String statoCorrente() {
        if (guastoAttivo != null) return StatoNodo.GUASTA;
        if (sensoreOk.containsValue(false)) return StatoNodo.DEGRADATA;
        return StatoNodo.OPERATIVA;
    }

    private void comanda(TrenoInStazione t, TrainCommand cmd) {
        t.ultimoComando = cmd;
        inviaAlTreno(t.codice, cmd);
    }

    private void inviaAlTreno(String codice, TrainCommand cmd) {
        MqttConnector.pubblica(campo, Topics.comandiTreno(codice), cmd, 1, false);
    }

    // =====================================================================================  simulazione / console

    /**
     * Simula la caduta del collegamento con la centrale: chiusura brusca del socket (senza DISCONNECT),
     * quindi il broker pubblica il Last Will. Dopo {@code secondi} l'uplink viene ristabilito.
     */
    public void simulaOffline(int secondi) {
        accoda(() -> {
            if (offlineSimulato) return;
            offlineSimulato = true;
            try {
                uplink.disconnectForcibly(0, 1000, false);
            } catch (MqttException e) {
                Log.warn(tag, "disconnessione simulata: " + e.getMessage());
            }
            Log.warn(tag, "uplink SIMULATO OFFLINE per " + secondi + " s");
            loop.schedule(() -> {
                try {
                    if (uplink.isConnected()) return;
                    uplink.connect(MqttConnector.opzioniConnessione(opzioniUplink));
                    Log.info(tag, "uplink ristabilito dopo la disconnessione simulata");
                    inviaHeartbeat();
                    svuotaBuffer();
                } catch (MqttException e) {
                    Log.warn(tag, "riconnessione fallita: " + e.getMessage() + " (ritento automaticamente)");
                    MqttConnector.connettiConRetry(uplink, opzioniUplink, tag + "/uplink");
                } finally {
                    offlineSimulato = false;
                }
            }, secondi, TimeUnit.SECONDS);
        });
    }

    /** Accoda un'azione sul thread del logic controller (unico thread che modifica lo stato). */
    public void accoda(Runnable r) { loop.execute(protetto(r)); }

    /** Azione da eseguire sui sensori quando gli operatori completano la riparazione. */
    public void setSuRipristino(Runnable azione) { this.suRipristino = azione; }

    public String descriviStato() {
        StringBuilder sb = new StringBuilder();
        sb.append("Stazione ").append(nome.toUpperCase()).append(" - stato ").append(statoCorrente());
        if (guastoAttivo != null) sb.append(" [").append(guastoAttivo).append(": ").append(descrizioneGuasto).append("]");
        sb.append("\n  uplink: ").append(uplink.isConnected() ? "connesso" : "NON connesso")
          .append(" | buffer locale: ").append(buffer.dimensione()).append(" messaggi");
        sb.append("\n  sensori: in=").append(sensoreOk.get(Topics.SENSORE_IN) ? "OK" : "KO")
          .append(" out=").append(sensoreOk.get(Topics.SENSORE_OUT) ? "OK" : "KO");
        sb.append("\n  treni in stazione: ");
        if (treni.isEmpty()) sb.append("nessuno");
        treni.values().forEach(t -> sb.append("\n    - ").append(t.codice).append(" (").append(t.fase).append(", ").append(t.direzione).append(")"));
        return sb.toString();
    }

    public void ferma() {
        loop.shutdownNow();
        try {
            if (campo != null && campo.isConnected()) campo.disconnect();
            if (uplink != null && uplink.isConnected()) uplink.disconnect();
        } catch (MqttException ignored) {
            // chiusura
        }
    }

    private Runnable protetto(Runnable r) {
        return () -> {
            try {
                r.run();
            } catch (Exception e) {
                Log.error(tag, "errore nel logic controller: " + e);
            }
        };
    }
}
