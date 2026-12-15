package com.upo.pissir.common;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/** Serializzazione JSON dei payload MQTT. */
public final class Json {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private Json() {}

    public static byte[] toBytes(Object value) {
        try {
            return MAPPER.writeValueAsBytes(value);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static String toString(Object value) {
        return new String(toBytes(value), StandardCharsets.UTF_8);
    }

    /** @throws IllegalArgumentException se il payload non è un JSON valido per il tipo richiesto */
    public static <T> T parse(byte[] payload, Class<T> type) {
        try {
            return MAPPER.readValue(payload, type);
        } catch (IOException e) {
            throw new IllegalArgumentException("Payload non valido per " + type.getSimpleName() + ": " + e.getMessage(), e);
        }
    }

    public static <T> T parse(String payload, Class<T> type) {
        return parse(payload.getBytes(StandardCharsets.UTF_8), type);
    }

    public static ObjectMapper mapper() {
        return MAPPER;
    }
}
