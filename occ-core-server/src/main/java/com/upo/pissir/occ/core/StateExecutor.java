package com.upo.pissir.occ.core;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;

/**
 * Modello "single writer": tutte le modifiche allo stato della rete (messaggi MQTT, azioni degli utenti,
 * controlli periodici) vengono eseguite in sequenza su un unico thread, ognuna nella propria transazione.
 * Si evitano così aggiornamenti concorrenti dello stesso treno o della stessa stazione senza lock espliciti.
 * Le letture delle API REST restano concorrenti.
 */
@Component
public class StateExecutor {

    private static final Logger log = LoggerFactory.getLogger(StateExecutor.class);

    private final ExecutorService thread = Executors.newSingleThreadExecutor(r -> new Thread(r, "occ-state"));
    private final TransactionTemplate tx;

    public StateExecutor(PlatformTransactionManager transactionManager) {
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** Esecuzione asincrona (ingestion MQTT, scheduler). */
    public void submit(String descrizione, Runnable azione) {
        thread.execute(() -> {
            try {
                tx.executeWithoutResult(s -> azione.run());
            } catch (Exception e) {
                log.error("Errore durante '{}': {}", descrizione, e.getMessage(), e);
            }
        });
    }

    /** Esecuzione sincrona (azioni REST): il chiamante attende il risultato o l'eccezione. */
    public <T> T call(Supplier<T> azione) {
        Future<T> f = thread.submit(() -> tx.execute(s -> azione.get()));
        try {
            return f.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Operazione interrotta", e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException re) throw re;
            throw new IllegalStateException(e.getCause());
        }
    }

    @PreDestroy
    void chiudi() {
        thread.shutdown();
    }
}
