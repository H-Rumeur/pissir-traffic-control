package com.upo.pissir.occ.mqtt;

import com.upo.pissir.common.Json;
import com.upo.pissir.common.Messages.FaultReport;
import com.upo.pissir.common.Messages.Heartbeat;
import com.upo.pissir.common.Messages.NextStationRequest;
import com.upo.pissir.common.Messages.TipoTransito;
import com.upo.pissir.common.Messages.TrainRegistration;
import com.upo.pissir.common.Messages.TrainTelemetry;
import com.upo.pissir.common.Messages.TransitEvent;
import com.upo.pissir.common.Topics;
import com.upo.pissir.occ.core.StateExecutor;
import com.upo.pissir.occ.fault.FaultManager;
import com.upo.pissir.occ.traffic.TrafficLogicEngine;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.function.BiConsumer;
import java.util.regex.Pattern;

/**
 * Ingestion Service: riceve i messaggi dal broker, li decodifica e li valida, poi li inoltra al servizio
 * competente sul thread di stato. I messaggi malformati vengono scartati con un log, senza interrompere
 * il flusso.
 */
@Service
public class IngestionService {

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);
    private static final Pattern CODICE_TRENO = Pattern.compile("[A-Z0-9]{2,12}");

    private final MqttGateway mqtt;
    private final StateExecutor executor;
    private final TrafficLogicEngine traffico;
    private final FaultManager guasti;

    public IngestionService(MqttGateway mqtt, StateExecutor executor, TrafficLogicEngine traffico, FaultManager guasti) {
        this.mqtt = mqtt;
        this.executor = executor;
        this.traffico = traffico;
        this.guasti = guasti;
    }

    @PostConstruct
    void registra() {
        mqtt.sottoscrivi(Topics.TUTTI_TRANSITI, 1, gestore("transito", TransitEvent.class, (topic, ev) -> {
            richiedi(ev.eventoId() != null && !ev.eventoId().isBlank(), "eventoId mancante");
            richiedi(TipoTransito.INGRESSO.equals(ev.tipo()) || TipoTransito.USCITA.equals(ev.tipo()), "tipo non valido: " + ev.tipo());
            richiedi(ev.stazione() != null && ev.stazione().equals(Topics.segmento(topic, 2)), "stazione del payload diversa dal topic");
            validaTreno(ev.codiceTreno());
            return () -> traffico.suTransito(ev);
        }));
        mqtt.sottoscrivi(Topics.TUTTI_HEARTBEAT_STAZIONI, 0, gestore("heartbeat", Heartbeat.class, (topic, hb) -> {
            richiedi(hb.stato() != null, "stato mancante");
            String stazione = Topics.segmento(topic, 2);
            return () -> guasti.suHeartbeat(stazione, hb);
        }));
        mqtt.sottoscrivi(Topics.TUTTI_GUASTI, 1, gestore("guasto", FaultReport.class, (topic, f) -> {
            richiedi(f.tipo() != null && !f.tipo().isBlank(), "tipo guasto mancante");
            richiedi(f.stazione() != null && f.stazione().equals(Topics.segmento(topic, 2)), "stazione del payload diversa dal topic");
            return () -> guasti.suSegnalazioneGuasto(f);
        }));
        mqtt.sottoscrivi(Topics.richiesteProssimaStazione(), 1, gestore("richiesta prossima stazione", NextStationRequest.class, (topic, r) -> {
            richiedi(r.richiestaId() != null && r.stazione() != null && r.direzione() != null, "campi obbligatori mancanti");
            validaTreno(r.codiceTreno());
            return () -> traffico.suRichiestaProssimaStazione(r);
        }));
        mqtt.sottoscrivi(Topics.registrazioneTreni(), 1, gestore("registrazione treno", TrainRegistration.class, (topic, r) -> {
            validaTreno(r.codiceTreno());
            return () -> traffico.suRegistrazione(r);
        }));
        mqtt.sottoscrivi(Topics.TUTTE_TELEMETRIE, 0, gestore("telemetria", TrainTelemetry.class, (topic, t) -> {
            validaTreno(t.codiceTreno());
            richiedi(t.progresso() >= 0 && t.progresso() <= 1, "progresso fuori intervallo");
            return () -> traffico.suTelemetria(t);
        }));
    }

    @FunctionalInterface
    private interface Validatore<T> {
        /** Valida il messaggio e restituisce l'azione da eseguire sul thread di stato. */
        Runnable valida(String topic, T messaggio);
    }

    private <T> BiConsumer<String, byte[]> gestore(String nome, Class<T> tipo, Validatore<T> validatore) {
        return (topic, payload) -> {
            try {
                T msg = Json.parse(payload, tipo);
                Runnable azione = validatore.valida(topic, msg);
                executor.submit(nome + " da " + topic, azione);
            } catch (IllegalArgumentException e) {
                log.warn("Messaggio {} scartato su {}: {}", nome, topic, e.getMessage());
            }
        };
    }

    private static void richiedi(boolean condizione, String errore) {
        if (!condizione) throw new IllegalArgumentException(errore);
    }

    private static void validaTreno(String codice) {
        richiedi(codice != null && CODICE_TRENO.matcher(codice).matches(), "codice treno non valido: " + codice);
    }
}
