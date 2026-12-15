package com.upo.pissir.train;

import com.upo.pissir.common.Json;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Memoria locale del treno: ultimo stato noto salvato su file JSON (diagnostica / "scatola nera"). */
public class TrainStateStore {

    public record Stato(String codice, String fase, String direzione, String stazionePrecedente,
                        String stazioneCorrente, String prossimaStazione, String ultimoEvento, long timestamp) {}

    private final Path file;

    public TrainStateStore(Path file) {
        this.file = file;
    }

    public void salva(Stato stato) {
        try {
            Files.createDirectories(file.getParent());
            Json.mapper().writerWithDefaultPrettyPrinter().writeValue(file.toFile(), stato);
        } catch (IOException e) {
            // la memoria locale è accessoria: un errore di scrittura non deve fermare il treno
        }
    }
}
