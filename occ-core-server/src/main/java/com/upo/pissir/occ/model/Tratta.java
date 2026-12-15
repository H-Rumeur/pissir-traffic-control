package com.upo.pissir.occ.model;

import jakarta.persistence.*;

import java.util.ArrayList;
import java.util.List;

/**
 * Viaggio che un convoglio deve effettuare: elenco ordinato delle fermate all'andata.
 * Il ritorno percorre le stesse fermate in ordine inverso.
 */
@Entity
@Table(name = "tratte")
public class Tratta {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 12)
    private String codiceTreno;

    @Column(nullable = false, length = 80)
    private String nome;

    /** Categoria commerciale: FR (Frecciarossa), IC (Intercity), RV (Regionale veloce), R (Regionale). */
    @Column(nullable = false, length = 4)
    private String categoria;

    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(name = "tratta_fermate",
            joinColumns = @JoinColumn(name = "tratta_id"),
            inverseJoinColumns = @JoinColumn(name = "stazione_id"))
    @OrderColumn(name = "ordine")
    private List<Stazione> fermate = new ArrayList<>();

    protected Tratta() {}

    public Tratta(String codiceTreno, String nome, String categoria, List<Stazione> fermate) {
        this.codiceTreno = codiceTreno;
        this.nome = nome;
        this.categoria = categoria;
        this.fermate = new ArrayList<>(fermate);
    }

    public Long getId() { return id; }
    public String getCodiceTreno() { return codiceTreno; }
    public void setCodiceTreno(String codiceTreno) { this.codiceTreno = codiceTreno; }
    public String getNome() { return nome; }
    public void setNome(String nome) { this.nome = nome; }
    public String getCategoria() { return categoria; }
    public void setCategoria(String categoria) { this.categoria = categoria; }
    public List<Stazione> getFermate() { return fermate; }
    public void setFermate(List<Stazione> fermate) {
        this.fermate.clear();
        this.fermate.addAll(fermate);
    }
}
