package common;

/**
 * Constantes du protocole TCP, partagées par le client ET le serveur.
 *
 * Cette classe ne CHANGE PAS le protocole : elle regroupe en un seul endroit des
 * valeurs qui étaient auparavant écrites en dur dans plusieurs classes.
 *
 * Rappel du protocole (une ligne de texte = un message) :
 *   Client -> Serveur : matricule|nom|module|date|statut   (construit par Presence.versProtocole())
 *   Serveur -> Client : OK|message   ou   ERREUR|message
 *   Client -> Serveur : QUIT         Serveur -> Client : AU_REVOIR
 */
public final class Protocole {

    /** Port d'écoute du serveur. */
    public static final int PORT = 5000;

    /** Sépare le mot-clé de la réponse du message : "OK|..." ou "ERREUR|...". */
    public static final String SEPARATEUR = "|";

    // ----- Réponses du serveur -----
    public static final String OK = "OK";
    public static final String ERREUR = "ERREUR";
    public static final String PREFIXE_OK = OK + SEPARATEUR;          // "OK|"
    public static final String PREFIXE_ERREUR = ERREUR + SEPARATEUR;  // "ERREUR|"

    // ----- Fin de session -----
    public static final String QUIT = "QUIT";            // envoyé par le client
    public static final String AU_REVOIR = "AU_REVOIR";  // réponse du serveur

    // ----- Examen et échanges avec le professeur (v2) -----
    /** Client -> Serveur : "QUESTION|texte" (question posée au professeur). */
    public static final String QUESTION = "QUESTION";
    /** Serveur -> Client : "EXAM_DEBUT|secondesRestantes|secondesTotales" (début, ou état à la connexion). */
    public static final String EXAM_DEBUT = "EXAM_DEBUT";
    /** Serveur -> Client : "EXAM_FIN" (l'examen est terminé). */
    public static final String EXAM_FIN = "EXAM_FIN";
    /** Serveur -> Client : "MESSAGE|texte" (réponse ou annonce du professeur). */
    public static final String MESSAGE = "MESSAGE";

    // ----- Authentification, examen à questions, résultats (v3) -----
    /** Client -> Serveur : "AUTH|matricule|code". Réponse : "OK|prénom|NOM" ou "ERREUR|...". */
    public static final String AUTH = "AUTH";
    /** Client -> Serveur : "REPONSES|fin|r1,r2,..." (fin = 1 pour l'envoi définitif, réponse -1 = sans réponse). */
    public static final String REPONSES = "REPONSES";
    /** Client -> Serveur : "MES_RESULTATS". Réponse : "OK|examen;date;score;max;durée~...". */
    public static final String MES_RESULTATS = "MES_RESULTATS";
    /** Serveur -> Client : "EXAM_INFO|titre|duréeMinutes|nbQuestions" (examen préparé). */
    public static final String EXAM_INFO = "EXAM_INFO";
    /** Serveur -> Client : "EXAM_QCM|titre|n", puis n lignes "EXAM_Q|i|points|énoncé|A|B|C|D", puis "EXAM_QFIN|réponsesSauvées". */
    public static final String EXAM_QCM = "EXAM_QCM";
    public static final String EXAM_Q = "EXAM_Q";
    public static final String EXAM_QFIN = "EXAM_QFIN";
    /** Serveur -> Client : "NOTE|score|maximum" (si le professeur affiche les notes). */
    public static final String NOTE = "NOTE";

    public static final String PREFIXE_AUTH = AUTH + SEPARATEUR;
    public static final String PREFIXE_REPONSES = REPONSES + SEPARATEUR;
    public static final String PREFIXE_EXAM_INFO = EXAM_INFO + SEPARATEUR;
    public static final String PREFIXE_EXAM_QCM = EXAM_QCM + SEPARATEUR;
    public static final String PREFIXE_EXAM_Q = EXAM_Q + SEPARATEUR;
    public static final String PREFIXE_EXAM_QFIN = EXAM_QFIN + SEPARATEUR;
    public static final String PREFIXE_NOTE = NOTE + SEPARATEUR;

    public static final String PREFIXE_QUESTION = QUESTION + SEPARATEUR;
    public static final String PREFIXE_EXAM_DEBUT = EXAM_DEBUT + SEPARATEUR;
    public static final String PREFIXE_MESSAGE = MESSAGE + SEPARATEUR;

    /** Taille maximale d'une question ou d'un message, en caractères. */
    public static final int LONGUEUR_MAX_TEXTE = 300;

    /**
     * @return true si la ligne envoyée par le serveur est un message "poussé" (examen, message
     *         du professeur) et non la réponse à une requête du client.
     */
    public static boolean estMessagePousse(String ligne) {
        return ligne.equals(EXAM_FIN) || ligne.startsWith(PREFIXE_EXAM_DEBUT)
                || ligne.startsWith(PREFIXE_MESSAGE) || ligne.startsWith(PREFIXE_EXAM_INFO)
                || ligne.startsWith(PREFIXE_EXAM_QCM) || ligne.startsWith(PREFIXE_EXAM_Q)
                || ligne.startsWith(PREFIXE_EXAM_QFIN) || ligne.startsWith(PREFIXE_NOTE);
    }

    /** Met un texte libre sur UNE seule ligne et limite sa longueur (un message = une ligne). */
    public static String uneLigne(String texte) {
        String t = texte == null ? "" : texte.replace('\r', ' ').replace('\n', ' ').trim();
        return t.length() > LONGUEUR_MAX_TEXTE ? t.substring(0, LONGUEUR_MAX_TEXTE) : t;
    }

    /** Un champ d'une ligne du protocole : sans '|' ni retour à la ligne. */
    public static String champ(String texte) {
        return texte == null ? "" : texte.replace('|', '/').replace('\r', ' ').replace('\n', ' ').trim();
    }

    // Classe utilitaire : on ne crée jamais d'objet Protocole.
    private Protocole() {
    }
}