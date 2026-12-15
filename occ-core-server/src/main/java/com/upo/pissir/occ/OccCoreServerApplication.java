package com.upo.pissir.occ;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.nio.file.Files;
import java.nio.file.Path;

@SpringBootApplication
@EnableScheduling
@ConfigurationPropertiesScan
public class OccCoreServerApplication {

    public static void main(String[] args) {
        abilitaHttpsSePossibile();
        SpringApplication.run(OccCoreServerApplication.class, args);
    }

    /**
     * Se esiste il keystore generato da infra/genera-certificati.sh la web app e le API REST vengono
     * servite in HTTPS sulla porta 8443. Disattivabile con OCC_HTTPS=false (es. per i test).
     */
    private static void abilitaHttpsSePossibile() {
        if ("false".equalsIgnoreCase(System.getenv("OCC_HTTPS")) || System.getProperty("server.ssl.enabled") != null) return;
        Path dir = Path.of("").toAbsolutePath();
        for (int i = 0; i < 4 && dir != null; i++, dir = dir.getParent()) {
            Path keystore = dir.resolve("infra/certs/occ-https.p12");
            if (Files.isRegularFile(keystore)) {
                System.setProperty("server.ssl.enabled", "true");
                System.setProperty("server.ssl.key-store", "file:" + keystore);
                System.setProperty("server.ssl.key-store-type", "PKCS12");
                System.setProperty("server.ssl.key-store-password", envOr("OCC_KEYSTORE_PASSWORD", "pissir-https"));
                if (System.getenv("OCC_PORT") == null) System.setProperty("server.port", "8443");
                return;
            }
        }
    }

    private static String envOr(String nome, String predefinito) {
        String v = System.getenv(nome);
        return v == null || v.isBlank() ? predefinito : v;
    }
}
