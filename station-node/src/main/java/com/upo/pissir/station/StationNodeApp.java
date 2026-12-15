package com.upo.pissir.station;

import com.upo.pissir.common.EdgeConfig;
import com.upo.pissir.common.Log;
import com.upo.pissir.common.MqttConnector;
import com.upo.pissir.common.Topics;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Avvio di un nodo stazione (un processo per stazione).
 *
 * <pre>
 *   java -jar station-node.jar --stazione=torino                 stazione + i suoi due sensori
 *   java -jar station-node.jar --stazione=torino --sensori=esterni   solo la stazione
 *   java -jar station-node.jar --stazione=torino --sensore=in        solo il sensore di ingresso
 * </pre>
 *
 * La console accetta comandi per simulare guasti (digitare "aiuto").
 */
public final class StationNodeApp {

    private static final List<SensorNode> sensori = new ArrayList<>();

    private StationNodeApp() {}

    public static void main(String[] args) throws Exception {
        Map<String, String> arg = EdgeConfig.argomenti(args);
        String stazione = arg.getOrDefault("stazione", EdgeConfig.get("stazione", null));
        if (stazione == null) {
            System.err.println("Uso: java -jar station-node.jar --stazione=<nome> [--sensori=esterni] [--sensore=in|out]");
            System.exit(1);
        }
        stazione = stazione.toLowerCase().trim();
        MqttConnector.Opzioni opzioni = EdgeConfig.opzioniMqtt("stazione", "stazione-pissir");

        if (arg.containsKey("sensore")) { // processo sensore autonomo
            SensorNode s = new SensorNode(stazione, arg.get("sensore"), opzioni);
            s.avvia();
            console(null, List.of(s));
            return;
        }

        StationNode nodo = new StationNode(stazione, opzioni);
        if (!"esterni".equals(arg.get("sensori"))) {
            sensori.add(new SensorNode(stazione, Topics.SENSORE_IN, opzioni));
            sensori.add(new SensorNode(stazione, Topics.SENSORE_OUT, opzioni));
            for (SensorNode s : sensori) s.avvia();
            nodo.setSuRipristino(() -> sensori.forEach(SensorNode::ripara));
        }
        nodo.avvia();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            sensori.forEach(SensorNode::ferma);
            nodo.ferma();
        }));
        console(nodo, sensori);
    }

    private static void console(StationNode nodo, List<SensorNode> sensori) throws Exception {
        String tag = "CONSOLE";
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        System.out.println("Digita 'aiuto' per l'elenco dei comandi di simulazione.");
        String riga;
        while ((riga = in.readLine()) != null) {
            String[] p = riga.trim().split("\\s+", 3);
            if (p[0].isEmpty()) continue;
            switch (p[0].toLowerCase()) {
                case "aiuto", "help" -> System.out.println("""
                        Comandi disponibili:
                          stato                          stato della stazione, dei sensori e dei treni presenti
                          guasto [TIPO] [descrizione]    guasto permanente (default GUASTO_BINARIO; es. DERAGLIAMENTO)
                          sensore in|out stop|start      simula il guasto / la riparazione di un sensore
                          offline <secondi>              simula la perdita del collegamento con la centrale
                          esci                           termina il processo (la centrale lo rileverà come guasto)""");
                case "stato" -> {
                    if (nodo != null) System.out.println(nodo.descriviStato());
                    sensori.forEach(s -> System.out.println("  sensore " + s.getPosizione() + ": " + (s.isFunzionante() ? "funzionante" : "GUASTO")));
                }
                case "guasto" -> {
                    if (nodo == null) break;
                    String tipo = p.length > 1 ? p[1].toUpperCase() : "GUASTO_BINARIO";
                    String descr = p.length > 2 ? p[2] : "Guasto segnalato dal personale di stazione";
                    nodo.accoda(() -> nodo.segnalaGuasto(tipo, descr));
                }
                case "sensore" -> {
                    if (p.length < 2) { System.out.println("Uso: sensore in|out stop|start"); break; }
                    String[] q = p.length > 2 ? new String[]{p[1], p[2]} : new String[]{p[1], "stop"};
                    sensori.stream().filter(s -> s.getPosizione().equalsIgnoreCase(q[0])).findFirst().ifPresentOrElse(
                            s -> { if ("start".equalsIgnoreCase(q[1])) s.ripara(); else s.guasta(); },
                            () -> System.out.println("Sensore non gestito da questo processo: " + q[0]));
                }
                case "offline" -> {
                    if (nodo == null) break;
                    int sec = p.length > 1 ? Integer.parseInt(p[1]) : 20;
                    nodo.simulaOffline(sec);
                }
                case "esci", "exit" -> {
                    Log.info(tag, "arresto del processo");
                    System.exit(0);
                }
                default -> System.out.println("Comando sconosciuto. Digita 'aiuto'.");
            }
        }
        // stdin chiuso (processo avviato in background): resta in esecuzione
        Thread.currentThread().join();
    }
}
