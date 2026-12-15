package com.upo.pissir.station;

import com.fasterxml.jackson.core.type.TypeReference;
import com.upo.pissir.common.Json;
import com.upo.pissir.common.Log;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Buffer locale persistente (file JSON) dei messaggi destinati alla centrale che non è stato possibile
 * consegnare. Sopravvive anche al riavvio del processo stazione: i transiti non vanno persi.
 * L'ordine FIFO è preservato al momento del reinvio.
 */
public class LocalBuffer {

    /** Messaggio in attesa: topic di destinazione, payload JSON e QoS. */
    public record Voce(String topic, String payload, int qos) {}

    private final Path file;
    private final Deque<Voce> coda = new ArrayDeque<>();
    private final String componente;

    public LocalBuffer(Path file, String componente) {
        this.file = file;
        this.componente = componente;
        carica();
    }

    public synchronized void aggiungi(Voce voce) {
        coda.addLast(voce);
        salva();
    }

    public synchronized Voce primo() { return coda.peekFirst(); }

    public synchronized void rimuoviPrimo() {
        coda.pollFirst();
        salva();
    }

    public synchronized int dimensione() { return coda.size(); }

    public synchronized boolean vuoto() { return coda.isEmpty(); }

    private void carica() {
        if (!Files.exists(file)) return;
        try {
            List<Voce> voci = Json.mapper().readValue(file.toFile(), new TypeReference<List<Voce>>() {});
            coda.addAll(voci);
            if (!voci.isEmpty()) Log.info(componente, "buffer locale: " + voci.size() + " messaggi da reinviare recuperati dal disco");
        } catch (IOException e) {
            Log.error(componente, "buffer locale illeggibile, ignorato: " + e.getMessage());
        }
    }

    private void salva() {
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Json.mapper().writeValue(tmp.toFile(), new ArrayList<>(coda));
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Log.error(componente, "impossibile salvare il buffer locale: " + e.getMessage());
        }
    }
}
