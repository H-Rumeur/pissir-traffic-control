package com.upo.pissir.common;

import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttClientPersistence;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;

/**
 * Crea client MQTT configurati in modo uniforme: TLS (CA privata del progetto), autenticazione
 * username/password, riconnessione automatica e Last Will opzionale.
 */
public final class MqttConnector {

    private MqttConnector() {}

    /** Parametri di connessione di un client. */
    public record Opzioni(String brokerUrl, String caFile, String username, String password,
                          boolean cleanSession, int keepAliveSec,
                          String willTopic, byte[] willPayload, boolean willRetained) {

        public static Opzioni da(String brokerUrl, String caFile, String username, String password) {
            return new Opzioni(brokerUrl, caFile, username, password, true, 10, null, null, false);
        }

        public Opzioni sessionePersistente() {
            return new Opzioni(brokerUrl, caFile, username, password, false, keepAliveSec, willTopic, willPayload, willRetained);
        }

        public Opzioni conLastWill(String topic, byte[] payload, boolean retained) {
            return new Opzioni(brokerUrl, caFile, username, password, cleanSession, keepAliveSec, topic, payload, retained);
        }
    }

    public static MqttClient crea(String clientId, Opzioni opzioni) throws MqttException {
        return crea(clientId, opzioni, new MemoryPersistence());
    }

    public static MqttClient crea(String clientId, Opzioni opzioni, MqttClientPersistence persistenza) throws MqttException {
        return new MqttClient(opzioni.brokerUrl(), clientId, persistenza);
    }

    public static MqttConnectOptions opzioniConnessione(Opzioni o) {
        MqttConnectOptions options = new MqttConnectOptions();
        options.setAutomaticReconnect(true);
        options.setCleanSession(o.cleanSession());
        options.setKeepAliveInterval(o.keepAliveSec());
        options.setConnectionTimeout(10);
        options.setMaxInflight(200);
        if (o.username() != null) {
            options.setUserName(o.username());
            options.setPassword(o.password() == null ? new char[0] : o.password().toCharArray());
        }
        if (o.willTopic() != null) {
            options.setWill(o.willTopic(), o.willPayload(), 1, o.willRetained());
        }
        if (o.brokerUrl().startsWith("ssl://")) {
            options.setSocketFactory(socketFactory(o.caFile()));
            options.setHttpsHostnameVerificationEnabled(true);
        }
        return options;
    }

    /**
     * Connessione iniziale bloccante con tentativi ripetuti: il broker potrebbe non essere ancora
     * disponibile all'avvio. Le disconnessioni successive sono gestite da Paho (automaticReconnect).
     */
    public static void connettiConRetry(MqttClient client, Opzioni opzioni, String componente) {
        MqttConnectOptions options = opzioniConnessione(opzioni);
        long attesa = 1000;
        while (true) {
            try {
                client.connect(options);
                Log.info(componente, "connesso al broker " + opzioni.brokerUrl() + " come '" + client.getClientId() + "'");
                return;
            } catch (MqttException e) {
                Log.warn(componente, "broker non raggiungibile (" + e.getMessage() + "), nuovo tentativo tra " + attesa / 1000 + " s");
                try {
                    Thread.sleep(attesa);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                }
                attesa = Math.min(attesa * 2, 10_000);
            }
        }
    }

    /** Pubblica un oggetto come JSON. @return false se il client non è connesso o la pubblicazione fallisce. */
    public static boolean pubblica(MqttClient client, String topic, Object payload, int qos, boolean retained) {
        if (client == null || !client.isConnected()) return false;
        try {
            MqttMessage msg = new MqttMessage(Json.toBytes(payload));
            msg.setQos(qos);
            msg.setRetained(retained);
            client.publish(topic, msg);
            return true;
        } catch (MqttException e) {
            return false;
        }
    }

    public static SSLSocketFactory socketFactory(String caFile) {
        if (caFile == null) {
            throw new IllegalStateException("Connessione TLS richiesta ma certificato CA non trovato: impostare MQTT_CA "
                    + "oppure generare i certificati con infra/genera-certificati.sh");
        }
        try (InputStream in = Files.newInputStream(Path.of(caFile))) {
            X509Certificate ca = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(in);
            KeyStore trustStore = KeyStore.getInstance(KeyStore.getDefaultType());
            trustStore.load(null, null);
            trustStore.setCertificateEntry("pissir-ca", ca);

            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(trustStore);
            SSLContext ctx = SSLContext.getInstance("TLSv1.2");
            ctx.init(null, tmf.getTrustManagers(), null);
            return ctx.getSocketFactory();
        } catch (Exception e) {
            throw new IllegalStateException("Impossibile inizializzare TLS con la CA " + caFile + ": " + e.getMessage(), e);
        }
    }
}
