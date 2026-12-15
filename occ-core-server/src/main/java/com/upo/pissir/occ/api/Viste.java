package com.upo.pissir.occ.api;

import java.util.List;

/** DTO restituiti dalle API REST (timestamp in epoch millis). */
public final class Viste {

    private Viste() {}

    public record UtenteVista(String username, String nome, String ruolo) {}

    public record StazioneVista(String nome, String nomeVisualizzato, String sigla, String stato, String sensoreIn,
                                String sensoreOut, int numeroBinari, double posX, double posY, Long ultimoHeartbeat,
                                int messaggiInBuffer, List<String> treniPresenti, int guastiAperti) {}

    public record CollegamentoVista(long id, String da, String a, int tempoMinuti, int lunghezzaKm) {}

    public record TrenoVista(String codice, String nomeTratta, String categoria, String stato, String statoTelemetria,
                             String direzione, String stazionePrecedente, String stazioneAttuale, String prossimaStazione,
                             String origine, String destinazione, int ritardoMinuti, double progresso,
                             Long partenzaEffettiva, Long arrivoPrevisto, Long arrivoPrevistoDestinazione,
                             Long ultimaTelemetria, String messaggio, boolean inAllarme) {}

    public record Kpi(int treniInCircolazione, int treniTotali, int stazioniOperative, int stazioniTotali,
                      int guastiAperti, int allarmiAttivi, int allarmiCritici, double ritardoMedio,
                      long transitiUltimaOra, boolean brokerConnesso) {}

    public record StatoSistema(long oraServer, long msPerMinuto, int sostaMinuti, Kpi kpi, List<StazioneVista> stazioni,
                               List<CollegamentoVista> collegamenti, List<TrenoVista> treni, List<AllarmeVista> allarmiAttivi) {}

    public record FermataItinerario(String stazione, String nomeVisualizzato, String stato, Long orarioEffettivo,
                                    Long orarioPrevisto, Integer tempoDaPrecedente) {}

    public record TrenoDettaglio(TrenoVista treno, List<FermataItinerario> itinerario, List<TransitoVista> transiti) {}

    public record TrenoAtteso(String codice, String categoria, String provenienzaODestinazione, Long orarioPrevisto,
                              int ritardoMinuti, String stato) {}

    public record StazioneDettaglio(StazioneVista stazione, List<TrenoAtteso> inArrivo, List<TrenoAtteso> inSosta,
                                    List<TrenoAtteso> previsti, List<TransitoVista> transiti, List<GuastoVista> guasti) {}

    public record TransitoVista(long id, String codiceTreno, String stazione, String nomeStazione, String tipo,
                                String direzione, long timestamp, boolean differito, int ritardoMinuti) {}

    public record GuastoVista(long id, String stazione, String nomeStazione, String tipo, String tipoLeggibile, String origine,
                              String stato, String descrizione, String squadra, String note, String inviataDa,
                              long apertoIl, Long interventoIl, Long risoltoIl) {}

    public record AllarmeVista(long id, String tipo, String livello, String messaggio, String stazione, String codiceTreno,
                               boolean attivo, long creatoIl, String presoInCaricoDa, Long chiusoIl) {}

    public record FermataTratta(String stazione, String nomeVisualizzato, Integer tempoDaPrecedente) {}

    public record TrattaVista(long id, String codiceTreno, String nome, String categoria, List<FermataTratta> fermate,
                              int durataMinuti, String statoTreno) {}
}
