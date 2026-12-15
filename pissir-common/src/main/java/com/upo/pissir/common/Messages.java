package com.upo.pissir.common;

import java.util.Map;

/**
 * Payload JSON scambiati sul broker. Tutti i timestamp sono epoch millis (UTC).
 * I tempi di percorrenza sono espressi in minuti simulati (vedi {@link EdgeConfig#msPerMinuto()}).
 */
public final class Messages {

    private Messages() {}

    // ------------------------------------------------------------------ tipi enumerati (stringhe su filo)

    public static final class TipoTransito {
        public static final String INGRESSO = "INGRESSO";
        public static final String USCITA = "USCITA";
        private TipoTransito() {}
    }

    public static final class Direzione {
        public static final String ANDATA = "ANDATA";
        public static final String RITORNO = "RITORNO";
        public static String inversa(String d) { return ANDATA.equals(d) ? RITORNO : ANDATA; }
        private Direzione() {}
    }

    public static final class StatoNodo {
        public static final String OPERATIVA = "OPERATIVA";
        public static final String DEGRADATA = "DEGRADATA";   // almeno un sensore silente
        public static final String GUASTA = "GUASTA";         // guasto permanente (binario, deragliamento...)
        public static final String OFFLINE = "OFFLINE";       // Last Will: connessione persa
        public static final String OK = "OK";
        public static final String KO = "KO";
        private StatoNodo() {}
    }

    /** Tipi di {@link TrainCommand}. */
    public static final class Comando {
        public static final String ASSEGNAZIONE = "ASSEGNAZIONE";           // OCC: stazione di partenza del servizio
        public static final String NON_ASSEGNATO = "NON_ASSEGNATO";         // OCC: nessuna tratta per il convoglio
        public static final String PROSSIMA_STAZIONE = "PROSSIMA_STAZIONE"; // stazione: via libera
        public static final String ATTENDI = "ATTENDI";                     // stazione: guasto, restare fermi
        public static final String CAPOLINEA = "CAPOLINEA";                 // stazione: fine corsa
        public static final String SOPPRESSO = "SOPPRESSO";                 // OCC/stazione: treno soppresso
        public static final String AVVISO = "AVVISO";                       // OCC: informazione (ritardo, guasto a valle)
        private Comando() {}
    }

    /** Tipi di {@link StationCommand}. */
    public static final class ComandoStazione {
        public static final String RIPRISTINO = "RIPRISTINO";         // guasto riparato dagli operatori
        public static final String SIMULA_GUASTO = "SIMULA_GUASTO";   // demo: inietta un guasto permanente
        private ComandoStazione() {}
    }

    public static final class Esito {
        public static final String OK = "OK";
        public static final String CAPOLINEA = "CAPOLINEA";
        public static final String SOPPRESSO = "SOPPRESSO";
        public static final String FUORI_ROTTA = "FUORI_ROTTA";
        public static final String SCONOSCIUTO = "SCONOSCIUTO";
        private Esito() {}
    }

    // ------------------------------------------------------------------ treno → sensore / stazione / OCC

    /** Il treno "si presenta" al sensore (equivalente del passaggio sul rilevatore RFID). */
    public record SensorTrigger(String codiceTreno, String direzione, long timestamp) {}

    /** Il treno fermo in stazione (origine o in attesa) chiede istruzioni alla stazione. */
    public record DepartureRequest(String codiceTreno, String direzione, long timestamp) {}

    /** All'avvio il treno si annuncia alla centrale per sapere da dove parte il servizio. */
    public record TrainRegistration(String codiceTreno, long timestamp) {}

    /** "Ping GPS" periodico durante la marcia. progresso in [0,1] sulla tratta corrente. */
    public record TrainTelemetry(String codiceTreno, String stato, String stazionePrecedente,
                                 String prossimaStazione, double progresso, long timestamp) {}

    // ------------------------------------------------------------------ sensore → stazione

    public record SensorEvent(String sensoreId, String stazione, String tipo, String codiceTreno,
                              String direzione, long timestamp) {}

    // ------------------------------------------------------------------ heartbeat (sensore → stazione, stazione → OCC)

    /**
     * @param mittente  id del sensore o nome della stazione
     * @param stato     OPERATIVA / DEGRADATA / GUASTA / OFFLINE (stazione) oppure OK / KO (sensore)
     * @param dettagli  es. {"sensore.in":"OK","sensore.out":"KO","buffer":"3","treni":"FR9510"}
     */
    public record Heartbeat(String mittente, String stato, Map<String, String> dettagli, long timestamp) {}

    // ------------------------------------------------------------------ stazione → OCC

    /**
     * Transito rilevato. {@code eventoId} è un UUID generato dalla stazione: la centrale lo usa per
     * scartare i duplicati (consegna QoS 1 "at least once" + reinvio dal buffer locale).
     */
    public record TransitEvent(String eventoId, String stazione, String codiceTreno, String tipo,
                               String direzione, long timestamp, boolean differito) {}

    public record FaultReport(String stazione, String tipo, String descrizione, long timestamp) {}

    public record NextStationRequest(String richiestaId, String stazione, String codiceTreno,
                                     String direzione, long timestamp) {}

    // ------------------------------------------------------------------ OCC → stazione

    public record NextStationResponse(String richiestaId, String codiceTreno, String stazione, String esito,
                                      String prossimaStazione, int tempoPercorrenzaMin, String direzione,
                                      String messaggio) {}

    public record StationCommand(String tipo, String riferimento, String messaggio, long timestamp) {}

    // ------------------------------------------------------------------ stazione / OCC → treno

    public record TrainCommand(String tipo, String stazione, String prossimaStazione, int tempoPercorrenzaMin,
                               String direzione, String messaggio, long timestamp) {}

    // ------------------------------------------------------------------ OCC → tutti

    public record Alert(long id, String tipo, String livello, String messaggio, String stazione,
                        String codiceTreno, long timestamp) {}
}
