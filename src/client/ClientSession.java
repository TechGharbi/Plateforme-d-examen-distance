package client;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.NoRouteToHostException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import common.Protocole;
import model.Presence;

/**
 * Une connexion d'un poste d'examen au serveur, SANS aucune dépendance à Swing.
 *
 * Elle regroupe ce que ClientExamen (console) fait dans son main(), sous forme de méthodes
 * utilisables par une interface graphique : connecter(), envoyer(), deconnecter().
 * Le protocole est strictement celui qui existe déjà (voir Protocole) : une présence est
 * envoyée avec Presence.versProtocole(), le serveur répond "OK|..." ou "ERREUR|...",
 * et la fin de session se fait avec QUIT / AU_REVOIR.
 *
 * ARCHITECTURE DES THREADS
 *  - Un UNIQUE thread de lecture ("ClientSession-lecture") lit les lignes envoyées par le
 *    serveur et les dépose dans une file. Il n'y a donc jamais deux lectures concurrentes sur
 *    le même flux.
 *  - envoyer() écrit la ligne puis ATTEND la réponse dans la file (avec un délai maximum).
 *  - Si le serveur s'arrête pendant que le client est inactif, le thread de lecture le voit
 *    immédiatement (fin de flux) et prévient l'Ecouteur : l'interface peut afficher
 *    "Déconnecté" tout de suite, sans attendre le prochain envoi.
 *
 * RÈGLES D'UTILISATION
 *  - Une instance sert pour UNE connexion (connecter() ne peut être appelé qu'une fois).
 *  - connecter(), envoyer() et deconnecter() bloquent : à appeler hors du thread Swing (EDT).
 *  - Une seule opération à la fois (l'interface désactive ses boutons pendant une opération).
 *  - Après toute erreur de communication, la session est fermée : elle ne peut plus servir.
 *  - fermerImmediatement() peut être appelée depuis n'importe quel thread à tout moment.
 */
public class ClientSession {

    /** Délai maximum pour établir la connexion. */
    public static final int DELAI_CONNEXION_MS = 5000;
    /** Délai maximum d'attente de la réponse du serveur à une présence. */
    public static final int DELAI_REPONSE_MS = 10000;
    private static final int DELAI_AU_REVOIR_MS = 1500;

    // Même format que ClientExamen (le serveur ne vérifie pas le format de la date)
    private static final DateTimeFormatter FORMAT_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    /** Prévenu quand la connexion est perdue SANS que le client l'ait demandé. */
    public interface Ecouteur {
        /**
         * Appelée depuis le thread de lecture (jamais depuis l'EDT) : une interface Swing doit
         * passer par SwingUtilities.invokeLater().
         */
        void connexionPerdue(String raison);

        // Messages poussés par le serveur : appelés depuis le thread de lecture (jamais l'EDT).

        /** Le professeur a démarré l'examen (ou l'examen est déjà en cours à la connexion). */
        default void examenDemarre(int restantSec, int totalSec) { }

        /** L'examen est terminé. */
        default void examenTermine() { }

        /** Message ou réponse du professeur. */
        default void messageProfesseur(String texte) { }

        /** Description de l'examen préparé (envoyée juste après l'authentification). */
        default void examenInfo(String titre, int dureeMin, int nbQuestions) { }

        /**
         * Les questions de l'examen en cours.
         * @param reponsesSauvees réponses déjà enregistrées par le serveur (-1 = sans réponse)
         * @param envoye true si l'étudiant avait déjà envoyé ses réponses définitivement
         */
        default void questionsExamen(String titre, List<QuestionExamen> questions, int[] reponsesSauvees, boolean envoye) { }

        /** La note de l'étudiant (seulement si le professeur a choisi de l'afficher). */
        default void noteExamen(int score, int maximum) { }
    }

    /** Une question reçue (sans la bonne réponse). */
    public static final class QuestionExamen {
        public final int points;
        public final String enonce;
        public final String[] options;

        QuestionExamen(int points, String enonce, String[] options) {
            this.points = points;
            this.enonce = enonce;
            this.options = options;
        }
    }

    /** Un résultat passé de l'étudiant. */
    public static final class ResultatExamen {
        public final String examen;
        public final String date;
        public final int score;
        public final int maximum;
        public final int dureeSec;

        ResultatExamen(String examen, String date, int score, int maximum, int dureeSec) {
            this.examen = examen;
            this.date = date;
            this.score = score;
            this.maximum = maximum;
            this.dureeSec = dureeSec;
        }

        public double noteSur20() {
            return maximum == 0 ? 0 : score * 20.0 / maximum;
        }
    }

    // Réception d'un bloc de questions : EXAM_QCM, n x EXAM_Q, EXAM_QFIN (thread de lecture uniquement)
    private String titreQcm = "";
    private List<QuestionExamen> questionsEnCours = new ArrayList<>();

    /** Réponse du serveur à une présence. */
    public static final class Reponse {
        private final boolean succes;
        private final String message;

        Reponse(boolean succes, String message) {
            this.succes = succes;
            this.message = message;
        }

        /** @return true si le serveur a répondu "OK|...". */
        public boolean estSucces() {
            return succes;
        }

        /** @return le texte qui suit "OK|" ou "ERREUR|". */
        public String getMessage() {
            return message;
        }
    }

    // Élément de la file de réception : soit une ligne du serveur, soit la fin de la connexion
    private static final class Evenement {
        final String ligne;    // null si c'est la fin de la connexion
        final String raison;   // renseignée seulement si ligne == null

        Evenement(String ligne, String raison) {
            this.ligne = ligne;
            this.raison = raison;
        }
    }

    private final Ecouteur ecouteur;
    private final BlockingQueue<Evenement> reception = new LinkedBlockingQueue<>();

    private volatile Socket socket;
    private volatile PrintWriter out;
    private volatile boolean connecte = false;
    private volatile boolean fermetureVolontaire = false;
    private boolean dejaUtilisee = false;

    public ClientSession(Ecouteur ecouteur) {
        this.ecouteur = Objects.requireNonNull(ecouteur, "ecouteur");
    }

    /** @return la date et l'heure actuelles au format attendu : jj/mm/aaaa hh:mm */
    public static String dateHeureActuelle() {
        return LocalDateTime.now().format(FORMAT_DATE);
    }

    /** @return true tant que la connexion est établie. */
    public boolean estConnecte() {
        return connecte;
    }

    // ------------------------------------------------------------------
    // Connexion
    // ------------------------------------------------------------------

    /**
     * Ouvre la connexion (bloquant, au plus DELAI_CONNEXION_MS).
     * @throws IOException avec un message compréhensible par l'étudiant
     */
    public synchronized void connecter(String hote, int port) throws IOException {
        if (dejaUtilisee) {
            throw new IllegalStateException("Une ClientSession ne sert que pour une seule connexion.");
        }
        dejaUtilisee = true;

        Socket s = new Socket();
        socket = s;   // visible tout de suite : fermerImmediatement() peut annuler une connexion en cours
        try {
            InetSocketAddress adresse = new InetSocketAddress(hote, port);
            if (adresse.isUnresolved()) {
                throw new UnknownHostException(hote);
            }
            s.connect(adresse, DELAI_CONNEXION_MS);

            BufferedReader in = new BufferedReader(
                    new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            out = new PrintWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8), true);
            connecte = true;

            Thread lecteur = new Thread(() -> boucleLecture(in), "ClientSession-lecture");
            lecteur.setDaemon(true);   // ne maintient jamais la JVM en vie
            lecteur.start();
        } catch (IOException | IllegalArgumentException e) {
            fermerSocket();
            throw traduire(e, hote, port);
        }
    }

    private IOException traduire(Exception e, String hote, int port) {
        String cible = hote + ":" + port;
        if (fermetureVolontaire) {
            return new IOException("Connexion annulée.", e);
        }
        if (e instanceof UnknownHostException) {
            return new IOException("Adresse inconnue : « " + hote
                    + " ». Vérifiez l'adresse IP ou le nom du serveur.", e);
        }
        if (e instanceof ConnectException) {
            return new IOException("Connexion refusée : aucun serveur n'écoute sur " + cible
                    + ".\nVérifiez que le serveur est démarré et que l'adresse et le port sont corrects.", e);
        }
        if (e instanceof SocketTimeoutException) {
            return new IOException("Délai dépassé (" + DELAI_CONNEXION_MS / 1000 + " s) : le serveur "
                    + cible + " ne répond pas.\nVérifiez l'adresse IP, le réseau et le pare-feu.", e);
        }
        if (e instanceof NoRouteToHostException) {
            return new IOException("Aucune route vers " + hote + ".\nVérifiez l'adresse IP et votre réseau.", e);
        }
        if (e instanceof IllegalArgumentException) {
            return new IOException("Port invalide : " + port + " (entre 1 et 65535).", e);
        }
        return new IOException("Connexion impossible vers " + cible + " : " + e.getMessage(), e);
    }

    // ------------------------------------------------------------------
    // Lecture : UN SEUL thread lit le flux
    // ------------------------------------------------------------------

    private void boucleLecture(BufferedReader in) {
        String raison = "Connexion perdue : le serveur a fermé la connexion (il a peut-être été arrêté).";
        try {
            String ligne;
            while ((ligne = in.readLine()) != null) {
                if (Protocole.estMessagePousse(ligne)) {
                    traiterMessagePousse(ligne);      // ne passe PAS par la file des réponses
                } else {
                    reception.add(new Evenement(ligne, null));
                }
            }
        } catch (IOException e) {
            raison = "Connexion perdue : " + e.getMessage();
        }

        boolean volontaire = fermetureVolontaire;   // fermeture demandée par nous : ce n'est pas une "perte"
        connecte = false;
        fermerSocket();
        reception.add(new Evenement(null, volontaire ? "Connexion fermée." : raison));
        if (!volontaire) {
            ecouteur.connexionPerdue(raison);
        }
    }

    /** Messages que le serveur envoie de lui-même : examen et professeur. */
    private void traiterMessagePousse(String ligne) {
        try {
            if (ligne.equals(Protocole.EXAM_FIN)) {
                ecouteur.examenTermine();
            } else if (ligne.startsWith(Protocole.PREFIXE_EXAM_DEBUT)) {
                String[] p = ligne.split(Pattern.quote(Protocole.SEPARATEUR));
                int restant = Integer.parseInt(p[1].trim());
                int total = p.length > 2 ? Integer.parseInt(p[2].trim()) : restant;
                ecouteur.examenDemarre(restant, Math.max(total, restant));
            } else if (ligne.startsWith(Protocole.PREFIXE_MESSAGE)) {
                ecouteur.messageProfesseur(ligne.substring(Protocole.PREFIXE_MESSAGE.length()));
            } else if (ligne.startsWith(Protocole.PREFIXE_EXAM_INFO)) {
                String[] p = ligne.substring(Protocole.PREFIXE_EXAM_INFO.length()).split("\\|", -1);
                ecouteur.examenInfo(p[0], Integer.parseInt(p[1].trim()), Integer.parseInt(p[2].trim()));
            } else if (ligne.startsWith(Protocole.PREFIXE_EXAM_QCM)) {
                String[] p = ligne.substring(Protocole.PREFIXE_EXAM_QCM.length()).split("\\|", -1);
                titreQcm = p[0];
                questionsEnCours = new ArrayList<>();
            } else if (ligne.startsWith(Protocole.PREFIXE_EXAM_Q)) {
                String[] p = ligne.substring(Protocole.PREFIXE_EXAM_Q.length()).split("\\|", -1);
                questionsEnCours.add(new QuestionExamen(Integer.parseInt(p[1].trim()), p[2],
                        new String[] {p[3], p[4], p[5], p[6]}));
            } else if (ligne.startsWith(Protocole.PREFIXE_EXAM_QFIN)) {
                String[] p = ligne.substring(Protocole.PREFIXE_EXAM_QFIN.length()).split("\\|", -1);
                int[] sauvees = parserReponses(p[0], questionsEnCours.size());
                boolean envoye = p.length > 1 && p[1].trim().equals("1");
                List<QuestionExamen> bloc = questionsEnCours;
                questionsEnCours = new ArrayList<>();
                ecouteur.questionsExamen(titreQcm, bloc, sauvees, envoye);
            } else if (ligne.startsWith(Protocole.PREFIXE_NOTE)) {
                String[] p = ligne.substring(Protocole.PREFIXE_NOTE.length()).split("\\|", -1);
                ecouteur.noteExamen(Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim()));
            }
        } catch (RuntimeException e) {
            // ligne mal formée : ignorée, le thread de lecture doit continuer
        }
    }

    private static int[] parserReponses(String texte, int n) {
        int[] r = new int[n];
        java.util.Arrays.fill(r, -1);
        String[] morceaux = texte.isEmpty() ? new String[0] : texte.split(",");
        for (int i = 0; i < n && i < morceaux.length; i++) {
            r[i] = Integer.parseInt(morceaux[i].trim());
        }
        return r;
    }

    // ------------------------------------------------------------------
    // Authentification, réponses, résultats
    // ------------------------------------------------------------------

    /**
     * Authentifie l'étudiant (matricule + code d'accès donné par le professeur).
     * En cas de succès, getMessage() vaut « prénom|NOM ». Bloquant, hors EDT.
     */
    public synchronized Reponse authentifier(String matricule, String code) throws IOException {
        return echanger(Protocole.PREFIXE_AUTH + Protocole.champ(matricule) + Protocole.SEPARATEUR + Protocole.champ(code));
    }

    /** Envoie les réponses (une par question, -1 = sans réponse). definitif = envoi final. */
    public synchronized Reponse envoyerReponses(int[] reponses, boolean definitif) throws IOException {
        StringBuilder sb = new StringBuilder(Protocole.PREFIXE_REPONSES).append(definitif ? "1" : "0").append('|');
        for (int i = 0; i < reponses.length; i++) {
            sb.append(i == 0 ? "" : ",").append(reponses[i]);
        }
        return echanger(sb.toString());
    }

    /** Les résultats passés de l'étudiant, plus récents d'abord. */
    public synchronized List<ResultatExamen> mesResultats() throws IOException {
        Reponse r = echanger(Protocole.MES_RESULTATS);
        if (!r.estSucces()) {
            throw new IOException(r.getMessage());
        }
        List<ResultatExamen> liste = new ArrayList<>();
        if (!r.getMessage().isEmpty()) {
            for (String ligne : r.getMessage().split("~")) {
                String[] p = ligne.split(";", -1);
                try {
                    liste.add(new ResultatExamen(p[0], p[1], Integer.parseInt(p[2]), Integer.parseInt(p[3]),
                            Integer.parseInt(p[4])));
                } catch (RuntimeException e) {
                    // ligne illisible : ignorée
                }
            }
        }
        return liste;
    }

    // ------------------------------------------------------------------
    // Envoi d'une présence
    // ------------------------------------------------------------------

    /**
     * Envoie une présence et ATTEND la réponse du serveur (bloquant, au plus DELAI_REPONSE_MS).
     * @return la réponse du serveur (succès OK|... ou refus ERREUR|...)
     * @throws IOException si la communication échoue : la session est alors fermée
     */
    public synchronized Reponse envoyer(Presence presence) throws IOException {
        return echanger(presence.versProtocole());   // format exact attendu par le serveur
    }

    /**
     * Pose une question au professeur ("QUESTION|texte") et attend l'accusé du serveur.
     * Même règles que envoyer() : bloquant, hors EDT.
     */
    public synchronized Reponse envoyerQuestion(String texte) throws IOException {
        return echanger(Protocole.PREFIXE_QUESTION + Protocole.uneLigne(texte));
    }

    /** Écrit une ligne puis attend LA réponse (OK|... ou ERREUR|...) dans la file. */
    private Reponse echanger(String ligneAEnvoyer) throws IOException {
        if (!connecte) {
            throw new IOException("Pas de connexion avec le serveur.");
        }
        PrintWriter ecriture = out;
        ecriture.println(ligneAEnvoyer);
        if (ecriture.checkError()) {
            fermerImmediatement();
            throw new IOException("Connexion perdue : l'envoi vers le serveur a échoué.");
        }

        Evenement evenement;
        try {
            evenement = reception.poll(DELAI_REPONSE_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fermerImmediatement();
            throw new IOException("Attente de la réponse interrompue.");
        }

        if (evenement == null) {
            // Sans réponse, on ne sait pas si le serveur répondra plus tard : on ferme pour qu'une
            // réponse tardive ne soit jamais prise pour la réponse d'une AUTRE présence.
            fermerImmediatement();
            throw new IOException("Le serveur n'a pas répondu dans les " + DELAI_REPONSE_MS / 1000
                    + " secondes : la connexion a été fermée.");
        }
        if (evenement.ligne == null) {
            throw new IOException(evenement.raison);
        }
        return analyser(evenement.ligne);
    }

    // Même règle que ClientExamen.afficherReponse() : "OK|message" = succès, tout le reste = échec
    private static Reponse analyser(String ligne) {
        String[] parties = ligne.split(Pattern.quote(Protocole.SEPARATEUR), 2);
        String message = parties.length > 1 ? parties[1] : ligne;
        return new Reponse(parties[0].equals(Protocole.OK), message);
    }

    // ------------------------------------------------------------------
    // Déconnexion
    // ------------------------------------------------------------------

    /**
     * Déconnexion polie : envoie QUIT, attend AU_REVOIR (au plus 1,5 s), puis ferme.
     * Bloquant : à appeler hors de l'EDT.
     */
    public void deconnecter() {
        if (socket == null) {
            return;
        }
        if (connecte && !fermetureVolontaire) {
            fermetureVolontaire = true;   // la fin de flux qui va suivre n'est pas une "perte"
            PrintWriter ecriture = out;
            if (ecriture != null) {
                ecriture.println(Protocole.QUIT);
                if (!ecriture.checkError()) {
                    attendreAuRevoir();
                }
            }
        }
        connecte = false;
        fermerSocket();
    }

    private void attendreAuRevoir() {
        long limite = System.currentTimeMillis() + DELAI_AU_REVOIR_MS;
        try {
            while (true) {
                long reste = limite - System.currentTimeMillis();
                if (reste <= 0) {
                    return;
                }
                Evenement e = reception.poll(reste, TimeUnit.MILLISECONDS);
                if (e == null || e.ligne == null || Protocole.AU_REVOIR.equals(e.ligne)) {
                    return;   // AU_REVOIR reçu, délai écoulé ou connexion déjà fermée
                }
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Ferme tout de suite, sans QUIT, depuis N'IMPORTE QUEL thread : débloque une connexion ou
     * une attente de réponse en cours. Utilisée à la fermeture de la fenêtre.
     */
    public void fermerImmediatement() {
        fermetureVolontaire = true;
        connecte = false;
        fermerSocket();
    }

    private void fermerSocket() {
        Socket s = socket;
        if (s != null) {
            try {
                s.close();   // fermer le socket fait aussi lever une exception à readLine() du thread de lecture
            } catch (IOException e) {
                // déjà fermé : rien à faire
            }
        }
    }
}