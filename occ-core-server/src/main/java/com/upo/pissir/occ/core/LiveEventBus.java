package com.upo.pissir.occ.core;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Notifiche in tempo reale verso la web app tramite Server-Sent Events. Ogni evento ha un tipo
 * (treno, stazione, transito, guasto, allarme) e un testo leggibile per il registro eventi.
 * Se chiamato dentro una transazione, l'invio avviene solo dopo il commit.
 */
@Component
public class LiveEventBus {

    public record EventoLive(String tipo, String livello, String messaggio, String stazione, String treno, long timestamp) {}

    private final CopyOnWriteArrayList<SseEmitter> clienti = new CopyOnWriteArrayList<>();

    public SseEmitter registra() {
        SseEmitter emitter = new SseEmitter(0L);
        clienti.add(emitter);
        emitter.onCompletion(() -> clienti.remove(emitter));
        emitter.onTimeout(() -> clienti.remove(emitter));
        emitter.onError(e -> clienti.remove(emitter));
        return emitter;
    }

    public void pubblica(String tipo, String livello, String messaggio, String stazione, String treno) {
        EventoLive ev = new EventoLive(tipo, livello, messaggio, stazione, treno, System.currentTimeMillis());
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { invia("evento", ev); }
            });
        } else {
            invia("evento", ev);
        }
    }

    /** Commento periodico: mantiene aperte le connessioni attraverso proxy e rileva i client chiusi. */
    @Scheduled(fixedRate = 20_000)
    void keepAlive() {
        invia("ping", Map.of("t", System.currentTimeMillis()));
    }

    public int clientiConnessi() { return clienti.size(); }

    private void invia(String nome, Object dati) {
        for (SseEmitter e : clienti) {
            try {
                e.send(SseEmitter.event().name(nome).data(dati));
            } catch (IOException | IllegalStateException ex) {
                clienti.remove(e);
            }
        }
    }
}
