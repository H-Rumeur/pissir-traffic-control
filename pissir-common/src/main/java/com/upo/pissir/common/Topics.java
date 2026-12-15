package com.upo.pissir.common;

/**
 * Albero dei topic MQTT del sistema. Unica fonte di verità: OCC, stazioni,
 * sensori e treni costruiscono i topic solo tramite questi metodi.
 *
 * <pre>
 * ferrovia/
 * ├── treni/registrazione                          treno   → OCC       (QoS 1)
 * ├── treni/{treno}/telemetria                     treno   → OCC       (QoS 0)
 * ├── treni/{treno}/comandi                        stazione/OCC → treno (QoS 1)
 * ├── stazioni/{st}/sensori/{in|out}/trigger       treno   → sensore   (QoS 1)
 * ├── stazioni/{st}/sensori/{in|out}/eventi        sensore → stazione  (QoS 1)
 * ├── stazioni/{st}/sensori/{in|out}/heartbeat     sensore → stazione  (QoS 0)
 * ├── stazioni/{st}/partenze                       treno   → stazione  (QoS 1)
 * ├── stazioni/{st}/transiti                       stazione → OCC      (QoS 1)
 * ├── stazioni/{st}/heartbeat                      stazione → OCC      (QoS 0, retained LWT)
 * ├── stazioni/{st}/guasti                         stazione → OCC      (QoS 1)
 * ├── stazioni/{st}/comandi                        OCC → stazione      (QoS 1)
 * ├── stazioni/{st}/risposte                       OCC → stazione      (QoS 1)
 * ├── occ/richieste/prossima-stazione              stazione → OCC      (QoS 1)
 * └── allarmi                                      OCC → tutti         (QoS 1)
 * </pre>
 */
public final class Topics {

    public static final String ROOT = "ferrovia";

    public static final String SENSORE_IN = "in";
    public static final String SENSORE_OUT = "out";

    private Topics() {}

    // ---------- treni ----------
    public static String registrazioneTreni() { return ROOT + "/treni/registrazione"; }
    public static String telemetria(String treno) { return ROOT + "/treni/" + treno + "/telemetria"; }
    public static String comandiTreno(String treno) { return ROOT + "/treni/" + treno + "/comandi"; }

    // ---------- sensori ----------
    public static String triggerSensore(String stazione, String sensore) { return sensori(stazione, sensore) + "/trigger"; }
    public static String eventiSensore(String stazione, String sensore) { return sensori(stazione, sensore) + "/eventi"; }
    public static String heartbeatSensore(String stazione, String sensore) { return sensori(stazione, sensore) + "/heartbeat"; }

    // ---------- stazioni ----------
    public static String partenze(String stazione) { return stazione(stazione) + "/partenze"; }
    public static String transiti(String stazione) { return stazione(stazione) + "/transiti"; }
    public static String heartbeatStazione(String stazione) { return stazione(stazione) + "/heartbeat"; }
    public static String guastiStazione(String stazione) { return stazione(stazione) + "/guasti"; }
    public static String comandiStazione(String stazione) { return stazione(stazione) + "/comandi"; }
    public static String risposteStazione(String stazione) { return stazione(stazione) + "/risposte"; }

    // ---------- centrale ----------
    public static String richiesteProssimaStazione() { return ROOT + "/occ/richieste/prossima-stazione"; }
    public static String allarmi() { return ROOT + "/allarmi"; }

    // ---------- filtri con wildcard (sottoscrizioni della centrale) ----------
    public static final String TUTTI_TRANSITI = ROOT + "/stazioni/+/transiti";
    public static final String TUTTI_HEARTBEAT_STAZIONI = ROOT + "/stazioni/+/heartbeat";
    public static final String TUTTI_GUASTI = ROOT + "/stazioni/+/guasti";
    public static final String TUTTE_TELEMETRIE = ROOT + "/treni/+/telemetria";

    /** Estrae il segmento in posizione {@code index} (ferrovia=0). */
    public static String segmento(String topic, int index) {
        String[] parti = topic.split("/");
        return index < parti.length ? parti[index] : null;
    }

    private static String stazione(String stazione) { return ROOT + "/stazioni/" + stazione; }

    private static String sensori(String stazione, String sensore) { return stazione(stazione) + "/sensori/" + sensore; }
}
