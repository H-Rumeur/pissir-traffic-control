package com.upo.pissir.common;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Configurazione dei processi edge. Ogni chiave si legge, in ordine, da:
 * proprietà di sistema (-Dmqtt.url=...), variabile d'ambiente (MQTT_URL), valore di default.
 */
public final class EdgeConfig {

    private EdgeConfig() {}

    public static String get(String chiave, String predefinito) {
        String v = System.getProperty(chiave);
        if (v == null || v.isBlank()) v = System.getenv(chiave.toUpperCase().replace('.', '_').replace('-', '_'));
        return (v == null || v.isBlank()) ? predefinito : v.trim();
    }

    /** Converte argomenti nella forma --chiave=valore in una mappa (chiave senza trattini). */
    public static Map<String, String> argomenti(String[] args) {
        Map<String, String> mappa = new HashMap<>();
        for (String a : args) {
            if (!a.startsWith("--")) continue;
            int uguale = a.indexOf('=');
            if (uguale < 0) mappa.put(a.substring(2), "true");
            else mappa.put(a.substring(2, uguale), a.substring(uguale + 1));
        }
        return mappa;
    }

    public static String mqttUrl() { return get("mqtt.url", "ssl://localhost:8883"); }

    public static String mqttCa() {
        String esplicito = get("mqtt.ca", null);
        return esplicito != null ? esplicito : cercaVersoLAlto("infra/certs/ca.crt");
    }

    /**
     * Opzioni di connessione al broker. Le credenziali di default corrispondono agli utenti di
     * sviluppo definiti in infra/mosquitto (sovrascrivibili con MQTT_USER / MQTT_PASSWORD).
     */
    public static MqttConnector.Opzioni opzioniMqtt(String utenteDefault, String passwordDefault) {
        return MqttConnector.Opzioni.da(mqttUrl(), mqttCa(),
                get("mqtt.user", utenteDefault), get("mqtt.password", passwordDefault));
    }

    /** Millisecondi reali corrispondenti a un minuto simulato (default 1000: 1 min = 1 s). */
    public static long msPerMinuto() { return Long.parseLong(get("sim.ms-per-minuto", "1000")); }

    public static Path dataDir() { return Path.of(get("data.dir", "data")); }

    /**
     * Cerca un file risalendo dalla working directory: permette di lanciare i processi sia dalla
     * radice del progetto sia dalla cartella del modulo.
     */
    static String cercaVersoLAlto(String relativo) {
        Path dir = Path.of("").toAbsolutePath();
        for (int i = 0; i < 4 && dir != null; i++, dir = dir.getParent()) {
            Path candidato = dir.resolve(relativo);
            if (Files.isRegularFile(candidato)) return candidato.toString();
        }
        return null;
    }
}
