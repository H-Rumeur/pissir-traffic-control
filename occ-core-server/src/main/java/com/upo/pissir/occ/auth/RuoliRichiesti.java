package com.upo.pissir.occ.auth;

import com.upo.pissir.occ.model.Ruolo;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Restringe un endpoint REST ai ruoli indicati. Gli endpoint senza annotazione richiedono comunque
 * un utente autenticato (qualsiasi ruolo).
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface RuoliRichiesti {
    Ruolo[] value();
}
