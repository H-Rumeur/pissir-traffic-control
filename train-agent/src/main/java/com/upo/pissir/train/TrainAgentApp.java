package com.upo.pissir.train;

import com.upo.pissir.common.EdgeConfig;
import com.upo.pissir.common.MqttConnector;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.Map;

/**
 * Avvio di un treno (un processo per convoglio):
 * <pre>  java -jar train-agent.jar --treno=FR9510</pre>
 * Il treno si annuncia alla centrale, che gli indica la stazione di partenza della sua tratta.
 */
public final class TrainAgentApp {

    private TrainAgentApp() {}

    public static void main(String[] args) throws Exception {
        Map<String, String> arg = EdgeConfig.argomenti(args);
        String codice = arg.getOrDefault("treno", EdgeConfig.get("treno", null));
        if (codice == null) {
            System.err.println("Uso: java -jar train-agent.jar --treno=<codice convoglio>");
            System.exit(1);
        }
        MqttConnector.Opzioni opzioni = EdgeConfig.opzioniMqtt("treno", "treno-pissir");
        TrainAgent treno = new TrainAgent(codice.toUpperCase().trim(), opzioni);
        treno.avvia();
        Runtime.getRuntime().addShutdownHook(new Thread(treno::ferma));

        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        System.out.println("Digita 'aiuto' per l'elenco dei comandi di simulazione.");
        String riga;
        while ((riga = in.readLine()) != null) {
            String[] p = riga.trim().split("\\s+");
            switch (p[0].toLowerCase()) {
                case "" -> { }
                case "aiuto", "help" -> System.out.println("""
                        Comandi disponibili:
                          stato             posizione e fase del treno
                          blocca            ferma il treno in linea (la centrale genera un allarme)
                          riparti           riprende la marcia
                          rallenta [x]      rallenta la prossima tratta (default x2)
                          esci              termina il processo""");
                case "stato" -> treno.descrivi();
                case "blocca" -> treno.blocca();
                case "riparti" -> treno.riparti();
                case "rallenta" -> treno.rallentaProssimaTratta(p.length > 1 ? Double.parseDouble(p[1]) : 2.0);
                case "esci", "exit" -> System.exit(0);
                default -> System.out.println("Comando sconosciuto. Digita 'aiuto'.");
            }
        }
        Thread.currentThread().join();
    }
}
