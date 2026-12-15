package com.upo.pissir.occ.model;

public enum StatoStazione {
    /** Nessun heartbeat ricevuto dall'avvio della centrale. */
    NON_CONNESSA,
    OPERATIVA,
    /** Almeno un sensore non invia keepalive: la stazione funziona ma non vede tutti i transiti. */
    DEGRADATA,
    /** Guasto permanente (binario, deragliamento...): i treni vengono trattenuti. */
    GUASTA,
    /** Heartbeat assenti oltre il timeout o Last Will ricevuto (fail-stop del nodo). */
    NON_RAGGIUNGIBILE
}
