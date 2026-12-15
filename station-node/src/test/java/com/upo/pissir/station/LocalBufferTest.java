package com.upo.pissir.station;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class LocalBufferTest {

    @TempDir
    Path dir;

    @Test
    void conservaLOrdineFifo() {
        LocalBuffer b = new LocalBuffer(dir.resolve("buffer.json"), "test");
        b.aggiungi(new LocalBuffer.Voce("t/1", "{\"n\":1}", 1));
        b.aggiungi(new LocalBuffer.Voce("t/2", "{\"n\":2}", 1));
        assertEquals("t/1", b.primo().topic());
        b.rimuoviPrimo();
        assertEquals("t/2", b.primo().topic());
    }

    @Test
    void iMessaggiSopravvivonoAlRiavvioDelProcesso() {
        Path file = dir.resolve("buffer.json");
        LocalBuffer prima = new LocalBuffer(file, "test");
        prima.aggiungi(new LocalBuffer.Voce("ferrovia/stazioni/torino/transiti", "{}", 1));
        prima.aggiungi(new LocalBuffer.Voce("ferrovia/stazioni/torino/guasti", "{}", 1));

        LocalBuffer dopo = new LocalBuffer(file, "test"); // simula un riavvio: rilegge dal disco
        assertEquals(2, dopo.dimensione());
        assertEquals("ferrovia/stazioni/torino/transiti", dopo.primo().topic());
    }
}
