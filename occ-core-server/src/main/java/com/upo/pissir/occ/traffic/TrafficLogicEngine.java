package com.upo.pissir.occ.traffic;

import com.upo.pissir.common.Messages.Comando;
import com.upo.pissir.common.Messages.Direzione;
import com.upo.pissir.common.Messages.Esito;
import com.upo.pissir.common.Messages.NextStationRequest;
import com.upo.pissir.common.Messages.NextStationResponse;
import com.upo.pissir.common.Messages.TipoTransito;
import com.upo.pissir.common.Messages.TrainCommand;
import com.upo.pissir.common.Messages.TrainRegistration;
import com.upo.pissir.common.Messages.TrainTelemetry;
import com.upo.pissir.common.Messages.TransitEvent;
import com.upo.pissir.common.Topics;
import com.upo.pissir.occ.alert.AlertService;
import com.upo.pissir.occ.config.OccProperties;
import com.upo.pissir.occ.core.LiveEventBus;
import com.upo.pissir.occ.core.StateExecutor;
import com.upo.pissir.occ.model.Collegamento;
import com.upo.pissir.occ.model.LivelloAllarme;
import com.upo.pissir.occ.model.Stazione;
import com.upo.pissir.occ.model.StatoTreno;
import com.upo.pissir.occ.model.Tratta;
import com.upo.pissir.occ.model.Transito;
import com.upo.pissir.occ.model.Treno;
import com.upo.pissir.occ.mqtt.MqttGateway;
import com.upo.pissir.occ.repository.CollegamentoRepository;
import com.upo.pissir.occ.repository.StazioneRepository;
import com.upo.pissir.occ.repository.TrattaRepository;
import com.upo.pissir.occ.repository.TransitoRepository;
import com.upo.pissir.occ.repository.TrenoRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Traffic Logic Engine: fornisce alle stazioni la prossima fermata di ogni treno (dalle tratte
 * memorizzate), aggiorna la posizione dei convogli a partire dai transiti, calcola ritardi e previsioni
 * e genera l'allarme "treno fermo tra due stazioni".
 *
 * <p>Tutti i metodi che modificano lo stato vanno invocati tramite {@link StateExecutor}.
 */
@Service
public class TrafficLogicEngine {

    private static final Logger log = LoggerFactory.getLogger(TrafficLogicEngine.class);

    private final TrenoRepository treni;
    private final StazioneRepository stazioni;
    private final TrattaRepository tratte;
    private final CollegamentoRepository collegamenti;
    private final TransitoRepository transiti;
    private final MqttGateway mqtt;
    private final AlertService alert;
    private final LiveEventBus live;
    private final StateExecutor executor;
    private final OccProperties.Simulazione sim;
    private final OccProperties.Monitoraggio monitor;

    public TrafficLogicEngine(TrenoRepository treni, StazioneRepository stazioni, TrattaRepository tratte,
                              CollegamentoRepository collegamenti, TransitoRepository transiti, MqttGateway mqtt,
                              AlertService alert, LiveEventBus live, StateExecutor executor, OccProperties props) {
        this.treni = treni;
        this.stazioni = stazioni;
        this.tratte = tratte;
        this.collegamenti = collegamenti;
        this.transiti = transiti;
        this.mqtt = mqtt;
        this.alert = alert;
        this.live = live;
        this.executor = executor;
        this.sim = props.simulazione();
        this.monitor = props.monitoraggio();
    }

    // =====================================================================================  registrazione treni

    /** Un treno appena avviato chiede da dove parte il suo servizio. */
    public void suRegistrazione(TrainRegistration reg) {
        String codice = reg.codiceTreno();
        Treno treno = trenoOCrea(codice);
        Optional<Tratta> tratta = tratte.findByCodiceTreno(codice);
        long ora = System.currentTimeMillis();

        if (tratta.isEmpty() || treno.getStato() == StatoTreno.SOPPRESSO) {
            String motivo = tratta.isEmpty() ? "nessuna tratta configurata per il convoglio" : "treno soppresso";
            inviaAlTreno(codice, new TrainCommand(Comando.NON_ASSEGNATO, null, null, 0, null, motivo, ora));
            return;
        }
        Stazione origine = tratta.get().getFermate().getFirst();
        treno.azzeraPosizione();
        treno.setStazioneAttuale(origine);
        treno.setDirezione(Direzione.ANDATA);
        treno.setStato(StatoTreno.IN_STAZIONE);
        treno.setRitardoMinuti(0);
        treno.setRitardoNotificato(0);
        treno.setUltimoMessaggio("In servizio: partenza da " + origine.getNomeVisualizzato());
        inviaAlTreno(codice, new TrainCommand(Comando.ASSEGNAZIONE, origine.getNome(), null, 0, Direzione.ANDATA,
                tratta.get().getNome(), ora));
        live.pubblica("treno", "INFO", "Treno " + codice + " in servizio da " + origine.getNomeVisualizzato(), origine.getNome(), codice);
        log.info("Treno {} registrato, partenza da {}", codice, origine.getNome());
    }

    // =====================================================================================  prossima stazione

    /** Richiesta della stazione: dove deve andare il treno che ha in sosta? */
    public void suRichiestaProssimaStazione(NextStationRequest req) {
        NextStationResponse risposta = calcolaRisposta(req);
        mqtt.pubblica(Topics.risposteStazione(req.stazione()), risposta, 1);

        treni.findByCodiceTreno(req.codiceTreno()).ifPresent(t -> {
            Optional<Stazione> st = stazioni.findByNome(req.stazione());
            st.ifPresent(t::setStazioneAttuale);
            t.setDirezione(req.direzione());
            switch (risposta.esito()) {
                case Esito.OK -> {
                    stazioni.findByNome(risposta.prossimaStazione()).ifPresent(t::setProssimaStazione);
                    t.setTempoTrattaMin(risposta.tempoPercorrenzaMin());
                    if (t.getStato() != StatoTreno.IN_VIAGGIO) t.setStato(StatoTreno.IN_STAZIONE);
                    t.setUltimoMessaggio("Via libera verso " + t.getProssimaStazione().getNomeVisualizzato());
                }
                case Esito.SOPPRESSO -> { }
                default -> {
                    t.setStato(StatoTreno.CAPOLINEA);
                    t.setProssimaStazione(null);
                    t.setUltimoMessaggio(risposta.messaggio());
                    live.pubblica("treno", "INFO", "Treno " + t.getCodiceTreno() + " al capolinea "
                            + st.map(Stazione::getNomeVisualizzato).orElse(req.stazione()), req.stazione(), t.getCodiceTreno());
                }
            }
        });
    }

    NextStationResponse calcolaRisposta(NextStationRequest req) {
        String codice = req.codiceTreno();
        Optional<Treno> treno = treni.findByCodiceTreno(codice);
        if (treno.isPresent() && treno.get().getStato() == StatoTreno.SOPPRESSO) {
            return risposta(req, Esito.SOPPRESSO, null, 0, "Treno soppresso dalla centrale");
        }
        Optional<Tratta> tratta = tratte.findByCodiceTreno(codice);
        if (tratta.isEmpty()) {
            return risposta(req, Esito.SCONOSCIUTO, null, 0, "Nessuna tratta configurata per " + codice);
        }
        List<Stazione> fermate = RoutePlanner.fermate(tratta.get(), req.direzione());
        int i = RoutePlanner.indice(fermate, req.stazione());
        if (i < 0) {
            return risposta(req, Esito.FUORI_ROTTA, null, 0, "Stazione non prevista dalla tratta (modificata?): fine corsa");
        }
        if (i == fermate.size() - 1) {
            return risposta(req, Esito.CAPOLINEA, null, 0, "Capolinea della corsa di " + req.direzione().toLowerCase());
        }
        String prossima = fermate.get(i + 1).getNome();
        int tempo = RoutePlanner.tempo(collegamenti.findAll(), req.stazione(), prossima);
        return risposta(req, Esito.OK, prossima, tempo, null);
    }

    private static NextStationResponse risposta(NextStationRequest r, String esito, String prossima, int tempo, String msg) {
        return new NextStationResponse(r.richiestaId(), r.codiceTreno(), r.stazione(), esito, prossima, tempo, r.direzione(), msg);
    }

    // =====================================================================================  transiti

    public void suTransito(TransitEvent ev) {
        if (transiti.existsByEventoId(ev.eventoId())) {
            log.debug("Transito duplicato {} ignorato", ev.eventoId());
            return;
        }
        Optional<Stazione> optStazione = stazioni.findByNome(ev.stazione());
        if (optStazione.isEmpty()) {
            log.warn("Transito da stazione sconosciuta '{}' scartato", ev.stazione());
            return;
        }
        Stazione stazione = optStazione.get();
        Treno treno = trenoOCrea(ev.codiceTreno());
        // si usa l'istante dell'evento, non quello di ricezione: i transiti dal buffer arrivano in ritardo
        Instant ts = Instant.ofEpochMilli(ev.timestamp());
        long ms = sim.msPerMinuto();
        if (ev.direzione() != null) treno.setDirezione(ev.direzione());

        if (TipoTransito.INGRESSO.equals(ev.tipo())) {
            if (treno.getArrivoPrevisto() != null && stazione.equals(treno.getProssimaStazione())) {
                long ritardoMs = Duration.between(treno.getArrivoPrevisto(), ts).toMillis();
                if (ritardoMs > 0) treno.setRitardoMinuti(treno.getRitardoMinuti() + (int) Math.round((double) ritardoMs / ms));
            }
            treno.setStazioneAttuale(stazione);
            treno.setProssimaStazione(null);
            treno.setArrivoPrevisto(null);
            treno.setIngressoStazione(ts);
            treno.setProgresso(0);
            treno.setStato(StatoTreno.IN_STAZIONE);
            treno.setUltimoMessaggio("Arrivato a " + stazione.getNomeVisualizzato());
            alert.chiudi("TRENO_FERMO:" + treno.getCodiceTreno());
        } else {
            boolean origine = isOrigineCorsa(treno, stazione);
            if (origine) {
                treno.setInizioCorsa(ts);
                treno.setRitardoMinuti(0);
                treno.setRitardoNotificato(0);
            } else if (treno.getIngressoStazione() != null) {
                long sostaExtraMs = Duration.between(treno.getIngressoStazione(), ts).toMillis() - sim.sostaMinuti() * ms;
                if (sostaExtraMs > ms) treno.setRitardoMinuti(treno.getRitardoMinuti() + (int) Math.round((double) sostaExtraMs / ms));
            }
            if (treno.getProssimaStazione() == null) prossimaDaTratta(treno, stazione);
            treno.setStazionePrecedente(stazione);
            treno.setStazioneAttuale(null);
            treno.setPartenzaEffettiva(ts);
            treno.setIngressoStazione(null);
            treno.setArrivoPrevisto(ts.plusMillis(treno.getTempoTrattaMin() * ms));
            treno.setProgresso(0);
            treno.setStato(StatoTreno.IN_VIAGGIO);
            treno.setUltimoMessaggio("In viaggio verso " + (treno.getProssimaStazione() != null
                    ? treno.getProssimaStazione().getNomeVisualizzato() : "destinazione"));
        }

        Transito t = new Transito(ev.eventoId(), treno.getCodiceTreno(), stazione.getNome(), ev.tipo(), ev.direzione(), ts, ev.differito());
        t.setRitardoMinuti(treno.getRitardoMinuti());
        transiti.save(t);
        notificaRitardo(treno);

        String verbo = TipoTransito.INGRESSO.equals(ev.tipo()) ? "arrivato a" : "partito da";
        live.pubblica("transito", ev.differito() ? "MEDIO" : "INFO",
                "Treno " + treno.getCodiceTreno() + " " + verbo + " " + stazione.getNomeVisualizzato()
                        + (treno.getRitardoMinuti() > 0 ? " (+" + treno.getRitardoMinuti() + " min)" : "")
                        + (ev.differito() ? " [dal buffer locale]" : ""),
                stazione.getNome(), treno.getCodiceTreno());
    }

    private boolean isOrigineCorsa(Treno treno, Stazione stazione) {
        return tratte.findByCodiceTreno(treno.getCodiceTreno())
                .map(tr -> RoutePlanner.indice(RoutePlanner.fermate(tr, treno.getDirezione()), stazione.getNome()) == 0)
                .orElse(false);
    }

    /** Fallback se la risposta "prossima stazione" non è stata osservata (es. centrale riavviata). */
    private void prossimaDaTratta(Treno treno, Stazione stazione) {
        tratte.findByCodiceTreno(treno.getCodiceTreno()).ifPresent(tr -> {
            List<Stazione> f = RoutePlanner.fermate(tr, treno.getDirezione());
            int i = RoutePlanner.indice(f, stazione.getNome());
            if (i >= 0 && i + 1 < f.size()) {
                treno.setProssimaStazione(f.get(i + 1));
                treno.setTempoTrattaMin(RoutePlanner.tempo(collegamenti.findAll(), stazione.getNome(), f.get(i + 1).getNome()));
            }
        });
    }

    /** Comunica al treno le variazioni significative di ritardo. */
    private void notificaRitardo(Treno treno) {
        int delta = treno.getRitardoMinuti() - treno.getRitardoNotificato();
        if (Math.abs(delta) < monitor.sogliaAvvisoRitardoMin()) return;
        treno.setRitardoNotificato(treno.getRitardoMinuti());
        inviaAlTreno(treno.getCodiceTreno(), new TrainCommand(Comando.AVVISO, null, null, 0, treno.getDirezione(),
                "Ritardo attuale: " + treno.getRitardoMinuti() + " min", System.currentTimeMillis()));
        if (treno.getRitardoMinuti() >= 10) {
            live.pubblica("treno", "MEDIO", "Treno " + treno.getCodiceTreno() + " in ritardo di " + treno.getRitardoMinuti() + " min",
                    null, treno.getCodiceTreno());
        }
    }

    // =====================================================================================  telemetria

    public void suTelemetria(TrainTelemetry tel) {
        treni.findByCodiceTreno(tel.codiceTreno()).ifPresent(t -> {
            t.setUltimaTelemetria(Instant.ofEpochMilli(tel.timestamp()));
            t.setStatoTelemetria(tel.stato());
            if (t.getStato() == StatoTreno.IN_VIAGGIO) t.setProgresso(tel.progresso());
            if ("IN_ATTESA".equals(tel.stato()) && t.getStato() == StatoTreno.IN_STAZIONE) {
                t.setStato(StatoTreno.IN_ATTESA);
                t.setUltimoMessaggio("Trattenuto in stazione per guasto");
                live.pubblica("treno", "MEDIO", "Treno " + t.getCodiceTreno() + " trattenuto a "
                        + (t.getStazioneAttuale() != null ? t.getStazioneAttuale().getNomeVisualizzato() : "?"), null, t.getCodiceTreno());
            }
        });
    }

    // =====================================================================================  controllo periodico

    /**
     * Alerting: un treno in viaggio che supera l'orario d'arrivo previsto oltre la tolleranza è
     * considerato fermo tra due stazioni.
     */
    @Scheduled(fixedRate = 2000, initialDelay = 5000)
    void programmaControlloTreni() {
        executor.submit("controllo treni fermi", this::controllaTreniFermi);
    }

    void controllaTreniFermi() {
        Instant ora = Instant.now();
        long ms = sim.msPerMinuto();
        for (Treno t : treni.findByStato(StatoTreno.IN_VIAGGIO)) {
            if (t.getArrivoPrevisto() == null) continue;
            long tolleranzaMin = Math.max(monitor.tolleranzaFermoMinimaMin(),
                    t.getTempoTrattaMin() * monitor.tolleranzaFermoPercento() / 100L);
            long oltreMin = Duration.between(t.getArrivoPrevisto(), ora).toMillis() / ms;
            if (oltreMin > tolleranzaMin) {
                String tratta = nome(t.getStazionePrecedente()) + " e " + nome(t.getProssimaStazione());
                alert.apri("TRENO_FERMO:" + t.getCodiceTreno(), "TRENO_FERMO", LivelloAllarme.CRITICO,
                        "Treno " + t.getCodiceTreno() + " fermo tra " + tratta + ": " + oltreMin + " min oltre l'arrivo previsto",
                        t.getStazionePrecedente() != null ? t.getStazionePrecedente().getNome() : null, t.getCodiceTreno());
            }
        }
    }

    // =====================================================================================  azioni amministratore

    public Treno sopprimi(String codice, String utente) {
        Treno t = treni.findByCodiceTreno(codice).orElseThrow(() -> new IllegalArgumentException("Treno " + codice + " non trovato"));
        if (t.getStato() == StatoTreno.IN_VIAGGIO) {
            throw new IllegalStateException("Il treno " + codice + " è in viaggio: si può sopprimere solo un treno fermo in stazione.");
        }
        if (t.getStato() == StatoTreno.SOPPRESSO) return t;
        t.setStato(StatoTreno.SOPPRESSO);
        t.setUltimoMessaggio("Soppresso da " + utente);
        inviaAlTreno(codice, new TrainCommand(Comando.SOPPRESSO, null, null, 0, t.getDirezione(),
                "Soppressione disposta dalla centrale operativa", System.currentTimeMillis()));
        alert.chiudi("TRENO_FERMO:" + codice);
        live.pubblica("treno", "MEDIO", "Treno " + codice + " soppresso da " + utente, null, codice);
        return t;
    }

    public Treno riattiva(String codice, String utente) {
        Treno t = treni.findByCodiceTreno(codice).orElseThrow(() -> new IllegalArgumentException("Treno " + codice + " non trovato"));
        if (t.getStato() != StatoTreno.SOPPRESSO) throw new IllegalStateException("Il treno " + codice + " non è soppresso.");
        t.setStato(StatoTreno.NON_ATTIVO);
        t.azzeraPosizione();
        t.setStazioneAttuale(null);
        t.setUltimoMessaggio("Riattivato da " + utente + ": rientro al punto di origine");
        live.pubblica("treno", "INFO", "Treno " + codice + " riattivato da " + utente, null, codice);
        return t;
    }

    // =====================================================================================  supporto

    public List<Collegamento> rete() { return collegamenti.findAll(); }

    private Treno trenoOCrea(String codice) {
        return treni.findByCodiceTreno(codice).orElseGet(() -> treni.save(new Treno(codice)));
    }

    private void inviaAlTreno(String codice, TrainCommand cmd) {
        mqtt.pubblica(Topics.comandiTreno(codice), cmd, 1);
    }

    private static String nome(Stazione s) { return s == null ? "?" : s.getNomeVisualizzato(); }
}
