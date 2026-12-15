package com.upo.pissir.occ.mqtt;

import com.upo.pissir.common.EdgeConfig;
import com.upo.pissir.common.MqttConnector;
import com.upo.pissir.occ.config.OccProperties;
import jakarta.annotation.PreDestroy;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.MqttTopic;
import org.eclipse.paho.client.mqttv3.persist.MqttDefaultFilePersistence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * Unico punto di contatto della centrale con il broker. Sessione persistente (cleanSession=false):
 * i messaggi QoS 1 pubblicati dalle stazioni mentre la centrale è ferma vengono consegnati alla
 * riconnessione. Le sottoscrizioni sono registrate dall'Ingestion Service.
 */
@Component
public class MqttGateway {

    private static final Logger log = LoggerFactory.getLogger(MqttGateway.class);

    private final OccProperties.Mqtt config;
    private final Map<String, Sottoscrizione> sottoscrizioni = new ConcurrentHashMap<>();
    private volatile MqttClient client;
    private volatile MqttConnector.Opzioni opzioni;

    private record Sottoscrizione(int qos, BiConsumer<String, byte[]> gestore) {}

    public MqttGateway(OccProperties props) {
        this.config = props.mqtt();
    }

    public void sottoscrivi(String filtro, int qos, BiConsumer<String, byte[]> gestore) {
        sottoscrizioni.put(filtro, new Sottoscrizione(qos, gestore));
    }

    /** La connessione avviene in background: la web app resta disponibile anche se il broker è giù. */
    @EventListener(ApplicationReadyEvent.class)
    public void avvia() {
        Thread t = new Thread(this::connetti, "occ-mqtt-connect");
        t.setDaemon(true);
        t.start();
    }

    private void connetti() {
        try {
            String ca = config.ca() == null || config.ca().isBlank() ? EdgeConfig.mqttCa() : config.ca();
            opzioni = MqttConnector.Opzioni.da(config.url(), ca, config.username(), config.password())
                    .sessionePersistente();
            client = MqttConnector.crea(config.clientId(), opzioni,
                    new MqttDefaultFilePersistence(Path.of(System.getProperty("java.io.tmpdir"), "occ-mqtt").toString()));
            client.setTimeToWait(5000);
            client.setCallback(new MqttCallbackExtended() {
                @Override public void connectComplete(boolean reconnect, String serverURI) {
                    log.info("{} al broker {}", reconnect ? "Riconnesso" : "Connesso", serverURI);
                    // fuori dal thread di callback di Paho: subscribe() è bloccante
                    new Thread(MqttGateway.this::registraSottoscrizioni, "occ-mqtt-subscribe").start();
                }
                @Override public void connectionLost(Throwable cause) {
                    log.warn("Connessione al broker persa: {} (riconnessione automatica)", cause.getMessage());
                }
                /*
                 * Tutti i messaggi passano da qui, anche quelli accodati dal broker durante un'assenza
                 * della centrale (sessione persistente) e consegnati subito alla riconnessione, prima
                 * ancora che le sottoscrizioni vengano rinnovate.
                 */
                @Override public void messageArrived(String topic, MqttMessage message) {
                    sottoscrizioni.forEach((filtro, s) -> {
                        if (MqttTopic.isMatched(filtro, topic)) s.gestore().accept(topic, message.getPayload());
                    });
                }
                @Override public void deliveryComplete(IMqttDeliveryToken token) { }
            });
            MqttConnector.connettiConRetry(client, opzioni, "OCC");
        } catch (Exception e) {
            log.error("Impossibile inizializzare il client MQTT: {}", e.getMessage(), e);
        }
    }

    private void registraSottoscrizioni() {
        sottoscrizioni.forEach((filtro, s) -> {
            try {
                client.subscribe(filtro, s.qos());
            } catch (MqttException e) {
                log.error("Sottoscrizione a {} fallita: {}", filtro, e.getMessage());
            }
        });
        log.info("Sottoscritti {} topic", sottoscrizioni.size());
    }

    public boolean pubblica(String topic, Object payload, int qos) {
        boolean ok = MqttConnector.pubblica(client, topic, payload, qos, false);
        if (!ok) log.warn("Pubblicazione su {} non riuscita (broker non connesso)", topic);
        return ok;
    }

    public boolean isConnesso() {
        return client != null && client.isConnected();
    }

    @PreDestroy
    void chiudi() {
        try {
            if (client != null && client.isConnected()) client.disconnect();
        } catch (MqttException ignored) {
            // arresto
        }
    }
}
