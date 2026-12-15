package com.upo.pissir.occ.config;

import com.upo.pissir.occ.model.Ruolo;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/** Parametri della centrale (sezione {@code occ:} di application.yml). */
@ConfigurationProperties(prefix = "occ")
public record OccProperties(Mqtt mqtt, Simulazione simulazione, Monitoraggio monitoraggio,
                            Riparazione riparazione, Sicurezza sicurezza, List<UtenteIniziale> utentiIniziali) {

    public record Mqtt(String url, String ca, String username, String password, String clientId) {}

    public record Simulazione(long msPerMinuto, int sostaMinuti) {}

    public record Monitoraggio(int heartbeatTimeoutSec, int tolleranzaFermoPercento,
                               int tolleranzaFermoMinimaMin, int sogliaAvvisoRitardoMin) {}

    public record Riparazione(int durataSec) {}

    public record Sicurezza(int durataSessioneOre) {}

    public record UtenteIniziale(String username, String password, String nome, Ruolo ruolo) {}
}
