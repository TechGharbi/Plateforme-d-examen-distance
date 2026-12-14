package server;

import model.Presence;

/**
 * Interface par laquelle le serveur PRÉVIENT l'extérieur de ce qui se passe.
 *
 * Le serveur n'affiche rien lui-même : il appelle ces méthodes. En mode console, un écouteur
 * affiche du texte. Plus tard, l'interface graphique (Swing) implémentera cette interface
 * pour mettre à jour ses composants. Le serveur reste ainsi indépendant de toute interface.
 *
 * ATTENTION (threads) : ces méthodes sont appelées depuis les threads du serveur
 * (thread d'acceptation, un thread par client), JAMAIS depuis le thread Swing (EDT).
 * Une interface Swing devra donc utiliser SwingUtilities.invokeLater(...) avant de modifier
 * un composant. De plus, ces méthodes doivent être rapides, ne pas lever d'exception et ne pas
 * attendre l'EDT (pas de invokeAndWait).
 *
 * Pour un même client, l'ordre des événements est toujours :
 * clientConnecte, puis (présences enregistrées), puis clientDeconnecte.
 */
public interface ServerListener {

    /** Le serveur est démarré et accepte les connexions. @param port port d'écoute réel */
    void serveurDemarre(int port);

    /** Le serveur est arrêté : tous ses clients sont déconnectés et le port est libéré. */
    void serveurArrete();

    /**
     * Un client vient de se connecter.
     * @param numero  numéro d'ordre du client (1, 2, 3, ...)
     * @param adresse adresse du client, sous la forme "ip:port"
     */
    void clientConnecte(int numero, String adresse);

    /**
     * Un client est déconnecté (appelé exactement une fois par client).
     * @param motif texte décrivant la raison (fin normale, coupure, arrêt du serveur...)
     */
    void clientDeconnecte(int numero, String adresse, String motif);

    /** Une présence valide a été enregistrée dans le fichier et acquittée auprès du client. */
    void presenceEnregistree(int numero, String adresse, Presence presence);

    /** Une erreur s'est produite (données invalides, erreur d'écriture, port occupé...). */
    void erreur(String message);

    // ----- Examen et questions (v2) : méthodes par défaut, les anciens écouteurs restent valides -----

    /** Un étudiant pose une question au professeur. */
    default void questionRecue(int numero, String adresse, String etudiant, String question) { }

    /** Le professeur a démarré l'examen. @param dureeSecondes durée totale */
    default void examenDemarre(int dureeSecondes) { }

    /** L'examen est terminé (fin du temps ou arrêt par le professeur). */
    default void examenTermine() { }

    /** Une nouvelle session de présence a commencé : les présences précédentes sont archivées. */
    default void sessionChangee() { }
}