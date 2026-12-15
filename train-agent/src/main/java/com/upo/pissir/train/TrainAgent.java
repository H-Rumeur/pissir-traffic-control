package com.upo.pissir.train;

import com.upo.pissir.common.EdgeConfig;
import com.upo.pissir.common.Json;
import com.upo.pissir.common.Log;
import com.upo.pissir.common.Messages.Comando;
import com.upo.pissir.common.Messages.DepartureRequest;
import com.upo.pissir.common.Messages.Direzione;
import com.upo.pissir.common.Messages.SensorTrigger;
import com.upo.pissir.common.Messages.TrainCommand;
import com.upo.pissir.common.Messages.TrainRegistration;
import com.upo.pissir.common.Messages.TrainTelemetry;
import com.upo.pissir.common.MqttConnector;
import com.upo.pissir.common.Topics;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttException;

import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Digital twin di un convoglio. Il movimento è gestito da un <b>motore a eventi discreti</b>: ogni
 * transizione (partenza, arrivo, fine sosta al capolinea...) è un evento schedulato su un unico thread,
 * che è anche l'unico a modificare lo stato del treno.
 *
 * <p>Il treno non conosce la rete: la stazione in cui si trova gli comunica di volta in volta la
 * prossima stazione e il tempo di percorrenza (ottenuti dalla centrale).
 */
public class TrainAgent {

    enum Fase { REGISTRAZIONE, IN_STAZIONE, IN_ATTESA, IN_VIAGGIO, CAPOLINEA, SOPPRESSO }

    private static final long PERIODO_TELEMETRIA_MS = 1000;
    private static final long RIPETI_RICHIESTA_MS = 12_000;
    private static final int SOSTA_CAPOLINEA_MIN = 5;

    private final String codice;
    private final String tag;
    private final MqttConnector.Opzioni opzioni;
    private final long msPerMinuto = EdgeConfig.msPerMinuto();
    private final ScheduledExecutorService motore;
    private final Random caso = new Random();
    private final TrainStateStore store;
    private MqttClient client;

    // ---- stato interno (modificato solo dal thread del motore)
    private Fase fase = Fase.REGISTRAZIONE;
    private String direzione = Direzione.ANDATA;
    private String stazionePrecedente;
    private String stazioneCorrente;
    private String prossimaStazione;
    private long ultimoComandoMs;

    // ---- viaggio in corso
    private long durataViaggioMs;
    private long percorsoMs;           // tempo di marcia già accumulato sulla tratta corrente
    private long ultimaRipresaMs;      // istante dell'ultima ripartenza (se in marcia)
    private boolean bloccato;          // fermo in linea (simulazione guasto al treno)
    private double fattoreRallentamento = 1.0;
    private ScheduledFuture<?> eventoArrivo;

    public TrainAgent(String codice, MqttConnector.Opzioni opzioni) {
        this.codice = codice;
        this.tag = "TRENO " + codice;
        this.opzioni = opzioni;
        this.motore = Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, "treno-" + codice));
        this.store = new TrainStateStore(EdgeConfig.dataDir().resolve("treno-" + codice + ".json"));
    }

    public void avvia() throws MqttException {
        client = MqttConnector.crea("treno-" + codice, opzioni);
        MqttConnector.connettiConRetry(client, opzioni, tag);
        client.subscribe(Topics.comandiTreno(codice), 1,
                (t, m) -> accoda(() -> suComando(Json.parse(m.getPayload(), TrainCommand.class))));
        accoda(this::registrati);
        motore.scheduleAtFixedRate(protetto(this::telemetria), PERIODO_TELEMETRIA_MS, PERIODO_TELEMETRIA_MS, TimeUnit.MILLISECONDS);
        motore.scheduleAtFixedRate(protetto(this::watchdog), RIPETI_RICHIESTA_MS, 3000, TimeUnit.MILLISECONDS);
    }

    // =====================================================================================  comandi ricevuti

    private void suComando(TrainCommand c) {
        ultimoComandoMs = System.currentTimeMillis();
        switch (c.tipo()) {
            case Comando.ASSEGNAZIONE -> {
                if (fase != Fase.REGISTRAZIONE && fase != Fase.SOPPRESSO) return;
                stazioneCorrente = c.stazione();
                stazionePrecedente = null;
                direzione = c.direzione();
                cambiaFase(Fase.IN_STAZIONE, "servizio assegnato: partenza da " + c.stazione().toUpperCase());
                chiediPartenza();
            }
            case Comando.NON_ASSEGNATO -> Log.warn(tag, "nessun servizio assegnato: " + c.messaggio());
            case Comando.PROSSIMA_STAZIONE -> {
                if (fase != Fase.IN_STAZIONE && fase != Fase.IN_ATTESA) return; // duplicato
                if (!c.stazione().equals(stazioneCorrente)) return;
                parti(c.prossimaStazione(), c.tempoPercorrenzaMin(), c.direzione());
            }
            case Comando.ATTENDI -> {
                if (fase == Fase.IN_STAZIONE || fase == Fase.IN_ATTESA) cambiaFase(Fase.IN_ATTESA, c.messaggio());
            }
            case Comando.CAPOLINEA -> {
                if (fase != Fase.IN_STAZIONE && fase != Fase.IN_ATTESA) return;
                cambiaFase(Fase.CAPOLINEA, "capolinea " + stazioneCorrente.toUpperCase() + (c.messaggio() != null ? " - " + c.messaggio() : ""));
                motore.schedule(protetto(this::invertiMarcia), SOSTA_CAPOLINEA_MIN * msPerMinuto, TimeUnit.MILLISECONDS);
            }
            case Comando.SOPPRESSO -> {
                if (eventoArrivo != null) eventoArrivo.cancel(false);
                cambiaFase(Fase.SOPPRESSO, "treno SOPPRESSO dalla centrale" + (c.messaggio() != null ? ": " + c.messaggio() : ""));
            }
            case Comando.AVVISO -> Log.info(tag, "avviso dalla centrale: " + c.messaggio());
            default -> Log.warn(tag, "comando sconosciuto: " + c.tipo());
        }
    }

    // =====================================================================================  eventi del motore

    private void registrati() {
        MqttConnector.pubblica(client, Topics.registrazioneTreni(), new TrainRegistration(codice, System.currentTimeMillis()), 1, false);
        Log.info(tag, "registrazione inviata alla centrale");
    }

    private void chiediPartenza() {
        MqttConnector.pubblica(client, Topics.partenze(stazioneCorrente),
                new DepartureRequest(codice, direzione, System.currentTimeMillis()), 1, false);
    }

    /** Evento PARTENZA: il treno impegna il sensore di uscita e schedula l'evento ARRIVO. */
    private void parti(String destinazione, int tempoMinuti, String dir) {
        prossimaStazione = destinazione;
        direzione = dir;
        trigger(stazioneCorrente, Topics.SENSORE_OUT);
        stazionePrecedente = stazioneCorrente;
        stazioneCorrente = null;

        // variabilità: piccole fluttuazioni + rallentamenti occasionali (traffico, cantieri)
        double fattore = 0.92 + caso.nextDouble() * 0.16;
        if (caso.nextDouble() < 0.18) fattore += 0.25 + caso.nextDouble() * 0.35;
        fattore *= fattoreRallentamento;
        fattoreRallentamento = 1.0;
        durataViaggioMs = Math.round(tempoMinuti * msPerMinuto * fattore);
        percorsoMs = 0;
        ultimaRipresaMs = System.currentTimeMillis();
        cambiaFase(Fase.IN_VIAGGIO, "partito da " + stazionePrecedente.toUpperCase() + " verso " + destinazione.toUpperCase()
                + " (previsti " + tempoMinuti + " min, effettivi ~" + Math.round(tempoMinuti * fattore) + ")");
        if (!bloccato) programmaArrivo(durataViaggioMs);
    }

    private void programmaArrivo(long tra) {
        eventoArrivo = motore.schedule(protetto(this::arriva), tra, TimeUnit.MILLISECONDS);
    }

    /** Evento ARRIVO: il treno impegna il sensore di ingresso della nuova stazione. */
    private void arriva() {
        if (fase != Fase.IN_VIAGGIO) return;
        stazioneCorrente = prossimaStazione;
        prossimaStazione = null;
        trigger(stazioneCorrente, Topics.SENSORE_IN);
        cambiaFase(Fase.IN_STAZIONE, "arrivato a " + stazioneCorrente.toUpperCase());
    }

    private void invertiMarcia() {
        if (fase != Fase.CAPOLINEA) return;
        direzione = Direzione.inversa(direzione);
        stazionePrecedente = null;
        cambiaFase(Fase.IN_STAZIONE, "inversione di marcia: nuova corsa in " + direzione);
        chiediPartenza();
    }

    private void trigger(String stazione, String sensore) {
        MqttConnector.pubblica(client, Topics.triggerSensore(stazione, sensore),
                new SensorTrigger(codice, direzione, System.currentTimeMillis()), 1, false);
    }

    /** "Ping GPS": posizione e avanzamento sulla tratta corrente. */
    private void telemetria() {
        if (fase == Fase.REGISTRAZIONE) return;
        TrainTelemetry t = new TrainTelemetry(codice, bloccato ? "FERMO_IN_LINEA" : fase.name(),
                stazioneCorrente != null ? stazioneCorrente : stazionePrecedente, prossimaStazione, progresso(),
                System.currentTimeMillis());
        MqttConnector.pubblica(client, Topics.telemetria(codice), t, 0, false);
    }

    /**
     * Se il treno resta senza istruzioni (comando perso, stazione riavviata, sensore IN guasto) ripete
     * la richiesta; in fase di registrazione ripete l'annuncio alla centrale.
     */
    private void watchdog() {
        long silenzio = System.currentTimeMillis() - ultimoComandoMs;
        switch (fase) {
            case REGISTRAZIONE, SOPPRESSO -> { if (silenzio > RIPETI_RICHIESTA_MS) { ultimoComandoMs = System.currentTimeMillis(); registrati(); } }
            case IN_STAZIONE -> { if (silenzio > RIPETI_RICHIESTA_MS) { ultimoComandoMs = System.currentTimeMillis(); chiediPartenza(); } }
            case IN_ATTESA -> { if (silenzio > 3 * RIPETI_RICHIESTA_MS) { ultimoComandoMs = System.currentTimeMillis(); chiediPartenza(); } }
            default -> { }
        }
    }

    private double progresso() {
        if (fase != Fase.IN_VIAGGIO || durataViaggioMs == 0) return 0;
        long fatto = percorsoMs + (bloccato ? 0 : System.currentTimeMillis() - ultimaRipresaMs);
        return Math.min(1.0, (double) fatto / durataViaggioMs);
    }

    private void cambiaFase(Fase nuova, String descrizione) {
        fase = nuova;
        Log.info(tag, descrizione);
        store.salva(new TrainStateStore.Stato(codice, fase.name(), direzione, stazionePrecedente, stazioneCorrente,
                prossimaStazione, descrizione, System.currentTimeMillis()));
        if (nuova == Fase.IN_STAZIONE) ultimoComandoMs = System.currentTimeMillis();
    }

    // =====================================================================================  simulazione da console

    /** Ferma il treno in linea (guasto al convoglio): la centrale dovrà generare l'allarme. */
    public void blocca() {
        accoda(() -> {
            if (fase != Fase.IN_VIAGGIO || bloccato) { Log.warn(tag, "il treno non è in marcia"); return; }
            bloccato = true;
            percorsoMs += System.currentTimeMillis() - ultimaRipresaMs;
            if (eventoArrivo != null) eventoArrivo.cancel(false);
            Log.warn(tag, "FERMO IN LINEA tra " + stazionePrecedente.toUpperCase() + " e " + prossimaStazione.toUpperCase());
        });
    }

    public void riparti() {
        accoda(() -> {
            if (!bloccato) return;
            bloccato = false;
            ultimaRipresaMs = System.currentTimeMillis();
            Log.info(tag, "ripartito");
            programmaArrivo(Math.max(0, durataViaggioMs - percorsoMs));
        });
    }

    public void rallentaProssimaTratta(double fattore) {
        accoda(() -> { fattoreRallentamento = fattore; Log.info(tag, "prossima tratta rallentata x" + fattore); });
    }

    public void descrivi() {
        accoda(() -> System.out.printf("Treno %s - fase %s%s, direzione %s%n  stazione: %s | precedente: %s | prossima: %s | avanzamento %.0f%%%n",
                codice, fase, bloccato ? " (FERMO IN LINEA)" : "", direzione, stazioneCorrente, stazionePrecedente,
                prossimaStazione, progresso() * 100));
    }

    public void ferma() {
        motore.shutdownNow();
        try {
            if (client != null && client.isConnected()) client.disconnect();
        } catch (MqttException ignored) {
            // chiusura
        }
    }

    private void accoda(Runnable r) { motore.execute(protetto(r)); }

    private Runnable protetto(Runnable r) {
        return () -> {
            try {
                r.run();
            } catch (Exception e) {
                Log.error(tag, "errore nel motore: " + e);
            }
        };
    }
}
