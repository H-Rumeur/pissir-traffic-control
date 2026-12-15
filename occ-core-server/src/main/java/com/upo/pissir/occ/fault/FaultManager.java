package com.upo.pissir.occ.fault;

import com.upo.pissir.common.Messages.Comando;
import com.upo.pissir.common.Messages.ComandoStazione;
import com.upo.pissir.common.Messages.FaultReport;
import com.upo.pissir.common.Messages.Heartbeat;
import com.upo.pissir.common.Messages.StationCommand;
import com.upo.pissir.common.Messages.StatoNodo;
import com.upo.pissir.common.Messages.TrainCommand;
import com.upo.pissir.common.Topics;
import com.upo.pissir.occ.alert.AlertService;
import com.upo.pissir.occ.config.OccProperties;
import com.upo.pissir.occ.core.LiveEventBus;
import com.upo.pissir.occ.core.StateExecutor;
import com.upo.pissir.occ.model.Guasto;
import com.upo.pissir.occ.model.LivelloAllarme;
import com.upo.pissir.occ.model.Stazione;
import com.upo.pissir.occ.model.StatoGuasto;
import com.upo.pissir.occ.model.StatoStazione;
import com.upo.pissir.occ.model.Treno;
import com.upo.pissir.occ.mqtt.MqttGateway;
import com.upo.pissir.occ.repository.GuastoRepository;
import com.upo.pissir.occ.repository.StazioneRepository;
import com.upo.pissir.occ.repository.TrenoRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Fault Manager: monitora gli heartbeat delle stazioni (fail-stop), registra i guasti segnalati dalle
 * stazioni e gestisce il ciclo di vita dell'intervento: SEGNALATO → IN_RIPARAZIONE (squadra inviata dal
 * tecnico) → RISOLTO (comando RIPRISTINO alla stazione, che libera i treni trattenuti).
 */
@Service
public class FaultManager {

    public static final String TIPO_NON_RAGGIUNGIBILE = "NODO_NON_RAGGIUNGIBILE";

    private static final Logger log = LoggerFactory.getLogger(FaultManager.class);

    private final StazioneRepository stazioni;
    private final GuastoRepository guasti;
    private final TrenoRepository treni;
    private final AlertService alert;
    private final MqttGateway mqtt;
    private final LiveEventBus live;
    private final StateExecutor executor;
    private final OccProperties props;
    private final ScheduledExecutorService timerRiparazioni = Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, "occ-riparazioni"));

    public FaultManager(StazioneRepository stazioni, GuastoRepository guasti, TrenoRepository treni, AlertService alert,
                        MqttGateway mqtt, LiveEventBus live, StateExecutor executor, OccProperties props) {
        this.stazioni = stazioni;
        this.guasti = guasti;
        this.treni = treni;
        this.alert = alert;
        this.mqtt = mqtt;
        this.live = live;
        this.executor = executor;
        this.props = props;
    }

    // =====================================================================================  heartbeat

    public void suHeartbeat(String nomeStazione, Heartbeat hb) {
        Optional<Stazione> opt = stazioni.findByNome(nomeStazione);
        if (opt.isEmpty()) return;
        Stazione st = opt.get();

        if (StatoNodo.OFFLINE.equals(hb.stato())) { // Last Will pubblicato dal broker
            if (st.getStato() != StatoStazione.NON_CONNESSA) dichiaraNonRaggiungibile(st, "connessione persa (Last Will ricevuto dal broker)");
            return;
        }
        long eta = System.currentTimeMillis() - hb.timestamp();
        if (eta > props.monitoraggio().heartbeatTimeoutSec() * 1000L) return; // messaggio retained obsoleto

        StatoStazione precedente = st.getStato();
        st.setUltimoHeartbeat(Instant.now());
        Map<String, String> d = hb.dettagli() == null ? Map.of() : hb.dettagli();
        st.setSensoreIn(d.getOrDefault("sensore.in", st.getSensoreIn()));
        st.setSensoreOut(d.getOrDefault("sensore.out", st.getSensoreOut()));
        st.setMessaggiInBuffer(Integer.parseInt(d.getOrDefault("buffer", "0")));

        StatoStazione nuovo = switch (hb.stato()) {
            case StatoNodo.GUASTA -> StatoStazione.GUASTA;
            case StatoNodo.DEGRADATA -> StatoStazione.DEGRADATA;
            default -> StatoStazione.OPERATIVA;
        };
        st.setStato(nuovo);

        // un heartbeat valido chiude sempre i guasti di irraggiungibilità (anche quelli aperti prima di
        // un riavvio della centrale, quando lo stato in memoria è ripartito da NON_CONNESSA)
        alert.chiudi("STAZIONE_NON_RAGGIUNGIBILE:" + st.getNome());
        chiudiGuastiAutomaticamente(st, TIPO_NON_RAGGIUNGIBILE, "Heartbeat ripristinato: nodo di nuovo raggiungibile");
        if (precedente == StatoStazione.NON_RAGGIUNGIBILE) {
            live.pubblica("stazione", "INFO", "Stazione " + st.getNomeVisualizzato() + " di nuovo raggiungibile", st.getNome(), null);
        } else if (precedente != nuovo) {
            live.pubblica("stazione", "INFO", "Stazione " + st.getNomeVisualizzato() + ": " + etichetta(nuovo), st.getNome(), null);
        }
        // un sensore tornato attivo da solo chiude il relativo guasto
        if (StatoNodo.OK.equals(st.getSensoreIn())) chiudiGuastiAutomaticamente(st, "SENSORE_IN", "Sensore di nuovo attivo");
        if (StatoNodo.OK.equals(st.getSensoreOut())) chiudiGuastiAutomaticamente(st, "SENSORE_OUT", "Sensore di nuovo attivo");
    }

    @Scheduled(fixedRate = 2000, initialDelay = 5000)
    void programmaControlloHeartbeat() {
        executor.submit("controllo heartbeat", this::controllaHeartbeat);
    }

    void controllaHeartbeat() {
        Instant limite = Instant.now().minusSeconds(props.monitoraggio().heartbeatTimeoutSec());
        for (Stazione st : stazioni.findAll()) {
            if (st.getUltimoHeartbeat() == null || st.getStato() == StatoStazione.NON_RAGGIUNGIBILE) continue;
            if (st.getUltimoHeartbeat().isBefore(limite)) {
                long sec = Duration.between(st.getUltimoHeartbeat(), Instant.now()).toSeconds();
                dichiaraNonRaggiungibile(st, "nessun heartbeat da " + sec + " s");
            }
        }
    }

    private void dichiaraNonRaggiungibile(Stazione st, String motivo) {
        if (st.getStato() == StatoStazione.NON_RAGGIUNGIBILE) return;
        st.setStato(StatoStazione.NON_RAGGIUNGIBILE);
        log.warn("Stazione {} non raggiungibile: {}", st.getNome(), motivo);
        apriGuasto(st, TIPO_NON_RAGGIUNGIBILE, Guasto.Origine.MONITORAGGIO,
                "Il nodo non comunica con la centrale (" + motivo + "). Stazione guasta o sensori scollegati.");
        alert.apri("STAZIONE_NON_RAGGIUNGIBILE:" + st.getNome(), "STAZIONE_NON_RAGGIUNGIBILE", LivelloAllarme.CRITICO,
                "Stazione " + st.getNomeVisualizzato() + " non raggiungibile: " + motivo, st.getNome(), null);
        avvisaTreniDiretti(st, "Stazione " + st.getNomeVisualizzato() + " non raggiungibile dalla centrale");
    }

    // =====================================================================================  guasti segnalati

    public void suSegnalazioneGuasto(FaultReport report) {
        Optional<Stazione> opt = stazioni.findByNome(report.stazione());
        if (opt.isEmpty()) return;
        Stazione st = opt.get();
        boolean sensore = report.tipo().startsWith("SENSORE");

        if (sensore) {
            if (st.getStato() != StatoStazione.GUASTA) st.setStato(StatoStazione.DEGRADATA);
            if ("SENSORE_IN".equals(report.tipo())) st.setSensoreIn(StatoNodo.KO); else st.setSensoreOut(StatoNodo.KO);
            if (apriGuasto(st, report.tipo(), Guasto.Origine.SENSORE, report.descrizione()) != null) {
                alert.apri("SENSORE:" + st.getNome() + ":" + report.tipo(), "SENSORE_GUASTO", LivelloAllarme.ALTO,
                        "Stazione " + st.getNomeVisualizzato() + ": " + report.descrizione().toLowerCase(), st.getNome(), null);
            }
        } else {
            st.setStato(StatoStazione.GUASTA);
            if (apriGuasto(st, report.tipo(), Guasto.Origine.STAZIONE, report.descrizione()) != null) {
                alert.apri("GUASTO:" + st.getNome() + ":" + report.tipo(), "GUASTO_STAZIONE", LivelloAllarme.CRITICO,
                        "Guasto a " + st.getNomeVisualizzato() + " (" + leggibile(report.tipo()) + "): i treni vengono trattenuti",
                        st.getNome(), null);
                avvisaTreniDiretti(st, "Guasto a " + st.getNomeVisualizzato() + ": sosta prolungata prevista");
            }
        }
    }

    /** @return il guasto creato, oppure null se ne esisteva già uno aperto dello stesso tipo */
    private Guasto apriGuasto(Stazione st, String tipo, Guasto.Origine origine, String descrizione) {
        boolean esiste = guasti.findByStazioneAndStatoNot(st, StatoGuasto.RISOLTO).stream().anyMatch(g -> g.getTipo().equals(tipo));
        if (esiste) return null;
        Guasto g = guasti.save(new Guasto(st, tipo, origine, descrizione));
        live.pubblica("guasto", "ALTO", "Nuovo guasto #" + g.getId() + " a " + st.getNomeVisualizzato() + ": " + leggibile(tipo), st.getNome(), null);
        return g;
    }

    private void chiudiGuastiAutomaticamente(Stazione st, String tipo, String nota) {
        for (Guasto g : guasti.findByStazioneAndStatoNot(st, StatoGuasto.RISOLTO)) {
            if (!g.getTipo().equals(tipo)) continue;
            g.setStato(StatoGuasto.RISOLTO);
            g.setRisoltoIl(Instant.now());
            g.setNote(g.getNote() == null ? nota : g.getNote() + " — " + nota);
            alert.chiudi("SENSORE:" + st.getNome() + ":" + tipo);
            live.pubblica("guasto", "INFO", "Guasto #" + g.getId() + " a " + st.getNomeVisualizzato() + " chiuso: " + nota, st.getNome(), null);
        }
    }

    // =====================================================================================  intervento del tecnico

    /** Il tecnico invia una squadra di operatori: la riparazione si completa dopo la durata configurata. */
    public Guasto inviaSquadra(long guastoId, String squadra, String note, String tecnico) {
        Guasto g = guasti.findById(guastoId).orElseThrow(() -> new IllegalArgumentException("Guasto #" + guastoId + " non trovato"));
        if (g.getStato() != StatoGuasto.SEGNALATO) {
            throw new IllegalStateException("Il guasto #" + guastoId + " è già " + g.getStato().name().toLowerCase().replace('_', ' '));
        }
        g.setStato(StatoGuasto.IN_RIPARAZIONE);
        g.setSquadra(squadra);
        g.setNote(note);
        g.setInviataDa(tecnico);
        g.setInterventoIl(Instant.now());
        alert.apri("INTERVENTO:" + g.getId(), "INTERVENTO_IN_CORSO", LivelloAllarme.INFO,
                squadra + " in viaggio verso " + g.getStazione().getNomeVisualizzato() + " (guasto #" + g.getId() + ")",
                g.getStazione().getNome(), null);
        live.pubblica("guasto", "INFO", squadra + " inviata a " + g.getStazione().getNomeVisualizzato()
                + " da " + tecnico, g.getStazione().getNome(), null);
        timerRiparazioni.schedule(() -> executor.submit("fine riparazione #" + guastoId, () -> completaRiparazione(guastoId)),
                props.riparazione().durataSec(), TimeUnit.SECONDS);
        return g;
    }

    void completaRiparazione(long guastoId) {
        Guasto g = guasti.findById(guastoId).orElse(null);
        if (g == null || g.getStato() != StatoGuasto.IN_RIPARAZIONE) return;
        Stazione st = g.getStazione();
        alert.chiudi("INTERVENTO:" + g.getId());

        if (TIPO_NON_RAGGIUNGIBILE.equals(g.getTipo()) && st.getStato() == StatoStazione.NON_RAGGIUNGIBILE) {
            // la squadra non può "riparare" la connessione dalla centrale: il guasto si chiude quando il nodo torna online
            g.setNote((g.getNote() == null ? "" : g.getNote() + " — ") + "Intervento concluso: in attesa del riavvio del nodo");
            mqtt.pubblica(Topics.comandiStazione(st.getNome()), new StationCommand(ComandoStazione.RIPRISTINO, g.getTipo(),
                    "Intervento: " + g.getSquadra(), System.currentTimeMillis()), 1);
            return;
        }
        g.setStato(StatoGuasto.RISOLTO);
        g.setRisoltoIl(Instant.now());
        alert.chiudi("GUASTO:" + st.getNome() + ":" + g.getTipo());
        alert.chiudi("SENSORE:" + st.getNome() + ":" + g.getTipo());
        alert.chiudi("STAZIONE_NON_RAGGIUNGIBILE:" + st.getNome());

        boolean altriAperti = guasti.findByStazioneAndStatoNot(st, StatoGuasto.RISOLTO).stream().anyMatch(x -> !x.getId().equals(g.getId()));
        if (!altriAperti && st.getStato() != StatoStazione.NON_RAGGIUNGIBILE) st.setStato(StatoStazione.OPERATIVA);

        mqtt.pubblica(Topics.comandiStazione(st.getNome()), new StationCommand(ComandoStazione.RIPRISTINO, g.getTipo(),
                "Riparazione completata: " + g.getSquadra(), System.currentTimeMillis()), 1);
        live.pubblica("guasto", "INFO", "Guasto #" + g.getId() + " risolto: " + st.getNomeVisualizzato() + " ripristinata", st.getNome(), null);
        log.info("Guasto #{} a {} risolto dalla squadra {}", g.getId(), st.getNome(), g.getSquadra());
    }

    /** Demo: chiede al nodo stazione di simulare un guasto permanente (il nodo lo segnala come un guasto reale). */
    public void simulaGuasto(String nomeStazione, String tipo, String descrizione) {
        Stazione st = stazioni.findByNome(nomeStazione).orElseThrow(() -> new IllegalArgumentException("Stazione non trovata"));
        if (st.getStato() == StatoStazione.NON_RAGGIUNGIBILE || st.getStato() == StatoStazione.NON_CONNESSA) {
            throw new IllegalStateException("La stazione " + st.getNomeVisualizzato() + " non è collegata.");
        }
        mqtt.pubblica(Topics.comandiStazione(st.getNome()), new StationCommand(ComandoStazione.SIMULA_GUASTO, tipo, descrizione,
                System.currentTimeMillis()), 1);
    }

    // =====================================================================================  supporto

    private void avvisaTreniDiretti(Stazione st, String messaggio) {
        List<Treno> diretti = treni.findAll().stream().filter(t -> st.equals(t.getProssimaStazione())).toList();
        for (Treno t : diretti) {
            mqtt.pubblica(Topics.comandiTreno(t.getCodiceTreno()), new TrainCommand(Comando.AVVISO, null, st.getNome(), 0,
                    t.getDirezione(), messaggio, System.currentTimeMillis()), 1);
        }
    }

    public static String leggibile(String tipo) {
        return switch (tipo) {
            case "GUASTO_BINARIO" -> "rottura binario";
            case "DERAGLIAMENTO" -> "treno deragliato";
            case "GUASTO_LINEA" -> "guasto alla linea";
            case "SENSORE_IN" -> "sensore di ingresso";
            case "SENSORE_OUT" -> "sensore di uscita";
            case TIPO_NON_RAGGIUNGIBILE -> "nodo non raggiungibile";
            default -> tipo.toLowerCase().replace('_', ' ');
        };
    }

    private static String etichetta(StatoStazione s) {
        return switch (s) {
            case OPERATIVA -> "operativa";
            case DEGRADATA -> "funzionamento degradato";
            case GUASTA -> "guasta";
            case NON_RAGGIUNGIBILE -> "non raggiungibile";
            case NON_CONNESSA -> "non connessa";
        };
    }
}
