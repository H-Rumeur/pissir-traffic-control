package com.upo.pissir.occ.api;

import com.upo.pissir.common.Messages.TipoTransito;
import com.upo.pissir.occ.api.Viste.*;
import com.upo.pissir.occ.config.OccProperties;
import com.upo.pissir.occ.fault.FaultManager;
import com.upo.pissir.occ.model.*;
import com.upo.pissir.occ.mqtt.MqttGateway;
import com.upo.pissir.occ.repository.*;
import com.upo.pissir.occ.traffic.RoutePlanner;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Costruisce le viste lette dalla web app, comprese le previsioni di arrivo (Processing):
 * orario previsto a ogni fermata residua = arrivo previsto alla prossima + (sosta + percorrenza) per
 * ciascuna tratta successiva.
 */
@Service
@Transactional(readOnly = true)
public class VistaService {

    private static final Set<StatoTreno> IN_CIRCOLAZIONE = EnumSet.of(StatoTreno.IN_STAZIONE, StatoTreno.IN_VIAGGIO,
            StatoTreno.IN_ATTESA, StatoTreno.CAPOLINEA);

    private final StazioneRepository stazioni;
    private final CollegamentoRepository collegamenti;
    private final TrattaRepository tratte;
    private final TrenoRepository treni;
    private final TransitoRepository transiti;
    private final GuastoRepository guasti;
    private final AllarmeRepository allarmi;
    private final MqttGateway mqtt;
    private final OccProperties.Simulazione sim;

    public VistaService(StazioneRepository stazioni, CollegamentoRepository collegamenti, TrattaRepository tratte,
                        TrenoRepository treni, TransitoRepository transiti, GuastoRepository guasti,
                        AllarmeRepository allarmi, MqttGateway mqtt, OccProperties props) {
        this.stazioni = stazioni;
        this.collegamenti = collegamenti;
        this.tratte = tratte;
        this.treni = treni;
        this.transiti = transiti;
        this.guasti = guasti;
        this.allarmi = allarmi;
        this.mqtt = mqtt;
        this.sim = props.simulazione();
    }

    // =====================================================================================  stato complessivo

    public StatoSistema stato() {
        Contesto ctx = new Contesto();
        List<StazioneVista> st = ctx.stazioni.stream().map(s -> stazione(s, ctx)).toList();
        List<TrenoVista> tr = ctx.treni.stream().map(t -> treno(t, ctx)).toList();
        List<AllarmeVista> al = ctx.allarmiAttivi.stream().map(VistaService::allarme).toList();
        List<CollegamentoVista> co = ctx.rete.stream().map(c -> new CollegamentoVista(c.getId(), c.getStazioneA().getNome(),
                c.getStazioneB().getNome(), c.getTempoMinuti(), c.getLunghezzaKm())).toList();

        int inCircolazione = (int) ctx.treni.stream().filter(t -> IN_CIRCOLAZIONE.contains(t.getStato())).count();
        double ritardoMedio = ctx.treni.stream().filter(t -> IN_CIRCOLAZIONE.contains(t.getStato()))
                .mapToInt(Treno::getRitardoMinuti).average().orElse(0);
        int operative = (int) ctx.stazioni.stream().filter(s -> s.getStato() == StatoStazione.OPERATIVA).count();
        int critici = (int) ctx.allarmiAttivi.stream().filter(a -> a.getLivello() == LivelloAllarme.CRITICO).count();
        Kpi kpi = new Kpi(inCircolazione, ctx.treni.size(), operative, ctx.stazioni.size(), ctx.guastiAperti.size(),
                ctx.allarmiAttivi.size(), critici, Math.round(ritardoMedio * 10) / 10.0,
                transiti.countByTimestampEventoGreaterThanEqual(Instant.now().minusSeconds(3600)), mqtt.isConnesso());
        return new StatoSistema(System.currentTimeMillis(), sim.msPerMinuto(), sim.sostaMinuti(), kpi, st, co, tr, al);
    }

    // =====================================================================================  treni

    public TrenoDettaglio dettaglioTreno(String codice) {
        Contesto ctx = new Contesto();
        Treno t = treni.findByCodiceTreno(codice).orElseThrow(() -> new IllegalArgumentException("Treno " + codice + " non trovato"));
        TrenoVista vista = treno(t, ctx);
        Tratta tratta = ctx.tratte.get(codice);

        List<Transito> corsa = t.getInizioCorsa() == null ? List.of()
                : transiti.findByCodiceTrenoAndTimestampEventoGreaterThanEqualOrderByTimestampEventoAsc(codice, t.getInizioCorsa());
        List<FermataItinerario> itinerario = new ArrayList<>();
        if (tratta != null) {
            List<Stazione> fermate = RoutePlanner.fermate(tratta, t.getDirezione());
            Map<String, Long> previsioni = previsioni(t, fermate, ctx);
            int corrente = indiceCorrente(t, fermate);
            for (int i = 0; i < fermate.size(); i++) {
                Stazione s = fermate.get(i);
                String stato;
                if (corrente < 0) stato = "FUTURA";
                else if (i < corrente) stato = "PASSATA";
                else if (i == corrente) stato = t.getStato() == StatoTreno.IN_VIAGGIO ? "PROSSIMA" : "ATTUALE";
                else stato = "FUTURA";
                Long effettivo = corsa.stream().filter(x -> x.getStazione().equals(s.getNome()))
                        .filter(x -> TipoTransito.INGRESSO.equals(x.getTipo()) || fermate.indexOf(s) == 0)
                        .map(x -> x.getTimestampEvento().toEpochMilli()).findFirst().orElse(null);
                Integer tempo = i == 0 ? null : RoutePlanner.tempo(ctx.rete, fermate.get(i - 1).getNome(), s.getNome());
                itinerario.add(new FermataItinerario(s.getNome(), s.getNomeVisualizzato(), stato, effettivo, previsioni.get(s.getNome()), tempo));
            }
        }
        List<TransitoVista> ultimi = transiti.cerca(codice, null, null, PageRequest.of(0, 20)).stream()
                .map(x -> transito(x, ctx)).toList();
        return new TrenoDettaglio(vista, itinerario, ultimi);
    }

    // =====================================================================================  stazioni

    public StazioneDettaglio dettaglioStazione(String nome) {
        Contesto ctx = new Contesto();
        Stazione st = stazioni.findByNome(nome).orElseThrow(() -> new IllegalArgumentException("Stazione " + nome + " non trovata"));
        List<TrenoAtteso> inArrivo = new ArrayList<>(), inSosta = new ArrayList<>(), previsti = new ArrayList<>();

        for (Treno t : ctx.treni) {
            if (!IN_CIRCOLAZIONE.contains(t.getStato())) continue;
            Tratta tratta = ctx.tratte.get(t.getCodiceTreno());
            String cat = tratta != null ? tratta.getCategoria() : "";
            if (t.getStato() == StatoTreno.IN_VIAGGIO && st.equals(t.getProssimaStazione())) {
                inArrivo.add(new TrenoAtteso(t.getCodiceTreno(), cat, nomeVis(t.getStazionePrecedente()), ms(t.getArrivoPrevisto()),
                        t.getRitardoMinuti(), t.getStato().name()));
            } else if (st.equals(t.getStazioneAttuale())) {
                Long partenza = t.getStato() == StatoTreno.CAPOLINEA ? null : partenzaPrevista(t);
                String verso = t.getProssimaStazione() != null ? nomeVis(t.getProssimaStazione())
                        : t.getStato() == StatoTreno.CAPOLINEA ? "capolinea" : destinazione(t, ctx);
                inSosta.add(new TrenoAtteso(t.getCodiceTreno(), cat, verso, partenza, t.getRitardoMinuti(), t.getStato().name()));
            } else if (tratta != null) {
                List<Stazione> fermate = RoutePlanner.fermate(tratta, t.getDirezione());
                Long eta = previsioni(t, fermate, ctx).get(st.getNome());
                if (eta != null) {
                    int idx = RoutePlanner.indice(fermate, st.getNome());
                    String da = idx > 0 ? fermate.get(idx - 1).getNomeVisualizzato() : "-";
                    previsti.add(new TrenoAtteso(t.getCodiceTreno(), cat, da, eta, t.getRitardoMinuti(), t.getStato().name()));
                }
            }
        }
        Comparator<TrenoAtteso> perOrario = Comparator.comparing(TrenoAtteso::orarioPrevisto, Comparator.nullsLast(Long::compare));
        inArrivo.sort(perOrario);
        previsti.sort(perOrario);

        List<TransitoVista> tr = transiti.cerca(null, nome, null, PageRequest.of(0, 15)).stream().map(x -> transito(x, ctx)).toList();
        List<GuastoVista> gs = guasti.findTop100ByOrderByApertoIlDesc().stream()
                .filter(g -> g.getStazione().equals(st)).limit(10).map(VistaService::guasto).toList();
        return new StazioneDettaglio(stazione(st, ctx), inArrivo, inSosta, previsti, tr, gs);
    }

    // =====================================================================================  elenchi

    public List<TransitoVista> transiti(String treno, String stazione, String tipo, int limite) {
        Contesto ctx = new Contesto();
        return transiti.cerca(vuotoANull(treno), vuotoANull(stazione), vuotoANull(tipo), PageRequest.of(0, Math.min(limite, 500)))
                .stream().map(x -> transito(x, ctx)).toList();
    }

    public List<GuastoVista> guasti() {
        return guasti.findTop100ByOrderByApertoIlDesc().stream().map(VistaService::guasto).toList();
    }

    public List<AllarmeVista> allarmi(boolean soloAttivi) {
        List<Allarme> lista = soloAttivi ? allarmi.findByAttivoTrueOrderByCreatoIlDesc() : allarmi.findTop100ByOrderByCreatoIlDesc();
        return lista.stream().map(VistaService::allarme).toList();
    }

    public List<TrattaVista> tratte() {
        List<Collegamento> rete = collegamenti.findAll();
        Map<String, Treno> perCodice = treni.findAll().stream().collect(Collectors.toMap(Treno::getCodiceTreno, t -> t));
        return tratte.findAll().stream().sorted(Comparator.comparing(Tratta::getCodiceTreno))
                .map(t -> tratta(t, rete, perCodice.get(t.getCodiceTreno()))).toList();
    }

    public TrattaVista tratta(long id) {
        Tratta t = tratte.findById(id).orElseThrow(() -> new IllegalArgumentException("Tratta non trovata"));
        return tratta(t, collegamenti.findAll(), treni.findByCodiceTreno(t.getCodiceTreno()).orElse(null));
    }

    TrattaVista tratta(Tratta t, List<Collegamento> rete, Treno treno) {
        List<FermataTratta> fermate = new ArrayList<>();
        for (int i = 0; i < t.getFermate().size(); i++) {
            Stazione s = t.getFermate().get(i);
            Integer tempo = i == 0 ? null : RoutePlanner.tempo(rete, t.getFermate().get(i - 1).getNome(), s.getNome());
            fermate.add(new FermataTratta(s.getNome(), s.getNomeVisualizzato(), tempo));
        }
        return new TrattaVista(t.getId(), t.getCodiceTreno(), t.getNome(), t.getCategoria(), fermate,
                RoutePlanner.durataTotale(t.getFermate(), rete, sim.sostaMinuti()), treno != null ? treno.getStato().name() : null);
    }

    // =====================================================================================  mapping

    private StazioneVista stazione(Stazione s, Contesto ctx) {
        List<String> presenti = ctx.treni.stream().filter(t -> s.equals(t.getStazioneAttuale()) && IN_CIRCOLAZIONE.contains(t.getStato()))
                .map(Treno::getCodiceTreno).toList();
        int aperti = (int) ctx.guastiAperti.stream().filter(g -> g.getStazione().equals(s)).count();
        return new StazioneVista(s.getNome(), s.getNomeVisualizzato(), s.getSigla(), s.getStato().name(), s.getSensoreIn(),
                s.getSensoreOut(), s.getNumeroBinari(), s.getPosX(), s.getPosY(), ms(s.getUltimoHeartbeat()),
                s.getMessaggiInBuffer(), presenti, aperti);
    }

    private TrenoVista treno(Treno t, Contesto ctx) {
        Tratta tratta = ctx.tratte.get(t.getCodiceTreno());
        String origine = null, destinazione = null;
        Long arrivoDest = null;
        if (tratta != null) {
            List<Stazione> f = RoutePlanner.fermate(tratta, t.getDirezione());
            origine = f.getFirst().getNome();
            destinazione = f.getLast().getNome();
            arrivoDest = previsioni(t, f, ctx).get(destinazione);
        }
        boolean allarme = ctx.allarmiAttivi.stream().anyMatch(a -> t.getCodiceTreno().equals(a.getCodiceTreno())
                && a.getLivello() == LivelloAllarme.CRITICO);
        return new TrenoVista(t.getCodiceTreno(), tratta != null ? tratta.getNome() : null, tratta != null ? tratta.getCategoria() : null,
                t.getStato().name(), t.getStatoTelemetria(), t.getDirezione(), nome(t.getStazionePrecedente()), nome(t.getStazioneAttuale()),
                nome(t.getProssimaStazione()), origine, destinazione, t.getRitardoMinuti(), t.getProgresso(),
                ms(t.getPartenzaEffettiva()), ms(t.getArrivoPrevisto()), arrivoDest, ms(t.getUltimaTelemetria()),
                t.getUltimoMessaggio(), allarme);
    }

    private TransitoVista transito(Transito x, Contesto ctx) {
        String nomeVis = ctx.stazioni.stream().filter(s -> s.getNome().equals(x.getStazione()))
                .map(Stazione::getNomeVisualizzato).findFirst().orElse(x.getStazione());
        return new TransitoVista(x.getId(), x.getCodiceTreno(), x.getStazione(), nomeVis, x.getTipo(), x.getDirezione(),
                x.getTimestampEvento().toEpochMilli(), x.isDifferito(), x.getRitardoMinuti());
    }

    static GuastoVista guasto(Guasto g) {
        return new GuastoVista(g.getId(), g.getStazione().getNome(), g.getStazione().getNomeVisualizzato(), g.getTipo(),
                FaultManager.leggibile(g.getTipo()), g.getOrigine().name(), g.getStato().name(), g.getDescrizione(),
                g.getSquadra(), g.getNote(), g.getInviataDa(), g.getApertoIl().toEpochMilli(), ms(g.getInterventoIl()),
                ms(g.getRisoltoIl()));
    }

    static AllarmeVista allarme(Allarme a) {
        return new AllarmeVista(a.getId(), a.getTipo(), a.getLivello().name(), a.getMessaggio(), a.getStazione(),
                a.getCodiceTreno(), a.isAttivo(), a.getCreatoIl().toEpochMilli(), a.getPresoInCaricoDa(), ms(a.getChiusoIl()));
    }

    // =====================================================================================  previsioni

    /** Orario previsto di arrivo a ciascuna fermata non ancora raggiunta. */
    private Map<String, Long> previsioni(Treno t, List<Stazione> fermate, Contesto ctx) {
        Map<String, Long> eta = new HashMap<>();
        long ms = sim.msPerMinuto(), sosta = sim.sostaMinuti() * ms, ora = System.currentTimeMillis();
        int i;
        long istante;
        if (t.getStato() == StatoTreno.IN_VIAGGIO && t.getProssimaStazione() != null && t.getArrivoPrevisto() != null) {
            i = RoutePlanner.indice(fermate, t.getProssimaStazione().getNome());
            if (i < 0) return eta;
            istante = Math.max(ora, t.getArrivoPrevisto().toEpochMilli());
            eta.put(fermate.get(i).getNome(), istante);
        } else if ((t.getStato() == StatoTreno.IN_STAZIONE || t.getStato() == StatoTreno.IN_ATTESA) && t.getStazioneAttuale() != null) {
            i = RoutePlanner.indice(fermate, t.getStazioneAttuale().getNome());
            if (i < 0) return eta;
            istante = partenzaPrevista(t) - sosta; // così il ciclo sotto aggiunge sosta + percorrenza
        } else {
            return eta;
        }
        for (int k = i + 1; k < fermate.size(); k++) {
            istante += sosta + RoutePlanner.tempo(ctx.rete, fermate.get(k - 1).getNome(), fermate.get(k).getNome()) * ms;
            eta.put(fermate.get(k).getNome(), istante);
        }
        return eta;
    }

    private long partenzaPrevista(Treno t) {
        long ora = System.currentTimeMillis();
        if (t.getIngressoStazione() == null) return ora + sim.msPerMinuto();
        return Math.max(ora, t.getIngressoStazione().toEpochMilli() + sim.sostaMinuti() * sim.msPerMinuto());
    }

    private int indiceCorrente(Treno t, List<Stazione> fermate) {
        Stazione rif = t.getStato() == StatoTreno.IN_VIAGGIO ? t.getProssimaStazione() : t.getStazioneAttuale();
        return rif == null ? -1 : RoutePlanner.indice(fermate, rif.getNome());
    }

    private String destinazione(Treno t, Contesto ctx) {
        Tratta tr = ctx.tratte.get(t.getCodiceTreno());
        return tr == null ? "-" : RoutePlanner.fermate(tr, t.getDirezione()).getLast().getNomeVisualizzato();
    }

    // =====================================================================================  utilità

    /** Dati caricati una sola volta per richiesta. */
    private final class Contesto {
        final List<Stazione> stazioni = VistaService.this.stazioni.findAll(org.springframework.data.domain.Sort.by("id"));
        final List<Collegamento> rete = collegamenti.findAll();
        final List<Treno> treni = VistaService.this.treni.findAll(org.springframework.data.domain.Sort.by("codiceTreno"));
        final Map<String, Tratta> tratte = VistaService.this.tratte.findAll().stream()
                .collect(Collectors.toMap(Tratta::getCodiceTreno, x -> x));
        final List<Guasto> guastiAperti = guasti.findByStatoNotOrderByApertoIlDesc(StatoGuasto.RISOLTO);
        final List<Allarme> allarmiAttivi = allarmi.findByAttivoTrueOrderByCreatoIlDesc();
    }

    private static String nome(Stazione s) { return s == null ? null : s.getNome(); }

    private static String nomeVis(Stazione s) { return s == null ? "-" : s.getNomeVisualizzato(); }

    private static Long ms(Instant i) { return i == null ? null : i.toEpochMilli(); }

    private static String vuotoANull(String s) { return s == null || s.isBlank() ? null : s; }
}
