package com.upo.pissir.occ.traffic;

import com.upo.pissir.common.Messages.Direzione;
import com.upo.pissir.occ.model.Collegamento;
import com.upo.pissir.occ.model.Stazione;
import com.upo.pissir.occ.model.Tratta;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Funzioni pure sulle tratte: sequenza delle fermate, tempi di percorrenza, validazione. */
public final class RoutePlanner {

    static final int TEMPO_DEFAULT_MIN = 10;

    private RoutePlanner() {}

    /** Fermate nell'ordine di percorrenza: il ritorno è l'andata invertita. */
    public static List<Stazione> fermate(Tratta tratta, String direzione) {
        List<Stazione> f = new ArrayList<>(tratta.getFermate());
        if (Direzione.RITORNO.equals(direzione)) Collections.reverse(f);
        return f;
    }

    public static int indice(List<Stazione> fermate, String nomeStazione) {
        for (int i = 0; i < fermate.size(); i++) {
            if (fermate.get(i).getNome().equals(nomeStazione)) return i;
        }
        return -1;
    }

    public static Optional<Collegamento> collegamento(List<Collegamento> rete, String a, String b) {
        return rete.stream().filter(c -> c.collega(a, b)).findFirst();
    }

    public static int tempo(List<Collegamento> rete, String a, String b) {
        return collegamento(rete, a, b).map(Collegamento::getTempoMinuti).orElse(TEMPO_DEFAULT_MIN);
    }

    /** Durata complessiva della corsa (percorrenza + soste intermedie), in minuti. */
    public static int durataTotale(List<Stazione> fermate, List<Collegamento> rete, int sostaMinuti) {
        int totale = 0;
        for (int i = 0; i + 1 < fermate.size(); i++) {
            totale += tempo(rete, fermate.get(i).getNome(), fermate.get(i + 1).getNome());
            if (i > 0) totale += sostaMinuti;
        }
        return totale;
    }

    /** @return elenco degli errori (vuoto se la sequenza di fermate è valida) */
    public static List<String> valida(List<Stazione> fermate, List<Collegamento> rete) {
        List<String> errori = new ArrayList<>();
        if (fermate.size() < 2) errori.add("Una tratta deve avere almeno due fermate.");
        Set<String> viste = new HashSet<>();
        for (Stazione s : fermate) {
            if (!viste.add(s.getNome())) errori.add("La stazione " + s.getNomeVisualizzato() + " compare più volte.");
        }
        for (int i = 0; i + 1 < fermate.size(); i++) {
            Stazione a = fermate.get(i), b = fermate.get(i + 1);
            if (collegamento(rete, a.getNome(), b.getNome()).isEmpty()) {
                errori.add("Non esiste un collegamento diretto tra " + a.getNomeVisualizzato() + " e " + b.getNomeVisualizzato() + ".");
            }
        }
        return errori;
    }
}
