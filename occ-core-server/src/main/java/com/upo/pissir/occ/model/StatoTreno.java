package com.upo.pissir.occ.model;

public enum StatoTreno {
    /** Mai visto o in attesa di registrazione. */
    NON_ATTIVO,
    IN_STAZIONE,
    IN_VIAGGIO,
    /** Trattenuto in stazione a causa di un guasto. */
    IN_ATTESA,
    CAPOLINEA,
    SOPPRESSO
}
