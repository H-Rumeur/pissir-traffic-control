package com.upo.pissir.station;

import com.upo.pissir.common.Json;
import com.upo.pissir.common.Log;
import com.upo.pissir.common.Messages.Heartbeat;
import com.upo.pissir.common.Messages.SensorEvent;
import com.upo.pissir.common.Messages.SensorTrigger;
import com.upo.pissir.common.Messages.StatoNodo;
import com.upo.pissir.common.Messages.TipoTransito;
import com.upo.pissir.common.MqttConnector;
import com.upo.pissir.common.Topics;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttException;

import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Sensore di binario (RFID / fotocellula) di una stazione: {@code in} rileva l'ingresso dei treni,
 * {@code out} l'uscita. È un micro-servizio autonomo con un proprio client MQTT: riceve il "passaggio"
 * del treno sul topic trigger, lo converte in un evento per la stazione e ne dimostra la vitalità con
 * un heartbeat periodico.
 */
public class SensorNode {

    static final long PERIODO_HEARTBEAT_MS = 2000;

    private final String stazione;
    private final String posizione; // in | out
    private final String id;
    private final MqttConnector.Opzioni opzioni;
    private final ScheduledExecutorService scheduler;
    private MqttClient client;

    /** false = sensore guasto: non rileva i treni e non invia heartbeat (fail-stop). */
    private volatile boolean funzionante = true;

    public SensorNode(String stazione, String posizione, MqttConnector.Opzioni opzioni) {
        this.stazione = stazione;
        this.posizione = posizione;
        this.id = "SNS-" + stazione.toUpperCase() + "-" + posizione.toUpperCase();
        this.opzioni = opzioni;
        this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, id));
    }

    public void avvia() throws MqttException {
        client = MqttConnector.crea("sensore-" + stazione + "-" + posizione, opzioni);
        MqttConnector.connettiConRetry(client, opzioni, id);
        client.subscribe(Topics.triggerSensore(stazione, posizione), 1,
                (topic, msg) -> scheduler.execute(() -> rileva(Json.parse(msg.getPayload(), SensorTrigger.class))));
        scheduler.scheduleAtFixedRate(this::heartbeat, 0, PERIODO_HEARTBEAT_MS, TimeUnit.MILLISECONDS);
    }

    private void rileva(SensorTrigger trigger) {
        if (!funzionante) {
            Log.warn(id, "passaggio del treno " + trigger.codiceTreno() + " NON rilevato (sensore guasto)");
            return;
        }
        String tipo = Topics.SENSORE_IN.equals(posizione) ? TipoTransito.INGRESSO : TipoTransito.USCITA;
        SensorEvent evento = new SensorEvent(id, stazione, tipo, trigger.codiceTreno(), trigger.direzione(),
                System.currentTimeMillis());
        MqttConnector.pubblica(client, Topics.eventiSensore(stazione, posizione), evento, 1, false);
        Log.info(id, "rilevato " + tipo.toLowerCase() + " del treno " + trigger.codiceTreno());
    }

    private void heartbeat() {
        if (!funzionante) return;
        Heartbeat hb = new Heartbeat(id, StatoNodo.OK, Map.of(), System.currentTimeMillis());
        MqttConnector.pubblica(client, Topics.heartbeatSensore(stazione, posizione), hb, 0, false);
    }

    public void guasta() {
        funzionante = false;
        Log.warn(id, "sensore messo fuori servizio (simulazione guasto)");
    }

    public void ripara() {
        if (!funzionante) Log.info(id, "sensore ripristinato");
        funzionante = true;
    }

    public boolean isFunzionante() { return funzionante; }

    public String getPosizione() { return posizione; }

    public void ferma() {
        scheduler.shutdownNow();
        try {
            if (client != null && client.isConnected()) client.disconnect();
        } catch (MqttException ignored) {
            // chiusura: nulla da fare
        }
    }
}
