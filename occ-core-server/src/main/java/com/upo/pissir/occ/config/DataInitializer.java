package com.upo.pissir.occ.config;

import com.upo.pissir.occ.auth.AuthService;
import com.upo.pissir.occ.model.Collegamento;
import com.upo.pissir.occ.model.Stazione;
import com.upo.pissir.occ.model.StatoStazione;
import com.upo.pissir.occ.model.Tratta;
import com.upo.pissir.occ.model.Treno;
import com.upo.pissir.occ.model.Utente;
import com.upo.pissir.occ.repository.CollegamentoRepository;
import com.upo.pissir.occ.repository.StazioneRepository;
import com.upo.pissir.occ.repository.TrattaRepository;
import com.upo.pissir.occ.repository.TrenoRepository;
import com.upo.pissir.occ.repository.UtenteRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Popola il database al primo avvio: rete ferroviaria di esempio (Piemonte, Lombardia, Liguria),
 * tratte dei convogli e utenti iniziali. All'avvio lo stato delle stazioni viene riportato a
 * "non connessa": sarà aggiornato dai primi heartbeat.
 */
@Component
public class DataInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    private final StazioneRepository stazioni;
    private final CollegamentoRepository collegamenti;
    private final TrattaRepository tratte;
    private final TrenoRepository treni;
    private final UtenteRepository utenti;
    private final AuthService auth;
    private final OccProperties props;

    public DataInitializer(StazioneRepository stazioni, CollegamentoRepository collegamenti, TrattaRepository tratte,
                           TrenoRepository treni, UtenteRepository utenti, AuthService auth, OccProperties props) {
        this.stazioni = stazioni;
        this.collegamenti = collegamenti;
        this.tratte = tratte;
        this.treni = treni;
        this.utenti = utenti;
        this.auth = auth;
        this.props = props;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        creaUtenti();
        if (stazioni.count() == 0) creaRete();
        stazioni.findAll().forEach(s -> {
            s.setStato(StatoStazione.NON_CONNESSA);
            s.setUltimoHeartbeat(null);
        });
    }

    private void creaUtenti() {
        for (OccProperties.UtenteIniziale u : props.utentiIniziali()) {
            if (utenti.findByUsername(u.username()).isEmpty()) {
                utenti.save(new Utente(u.username(), auth.hash(u.password()), u.nome(), u.ruolo()));
                log.info("Creato utente '{}' con ruolo {}", u.username(), u.ruolo());
            }
        }
    }

    private void creaRete() {
        Map<String, Stazione> s = new LinkedHashMap<>();
        for (Stazione st : List.of(
                new Stazione("torino", "Torino Porta Nuova", "TO", 4, 110, 330),
                new Stazione("vercelli", "Vercelli", "VC", 2, 390, 200),
                new Stazione("novara", "Novara", "NO", 3, 500, 110),
                new Stazione("milano", "Milano Centrale", "MI", 5, 730, 110),
                new Stazione("asti", "Asti", "AT", 2, 300, 440),
                new Stazione("alessandria", "Alessandria", "AL", 3, 480, 430),
                new Stazione("pavia", "Pavia", "PV", 2, 710, 290),
                new Stazione("piacenza", "Piacenza", "PC", 2, 900, 380),
                new Stazione("genova", "Genova Piazza Principe", "GE", 4, 560, 600))) {
            s.put(st.getNome(), stazioni.save(st));
        }

        // collegamenti: tempo di percorrenza standard (minuti) e lunghezza (km)
        Object[][] rete = {
                {"torino", "vercelli", 18, 80}, {"vercelli", "novara", 9, 23}, {"novara", "milano", 14, 50},
                {"torino", "asti", 16, 55}, {"asti", "alessandria", 11, 35}, {"alessandria", "genova", 22, 80},
                {"alessandria", "pavia", 17, 62}, {"pavia", "milano", 12, 35}, {"milano", "piacenza", 20, 67},
                {"alessandria", "piacenza", 24, 95}
        };
        for (Object[] c : rete) {
            collegamenti.save(new Collegamento(s.get((String) c[0]), s.get((String) c[1]), (int) c[2], (int) c[3]));
        }

        creaTratta(s, "FR9510", "Frecciarossa Torino – Milano", "FR", "torino", "vercelli", "novara", "milano");
        creaTratta(s, "IC651", "Intercity Torino – Genova", "IC", "torino", "asti", "alessandria", "genova");
        creaTratta(s, "RV2217", "Regionale Veloce Milano – Genova", "RV", "milano", "pavia", "alessandria", "genova");
        creaTratta(s, "R10432", "Regionale Piacenza – Novara", "R", "piacenza", "milano", "novara");
        creaTratta(s, "RV2750", "Regionale Veloce Torino – Piacenza", "RV", "torino", "asti", "alessandria", "piacenza");
        log.info("Rete di esempio creata: {} stazioni, {} collegamenti, {} tratte", stazioni.count(), collegamenti.count(), tratte.count());
    }

    private void creaTratta(Map<String, Stazione> s, String codice, String nome, String categoria, String... fermate) {
        tratte.save(new Tratta(codice, nome, categoria, Arrays.stream(fermate).map(s::get).toList()));
        treni.save(new Treno(codice));
    }
}
