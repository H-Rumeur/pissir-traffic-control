package com.upo.pissir.occ.traffic;

import com.upo.pissir.occ.api.ApiException.RichiestaNonValida;
import com.upo.pissir.occ.core.LiveEventBus;
import com.upo.pissir.occ.model.Stazione;
import com.upo.pissir.occ.model.StatoTreno;
import com.upo.pissir.occ.model.Tratta;
import com.upo.pissir.occ.model.Treno;
import com.upo.pissir.occ.repository.CollegamentoRepository;
import com.upo.pissir.occ.repository.StazioneRepository;
import com.upo.pissir.occ.repository.TrattaRepository;
import com.upo.pissir.occ.repository.TrenoRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Gestione delle tratte da parte dell'amministratore. Una modifica alle fermate ha effetto dalla
 * prossima richiesta "prossima stazione" del treno: se il treno si trova in una stazione non più
 * prevista, termina lì la corsa.
 */
@Service
public class TrattaService {

    public record DatiTratta(String codiceTreno, String nome, String categoria, List<String> fermate) {}

    private static final Pattern CODICE = Pattern.compile("[A-Z]{1,3}[0-9]{2,6}");
    private static final Set<String> CATEGORIE = Set.of("FR", "IC", "RV", "R");
    private static final Set<StatoTreno> IN_SERVIZIO = EnumSet.of(StatoTreno.IN_STAZIONE, StatoTreno.IN_VIAGGIO, StatoTreno.IN_ATTESA);

    private final TrattaRepository tratte;
    private final StazioneRepository stazioni;
    private final CollegamentoRepository collegamenti;
    private final TrenoRepository treni;
    private final LiveEventBus live;

    public TrattaService(TrattaRepository tratte, StazioneRepository stazioni, CollegamentoRepository collegamenti,
                         TrenoRepository treni, LiveEventBus live) {
        this.tratte = tratte;
        this.stazioni = stazioni;
        this.collegamenti = collegamenti;
        this.treni = treni;
        this.live = live;
    }

    public Tratta crea(DatiTratta d, String utente) {
        String codice = d.codiceTreno() == null ? "" : d.codiceTreno().trim().toUpperCase();
        if (!CODICE.matcher(codice).matches()) {
            throw new RichiestaNonValida("Codice convoglio non valido: usare la sigla di categoria seguita dal numero (es. RV2231).");
        }
        if (tratte.findByCodiceTreno(codice).isPresent()) {
            throw new RichiestaNonValida("Esiste già una tratta per il convoglio " + codice + ".");
        }
        Tratta t = tratte.save(new Tratta(codice, nome(d), categoria(d), fermate(d)));
        if (treni.findByCodiceTreno(codice).isEmpty()) treni.save(new Treno(codice));
        live.pubblica("tratta", "INFO", "Nuova tratta " + codice + " (" + t.getNome() + ") creata da " + utente, null, codice);
        return t;
    }

    public Tratta aggiorna(long id, DatiTratta d, String utente) {
        Tratta t = tratte.findById(id).orElseThrow(() -> new IllegalArgumentException("Tratta non trovata"));
        t.setNome(nome(d));
        t.setCategoria(categoria(d));
        t.setFermate(fermate(d));
        live.pubblica("tratta", "INFO", "Tratta " + t.getCodiceTreno() + " modificata da " + utente
                + " (in vigore dalla prossima fermata)", null, t.getCodiceTreno());
        return t;
    }

    public void elimina(long id, String utente) {
        Tratta t = tratte.findById(id).orElseThrow(() -> new IllegalArgumentException("Tratta non trovata"));
        treni.findByCodiceTreno(t.getCodiceTreno()).ifPresent(treno -> {
            if (IN_SERVIZIO.contains(treno.getStato())) {
                throw new IllegalStateException("Il treno " + treno.getCodiceTreno() + " è in servizio: sopprimerlo prima di eliminare la tratta.");
            }
            treni.delete(treno);
        });
        tratte.delete(t);
        live.pubblica("tratta", "MEDIO", "Tratta " + t.getCodiceTreno() + " eliminata da " + utente, null, t.getCodiceTreno());
    }

    private String nome(DatiTratta d) {
        if (d.nome() == null || d.nome().isBlank() || d.nome().length() > 80) {
            throw new RichiestaNonValida("Indicare un nome della tratta (massimo 80 caratteri).");
        }
        return d.nome().trim();
    }

    private String categoria(DatiTratta d) {
        String c = d.categoria() == null ? "" : d.categoria().trim().toUpperCase();
        if (!CATEGORIE.contains(c)) throw new RichiestaNonValida("Categoria non valida (FR, IC, RV, R).");
        return c;
    }

    private List<Stazione> fermate(DatiTratta d) {
        if (d.fermate() == null) throw new RichiestaNonValida("Indicare le fermate.");
        List<Stazione> lista = new ArrayList<>();
        for (String nome : d.fermate()) {
            lista.add(stazioni.findByNome(nome).orElseThrow(() -> new RichiestaNonValida("Stazione sconosciuta: " + nome)));
        }
        List<String> errori = RoutePlanner.valida(lista, collegamenti.findAll());
        if (!errori.isEmpty()) throw new RichiestaNonValida(String.join(" ", errori));
        return lista;
    }
}
