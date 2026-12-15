package com.upo.pissir.occ.model;

import jakarta.persistence.*;

@Entity
@Table(name = "utenti")
public class Utente {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true, nullable = false, length = 40)
    private String username;

    /** Hash BCrypt: la password in chiaro non viene mai memorizzata. */
    @Column(nullable = false, length = 72)
    private String passwordHash;

    @Column(nullable = false, length = 80)
    private String nome;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Ruolo ruolo;

    protected Utente() {}

    public Utente(String username, String passwordHash, String nome, Ruolo ruolo) {
        this.username = username;
        this.passwordHash = passwordHash;
        this.nome = nome;
        this.ruolo = ruolo;
    }

    public Long getId() { return id; }
    public String getUsername() { return username; }
    public String getPasswordHash() { return passwordHash; }
    public String getNome() { return nome; }
    public Ruolo getRuolo() { return ruolo; }
}
