package com.upo.pissir.occ.auth;

import com.upo.pissir.occ.model.Ruolo;

import java.time.Instant;

/** Utente autenticato associato a un token di sessione. */
public record Sessione(String username, String nome, Ruolo ruolo, Instant scadenza) {

    public static final String ATTRIBUTO_RICHIESTA = "occ.sessione";

    public boolean scaduta() {
        return Instant.now().isAfter(scadenza);
    }
}
