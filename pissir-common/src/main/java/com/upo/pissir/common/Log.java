package com.upo.pissir.common;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/** Log minimale su console per i processi edge (stazioni, sensori, treni). */
public final class Log {

    private static final DateTimeFormatter ORA = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

    private Log() {}

    public static void info(String componente, String messaggio) {
        System.out.printf("%s  INFO  [%s] %s%n", LocalTime.now().format(ORA), componente, messaggio);
    }

    public static void warn(String componente, String messaggio) {
        System.out.printf("%s  WARN  [%s] %s%n", LocalTime.now().format(ORA), componente, messaggio);
    }

    public static void error(String componente, String messaggio) {
        System.err.printf("%s  ERROR [%s] %s%n", LocalTime.now().format(ORA), componente, messaggio);
    }
}
