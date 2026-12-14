package server;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

import common.Protocole;
import model.Etudiant;
import model.Presence;
import model.Resultat;
import storage.PresenceFileManager;

/**
 * Thread dédié à UN poste d'examen connecté.
 *
 * Déroulement d'une session : AUTH (matricule + code d'accès) -> présence -> (questions de
 * l'examen, réponses, questions au professeur) -> QUIT. Tant que l'étudiant n'est pas
 * authentifié, seules les commandes AUTH et QUIT sont acceptées.
 * Le nom enregistré dans la présence est TOUJOURS celui de l'inscription (pas celui saisi par
 * le poste), la date est celle du serveur et le statut est « Présent ».
 */
public class ClientHandler extends Thread {

    private static final String MOTIF_ARRET_SERVEUR = "déconnecté par l'arrêt du serveur.";
    private static final int ECHECS_AUTH_MAX = 5;
    private static final DateTimeFormatter FORMAT_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final Socket socket;
    private final int numero;
    private final String adresse;
    private final String etiquette;
    private final PresenceFileManager gestionnaire;
    private final ServerListener listener;
    private final ServeurExamen serveur;

    private volatile PrintWriter sortie;
    private volatile Etudiant etudiant = null;     // renseigné après une AUTH réussie

    private volatile boolean arretDemande = false;
    private volatile boolean termine = false;

    public ClientHandler(Socket socket, int numero, PresenceFileManager gestionnaire,
                         ServerListener listener, ServeurExamen serveur) {
        super("ClientHandler-" + numero);
        this.socket = socket;
        this.numero = numero;
        this.gestionnaire = gestionnaire;
        this.listener = listener;
        this.serveur = serveur;
        this.adresse = socket.getInetAddress().getHostAddress() + ":" + socket.getPort();
        this.etiquette = "[Client n°" + numero + " " + adresse + "]";
    }

    @Override
    public void run() {
        String motif = "connexion fermée.";
        int echecs = 0;
        listener.clientConnecte(numero, adresse);

        try (BufferedReader in = new BufferedReader(
                     new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
             PrintWriter out = new PrintWriter(
                     new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true)) {
            sortie = out;

            String ligne;
            while ((ligne = in.readLine()) != null) {

                if (ligne.equalsIgnoreCase(Protocole.QUIT)) {
                    out.println(Protocole.AU_REVOIR);
                    motif = "a quitté normalement.";
                    return;
                }

                if (commence(ligne, Protocole.PREFIXE_AUTH)) {
                    if (!traiterAuth(ligne.substring(Protocole.PREFIXE_AUTH.length()))) {
                        echecs++;
                        if (echecs >= ECHECS_AUTH_MAX) {
                            listener.erreur(etiquette + " " + ECHECS_AUTH_MAX + " échecs d'authentification : connexion coupée.");
                            motif = "coupé après trop d'échecs d'authentification.";
                            return;
                        }
                    }
                    continue;
                }

                if (etudiant == null) {
                    envoyer(Protocole.PREFIXE_ERREUR + "Authentifiez-vous d'abord (matricule et code d'accès).");
                    continue;
                }

                if (commence(ligne, Protocole.PREFIXE_QUESTION)) {
                    traiterQuestion(ligne.substring(Protocole.PREFIXE_QUESTION.length()));
                } else if (commence(ligne, Protocole.PREFIXE_REPONSES)) {
                    traiterReponses(ligne.substring(Protocole.PREFIXE_REPONSES.length()));
                } else if (ligne.equalsIgnoreCase(Protocole.MES_RESULTATS)) {
                    traiterResultats();
                } else {
                    traiterPresence(ligne);
                }
            }
            motif = arretDemande ? MOTIF_ARRET_SERVEUR : "s'est déconnecté (sans QUIT).";

        } catch (IOException e) {
            if (arretDemande) {
                motif = MOTIF_ARRET_SERVEUR;
            } else {
                motif = "connexion interrompue.";
                listener.erreur(etiquette + " Déconnexion inattendue : " + e.getMessage());
            }
        } finally {
            try {
                socket.close();
            } catch (IOException e) {
                // rien de plus à faire
            }
            Etudiant e = etudiant;
            if (e != null) {
                serveur.libererMatricule(e.getMatricule(), this);
            }
            termine = true;
            listener.clientDeconnecte(numero, adresse, motif);
        }
    }

    private static boolean commence(String ligne, String prefixe) {
        return ligne.regionMatches(true, 0, prefixe, 0, prefixe.length());
    }

    // ------------------------------------------------------------------ commandes

    /** @return true si l'authentification a réussi. */
    private boolean traiterAuth(String reste) {
        String[] p = reste.split("\\|", -1);
        String matricule = p[0].trim();
        String code = p.length > 1 ? p[1].trim() : "";
        Etudiant trouve;
        try {
            trouve = matricule.isEmpty() ? null : gestionnaire.getBase().etudiant(matricule);
        } catch (SQLException e) {
            listener.erreur(etiquette + " Erreur de base de données : " + e.getMessage());
            envoyer(Protocole.PREFIXE_ERREUR + "Erreur interne du serveur.");
            return false;
        }
        if (trouve == null || !trouve.verifierCode(code)) {
            pause(500);   // ralentit les essais au hasard
            envoyer(Protocole.PREFIXE_ERREUR + "Matricule ou code d'accès incorrect.");
            return false;
        }
        if (etudiant != null && !etudiant.getMatricule().equalsIgnoreCase(trouve.getMatricule())) {
            envoyer(Protocole.PREFIXE_ERREUR + "Ce poste est déjà connecté avec un autre compte.");
            return false;
        }
        etudiant = trouve;
        serveur.prendreMatricule(trouve.getMatricule(), this);   // un ancien poste avec ce matricule est déconnecté
        envoyer(Protocole.PREFIXE_OK + Protocole.champ(trouve.getPrenom()) + "|" + Protocole.champ(trouve.getNom().toUpperCase()));
        envoyer(serveur.messageInfoExamen());
        serveur.envoyerEtatExamen(this, trouve);
        return true;
    }

    private void traiterPresence(String ligne) {
        Presence recue;
        try {
            recue = Presence.depuisProtocole(ligne);
        } catch (IllegalArgumentException e) {
            listener.erreur(etiquette + " Données invalides : " + e.getMessage());
            envoyer(Protocole.PREFIXE_ERREUR + "Données invalides : " + e.getMessage());
            return;
        }
        Etudiant e = etudiant;
        // Identité, date et statut viennent du serveur : le poste ne peut pas les falsifier
        Presence presence = new Presence(e.getMatricule(), e.nomComplet(), serveur.titreExamen(recue.getModule()),
                LocalDateTime.now().format(FORMAT_DATE), Presence.STATUT_PRESENT);
        try {
            if (gestionnaire.dejaEnregistree(presence)) {
                envoyer(Protocole.PREFIXE_OK + "Présence déjà enregistrée dans cette session : reconnexion acceptée.");
                return;
            }
            gestionnaire.ajouter(presence);
        } catch (IOException ex) {
            listener.erreur(etiquette + " Erreur d'écriture : " + ex.getMessage());
            envoyer(Protocole.PREFIXE_ERREUR + "Le serveur n'a pas pu enregistrer la présence.");
            return;
        }
        envoyer(Protocole.PREFIXE_OK + "Présence enregistrée pour " + presence.getNom()
                + " (matricule " + presence.getMatricule() + ")");
        listener.presenceEnregistree(numero, adresse, presence);
    }

    private void traiterQuestion(String texte) {
        String question = Protocole.uneLigne(texte);
        if (question.isEmpty()) {
            envoyer(Protocole.PREFIXE_ERREUR + "La question est vide.");
        } else {
            listener.questionRecue(numero, adresse, etudiant.nomComplet(), question);
            envoyer(Protocole.PREFIXE_OK + "Question transmise au professeur.");
        }
    }

    /** "fin|r1,r2,..." */
    private void traiterReponses(String reste) {
        String[] p = reste.split("\\|", 2);
        boolean definitif = p.length > 0 && p[0].trim().equals("1");
        String liste = p.length > 1 ? p[1].trim() : "";
        int[] valeurs;
        try {
            String[] morceaux = liste.isEmpty() ? new String[0] : liste.split(",");
            valeurs = new int[morceaux.length];
            for (int i = 0; i < morceaux.length; i++) {
                valeurs[i] = Integer.parseInt(morceaux[i].trim());
            }
        } catch (NumberFormatException e) {
            envoyer(Protocole.PREFIXE_ERREUR + "Réponses illisibles.");
            return;
        }
        String refus = serveur.enregistrerReponses(etudiant, valeurs, definitif);
        envoyer(refus == null
                ? Protocole.PREFIXE_OK + (definitif ? "Réponses envoyées." : "Enregistré.")
                : Protocole.PREFIXE_ERREUR + refus);
    }

    /** Une ligne : "OK|examen;date;score;max;durée~examen;date;..." */
    private void traiterResultats() {
        List<Resultat> liste;
        try {
            liste = gestionnaire.getBase().resultatsPublies(etudiant.getMatricule());
        } catch (SQLException e) {
            envoyer(Protocole.PREFIXE_ERREUR + "Résultats indisponibles.");
            return;
        }
        StringBuilder sb = new StringBuilder(Protocole.PREFIXE_OK);
        boolean premier = true;
        for (Resultat r : liste) {
            if (!premier) {
                sb.append('~');
            }
            premier = false;
            sb.append(texteListe(r.getExamen())).append(';').append(texteListe(r.getDateHeure())).append(';')
              .append(r.getScore()).append(';').append(r.getMaximum()).append(';').append(r.getDureeSec());
        }
        envoyer(sb.toString());
    }

    private static String texteListe(String t) {
        return Protocole.champ(t).replace(';', ',').replace('~', '-');
    }

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ------------------------------------------------------------------ utilitaires

    /** Envoie une ligne à ce client (utilisable depuis n'importe quel thread). */
    boolean envoyer(String ligne) {
        PrintWriter out = sortie;
        if (out == null || termine || ligne == null) {
            return false;
        }
        out.println(ligne);
        return !out.checkError();
    }

    int getNumero() {
        return numero;
    }

    String getAdresse() {
        return adresse;
    }

    /** @return l'étudiant authentifié, ou null. */
    Etudiant getEtudiant() {
        return etudiant;
    }

    void fermer() {
        arretDemande = true;
        try {
            socket.close();
        } catch (IOException e) {
            // déjà fermé
        }
    }

    boolean estTermine() {
        return termine;
    }
}
