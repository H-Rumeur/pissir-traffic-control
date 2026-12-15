package com.upo.pissir.occ.alert;

import com.upo.pissir.common.Messages.Alert;
import com.upo.pissir.common.Topics;
import com.upo.pissir.occ.core.LiveEventBus;
import com.upo.pissir.occ.model.Allarme;
import com.upo.pissir.occ.model.LivelloAllarme;
import com.upo.pissir.occ.mqtt.MqttGateway;
import com.upo.pissir.occ.repository.AllarmeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * Alerting: apertura e chiusura degli allarmi. Ogni allarme è identificato da una chiave che
 * rappresenta la condizione anomala: finché la condizione persiste non vengono creati duplicati.
 * Gli allarmi sono pubblicati anche sul topic MQTT {@code ferrovia/allarmi}.
 */
@Service
public class AlertService {

    private static final Logger log = LoggerFactory.getLogger(AlertService.class);

    private final AllarmeRepository allarmi;
    private final MqttGateway mqtt;
    private final LiveEventBus live;

    public AlertService(AllarmeRepository allarmi, MqttGateway mqtt, LiveEventBus live) {
        this.allarmi = allarmi;
        this.mqtt = mqtt;
        this.live = live;
    }

    public Allarme apri(String chiave, String tipo, LivelloAllarme livello, String messaggio, String stazione, String treno) {
        return allarmi.findFirstByChiaveAndAttivoTrue(chiave).orElseGet(() -> {
            Allarme a = allarmi.save(new Allarme(chiave, tipo, livello, messaggio, stazione, treno));
            log.warn("ALLARME [{}] {}", livello, messaggio);
            mqtt.pubblica(Topics.allarmi(), new Alert(a.getId(), tipo, livello.name(), messaggio, stazione, treno,
                    a.getCreatoIl().toEpochMilli()), 1);
            live.pubblica("allarme", livello.name(), messaggio, stazione, treno);
            return a;
        });
    }

    /** Chiude l'allarme associato alla condizione, se attivo (condizione rientrata). */
    public void chiudi(String chiave) {
        allarmi.findFirstByChiaveAndAttivoTrue(chiave).ifPresent(a -> {
            a.setAttivo(false);
            a.setChiusoIl(Instant.now());
            live.pubblica("allarme-chiuso", "INFO", "Rientrato: " + a.getMessaggio(), a.getStazione(), a.getCodiceTreno());
        });
    }

    public Allarme prendiInCarico(long id, String utente) {
        Allarme a = allarmi.findById(id).orElseThrow(() -> new IllegalArgumentException("Allarme non trovato"));
        if (a.getPresoInCaricoDa() == null) {
            a.setPresoInCaricoDa(utente);
            a.setPresoInCaricoIl(Instant.now());
            live.pubblica("allarme", "INFO", "Allarme preso in carico da " + utente, a.getStazione(), a.getCodiceTreno());
        }
        return a;
    }
}
