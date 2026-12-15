package com.upo.pissir.occ.api;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;
import java.util.NoSuchElementException;
import java.util.stream.Collectors;

/** Traduce le eccezioni applicative in risposte JSON {"errore": "..."}. */
@RestControllerAdvice
public class ApiException {

    @ExceptionHandler({IllegalArgumentException.class, NoSuchElementException.class})
    ResponseEntity<Map<String, String>> nonTrovato(RuntimeException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("errore", e.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    ResponseEntity<Map<String, String>> conflitto(IllegalStateException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("errore", e.getMessage()));
    }

    @ExceptionHandler(RichiestaNonValida.class)
    ResponseEntity<Map<String, String>> nonValida(RichiestaNonValida e) {
        return ResponseEntity.badRequest().body(Map.of("errore", e.getMessage()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<Map<String, String>> corpoIllegibile(HttpMessageNotReadableException e) {
        return ResponseEntity.badRequest().body(Map.of("errore", "Corpo della richiesta non valido (JSON malformato o codifica errata)."));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<Map<String, String>> validazione(MethodArgumentNotValidException e) {
        String msg = e.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getField() + ": " + f.getDefaultMessage()).collect(Collectors.joining("; "));
        return ResponseEntity.badRequest().body(Map.of("errore", msg));
    }

    /** Dati inviati dal client non validi (HTTP 400). */
    public static class RichiestaNonValida extends RuntimeException {
        public RichiestaNonValida(String messaggio) { super(messaggio); }
    }
}
