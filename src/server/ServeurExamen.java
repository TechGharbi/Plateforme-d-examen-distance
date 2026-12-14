package server;

import java.io.IOException;
import java.net.BindException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Iterator;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import common.Protocole;
import model.Etudiant;
import model.ExamenDef;
import model.Presence;
import model.Resultat;
import storage.Database;
import storage.PresenceFileManager;

/**
 * Serveur central de la plateforme d'examen.
 *
 * Le serveur est maintenant un OBJET pilotable : demarrer(), arreter(), isRunning().
 * Il n'affiche rien lui-même : il prévient un ServerListener (console aujourd'hui,
 * interface Swing demain). La méthode main() reste disponible pour le mode console.
 *
 * Fonctionnement :
 *  - demarrer() ouvre le ServerSocket puis lance UN thread d'acceptation (accept() est
 *    bloquant : il ne doit jamais s'exécuter dans le thread principal ou le thread Swing) ;
 *  - ce thread crée un ClientHandler (un thread) par client connecté ;
 *  - arreter() ferme le ServerSocket (ce qui réveille accept()) et les sockets des clients
 *    (ce qui réveille leurs readLine()), puis attend la fin des threads.
 *
 * demarrer() et arreter() sont prévus pour être appelés depuis un seul thread à la fois
 * (par exemple le thread qui traite les boutons de l'interface).
 */
public class ServeurExamen {

    public static final String FICHIER = "examen.db";

    private static final DateTimeFormatter FORMAT_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    // Délai maximum d'attente de la fin d'un thread lors de l'arrêt (join avec délai : aucun
    // Thread.sleep, et aucun risque de rester bloqué indéfiniment)
    private static final long DELAI_ARRET_MS = 2000;

    private final int port;
    private final PresenceFileManager gestionnaire;
    private final ServerListener listener;

    // ---- État du serveur : protégé par le verrou de l'objet (synchronized) ----
    private ServerSocket serveur;            // null = serveur arrêté
    private Thread threadAcceptation;
    private final List<ClientHandler> clients = new ArrayList<>();
    private int numeroClient = 0;

    // ---- Examen : protégé par le même verrou ----
    private boolean examenEnCours = false;
    private long examenFinMs = 0;
    private int examenDureeSec = 0;
    private ScheduledExecutorService minuteurExamen;
    private ScheduledFuture<?> tacheFinExamen;
    private SessionExamen session;                               // null = pas d'examen en cours
    private volatile boolean afficherNotes = true;      // note visible par l'étudiant dès son envoi
    private final Map<String, ClientHandler> connectes = new HashMap<>();   // matricule (minuscules) -> poste authentifié

    /**
     * @param port         port d'écoute (Protocole.PORT en usage normal)
     * @param gestionnaire gestionnaire du fichier, partagé par tous les clients
     * @param listener     destinataire des événements (ne doit pas être null)
     */
    public ServeurExamen(int port, PresenceFileManager gestionnaire, ServerListener listener) {
        this.port = port;
        this.gestionnaire = Objects.requireNonNull(gestionnaire, "gestionnaire");
        this.listener = Objects.requireNonNull(listener, "listener");
    }

    // ------------------------------------------------------------------
    // Démarrage / arrêt
    // ------------------------------------------------------------------

    /**
     * Démarre le serveur. Les erreurs (port occupé...) sont signalées à l'écouteur.
     * @return true si le serveur est en marche à la fin de l'appel (y compris s'il l'était déjà)
     */
    public boolean demarrer() {
        String messageErreur = null;
        ServerSocket ss = null;
        Thread acceptation = null;
        int portReel = port;

        synchronized (this) {
            if (serveur != null) {
                return true;                       // déjà démarré
            }
            try {
                // 1. Création du ServerSocket lié au port
                ss = new ServerSocket(port);
                final ServerSocket socketServeur = ss;
                // 2. Le thread d'acceptation (créé ici, lancé plus bas)
                acceptation = new Thread(() -> boucleAcceptation(socketServeur), "ServeurExamen-accept");
                serveur = ss;
                threadAcceptation = acceptation;
                portReel = ss.getLocalPort();
            } catch (BindException e) {
                messageErreur = "Impossible de démarrer : le port " + port
                        + " est déjà utilisé (un autre serveur est peut-être déjà lancé).";
            } catch (IOException e) {
                messageErreur = "Erreur fatale du serveur : " + e.getMessage();
            }
        }

        if (messageErreur != null) {
            listener.erreur(messageErreur);
            return false;
        }
        // L'événement "démarré" est émis AVANT le lancement du thread d'acceptation :
        // aucun événement "client connecté" ne peut donc le précéder.
        listener.serveurDemarre(portReel);
        acceptation.start();
        return true;
    }

    /**
     * Arrête le serveur proprement : ferme le ServerSocket et les connexions des clients,
     * attend la fin des threads (au plus DELAI_ARRET_MS chacun), puis prévient l'écouteur.
     * Ne fait rien si le serveur est déjà arrêté. Le serveur peut ensuite être redémarré.
     */
    public void arreter() {
        terminerExamen();      // corrige et enregistre les réponses avant de couper les connexions
        ServerSocket ss;
        Thread acceptation;
        List<ClientHandler> aDeconnecter;

        synchronized (this) {
            if (serveur == null) {
                return;                            // déjà arrêté
            }
            ss = serveur;
            acceptation = threadAcceptation;
            aDeconnecter = new ArrayList<>(clients);
            serveur = null;                        // à partir d'ici : isRunning() == false
            examenEnCours = false;                 // l'arrêt du serveur met fin à l'examen
            if (minuteurExamen != null) {
                minuteurExamen.shutdownNow();
                minuteurExamen = null;
                tacheFinExamen = null;
            }
            threadAcceptation = null;
            clients.clear();
        }

        // 1. Fermer le ServerSocket : accept() lève une exception et le thread d'acceptation
        //    se termine (il constate que le socket est fermé)
        try {
            ss.close();
        } catch (IOException e) {
            listener.erreur("Erreur lors de la fermeture du ServerSocket : " + e.getMessage());
        }

        // 2. Fermer les sockets des clients : leurs readLine() bloqués sont débloqués
        for (ClientHandler client : aDeconnecter) {
            client.fermer();
        }

        // 3. Attendre la fin des threads (délai maximum) : après arreter(), plus aucun thread
        //    du serveur ne travaille, et tous les événements clientDeconnecte ont été émis
        attendreFin(acceptation);
        for (ClientHandler client : aDeconnecter) {
            attendreFin(client);
        }

        listener.serveurArrete();
    }

    private void attendreFin(Thread thread) {
        if (thread == null || thread == Thread.currentThread()) {
            return;   // on ne peut pas attendre sa propre fin
        }
        try {
            thread.join(DELAI_ARRET_MS);
            if (thread.isAlive()) {
                listener.erreur("Le thread " + thread.getName()
                        + " ne s'est pas arrêté dans le délai imparti.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();   // on conserve l'information d'interruption
        }
    }

    // ------------------------------------------------------------------
    // État
    // ------------------------------------------------------------------

    /** @return true si le serveur est démarré. */
    public synchronized boolean isRunning() {
        return serveur != null;
    }

    /** @return le port d'écoute réel si le serveur est démarré, sinon le port configuré. */
    public synchronized int getPort() {
        return serveur != null ? serveur.getLocalPort() : port;
    }

    /** @return le nombre de clients actuellement connectés. */
    public synchronized int getNombreClients() {
        int nombre = 0;
        for (ClientHandler client : clients) {
            if (!client.estTermine()) {
                nombre++;
            }
        }
        return nombre;
    }

    // ------------------------------------------------------------------
    // Examen, messages du professeur (appelables depuis n'importe quel thread)
    // ------------------------------------------------------------------

    /** @return la base de données (étudiants, examen, résultats). */
    public Database getBase() {
        return gestionnaire.getBase();
    }

    /**
     * Démarre l'examen : les questions préparées par le professeur sont figées et envoyées aux
     * étudiants authentifiés (et à ceux qui se connecteront ensuite). L'examen se termine tout
     * seul à la fin du temps ; les réponses sont alors corrigées et enregistrées.
     * @return false si le serveur est arrêté, si un examen est déjà en cours ou si la durée est invalide
     */
    public boolean demarrerExamen(int minutes) {
        if (minutes < 1 || minutes > 600) {
            return false;
        }
        ExamenDef def;
        try {
            def = gestionnaire.getBase().examen();
        } catch (SQLException e) {
            listener.erreur("Impossible de lire l'examen dans la base : " + e.getMessage());
            return false;
        }
        synchronized (this) {
            if (serveur == null || examenEnCours) {
                return false;
            }
        }
        // Un examen a déjà été terminé dans la session courante : le nouvel examen commence avec
        // des présences propres (les anciennes sont archivées dans la base)
        try {
            if (gestionnaire.getBase().sessionTerminee()) {
                ouvrirNouvelleSession();
            }
        } catch (SQLException e) {
            listener.erreur("Impossible d'ouvrir une nouvelle session : " + e.getMessage());
            return false;
        }
        int total = minutes * 60;
        List<ClientHandler> cibles;
        synchronized (this) {
            if (serveur == null || examenEnCours) {
                return false;
            }
            examenEnCours = true;
            session = new SessionExamen(def);
            examenDureeSec = total;
            examenFinMs = System.currentTimeMillis() + total * 1000L;
            if (minuteurExamen == null) {
                minuteurExamen = Executors.newSingleThreadScheduledExecutor(r -> {
                    Thread t = new Thread(r, "ServeurExamen-minuteur");
                    t.setDaemon(true);
                    return t;
                });
            }
            tacheFinExamen = minuteurExamen.schedule(this::terminerExamen, total, TimeUnit.SECONDS);
            cibles = new ArrayList<>(connectes.values());
        }
        for (ClientHandler client : cibles) {
            envoyerEtatExamen(client, client.getEtudiant());
        }
        listener.examenDemarre(total);
        return true;
    }

    /**
     * Termine l'examen (professeur ou minuteur) : fin pour tous, correction, enregistrement des
     * résultats et, si le professeur l'a choisi, envoi de la note à chaque étudiant.
     * @return false s'il n'y avait pas d'examen en cours
     */
    public boolean terminerExamen() {
        List<ClientHandler> tous;
        List<ClientHandler> authentifies;
        SessionExamen fin;
        synchronized (this) {
            if (!examenEnCours) {
                return false;
            }
            examenEnCours = false;
            fin = session;
            session = null;
            if (tacheFinExamen != null) {
                tacheFinExamen.cancel(false);
                tacheFinExamen = null;
            }
            tous = new ArrayList<>(clients);
            authentifies = new ArrayList<>(connectes.values());
        }
        for (ClientHandler client : tous) {
            client.envoyer(Protocole.EXAM_FIN);
        }
        try {
            gestionnaire.getBase().marquerSessionTerminee();
        } catch (SQLException e) {
            listener.erreur("Impossible de marquer la session comme terminée : " + e.getMessage());
        }
        if (fin != null) {
            List<Resultat> resultats = fin.noter();   // seulement ceux qui n'avaient pas envoyé leurs réponses
            try {
                gestionnaire.getBase().ajouterResultats(resultats, afficherNotes);
            } catch (SQLException e) {
                listener.erreur("Les résultats n'ont pas pu être enregistrés : " + e.getMessage());
            }
            if (afficherNotes) {
                for (ClientHandler client : authentifies) {
                    Etudiant e = client.getEtudiant();
                    for (Resultat r : resultats) {
                        if (e != null && r.getMatricule().equalsIgnoreCase(e.getMatricule())) {
                            client.envoyer(Protocole.PREFIXE_NOTE + r.getScore() + "|" + r.getMaximum());
                        }
                    }
                }
            }
        }
        listener.examenTermine();
        return true;
    }

    /**
     * Nouvelle session de présence (nouvel examen) : les présences actuelles sont archivées et
     * l'affichage repart de zéro ; les étudiants actuellement connectés sont enregistrés de nouveau.
     * @return false si un examen est en cours ou si la base est inaccessible
     */
    public boolean nouvelleSession() {
        synchronized (this) {
            if (examenEnCours) {
                return false;
            }
        }
        try {
            ouvrirNouvelleSession();
            return true;
        } catch (SQLException e) {
            listener.erreur("Impossible d'ouvrir une nouvelle session : " + e.getMessage());
            return false;
        }
    }

    private void ouvrirNouvelleSession() throws SQLException {
        gestionnaire.getBase().nouvelleSession();
        List<ClientHandler> enLigne;
        synchronized (this) {
            enLigne = new ArrayList<>(connectes.values());
        }
        String titre = titreExamen("Examen");
        String date = LocalDateTime.now().format(FORMAT_DATE);
        for (ClientHandler client : enLigne) {
            Etudiant e = client.getEtudiant();
            if (e == null) {
                continue;
            }
            Presence p = new Presence(e.getMatricule(), e.nomComplet(), titre, date, Presence.STATUT_PRESENT);
            try {
                if (!gestionnaire.dejaEnregistree(p)) {
                    gestionnaire.ajouter(p);
                    listener.presenceEnregistree(client.getNumero(), client.getAdresse(), p);
                }
            } catch (IOException ex) {
                listener.erreur("Présence non enregistrée pour " + e.getMatricule() + " : " + ex.getMessage());
            }
        }
        listener.sessionChangee();
    }

    public synchronized boolean isExamenEnCours() {
        return examenEnCours;
    }

    /** @return les secondes restantes de l'examen, ou -1 s'il n'y a pas d'examen en cours. */
    public synchronized int getExamenRestantSec() {
        if (!examenEnCours) {
            return -1;
        }
        long reste = examenFinMs - System.currentTimeMillis();
        return (int) Math.max(0, (reste + 999) / 1000);
    }

    /**
     * Le professeur choisit si chaque étudiant voit sa note (dès qu'il envoie ses réponses, ou à la
     * fin du temps pour les autres). Cocher la case publie aussi les notes déjà calculées.
     */
    public void setAfficherNotes(boolean valeur) {
        afficherNotes = valeur;
        if (valeur) {
            try {
                gestionnaire.getBase().publierResultats();
            } catch (SQLException e) {
                listener.erreur("Les notes n'ont pas pu être publiées : " + e.getMessage());
            }
        }
    }

    public boolean isAfficherNotes() {
        return afficherNotes;
    }

    /** @return la ligne EXAM_INFO décrivant l'examen préparé. */
    String messageInfoExamen() {
        try {
            ExamenDef def = gestionnaire.getBase().examen();
            return Protocole.PREFIXE_EXAM_INFO + Protocole.champ(def.getTitre()) + "|" + def.getDureeMin()
                    + "|" + def.getQuestions().size();
        } catch (SQLException e) {
            return null;
        }
    }

    /** @return le titre de l'examen préparé (ou le texte donné si la base est illisible). */
    String titreExamen(String parDefaut) {
        try {
            return gestionnaire.getBase().examen().getTitre();
        } catch (SQLException e) {
            return parDefaut;
        }
    }

    /** Envoie à un poste authentifié l'état de l'examen en cours (temps restant + questions). */
    void envoyerEtatExamen(ClientHandler client, Etudiant etudiant) {
        List<String> lignes;
        synchronized (this) {
            if (!examenEnCours || session == null || etudiant == null) {
                return;
            }
            client.envoyer(Protocole.PREFIXE_EXAM_DEBUT + getExamenRestantSec() + Protocole.SEPARATEUR + examenDureeSec);
            lignes = session.lignes(etudiant);
        }
        for (String ligne : lignes) {
            client.envoyer(ligne);
        }
    }

    /** @return null si les réponses sont enregistrées, sinon la raison du refus. */
    String enregistrerReponses(Etudiant etudiant, int[] valeurs, boolean definitif) {
        Resultat resultat = null;
        ClientHandler poste;
        synchronized (this) {
            if (!examenEnCours || session == null) {
                return "Aucun examen en cours.";
            }
            String refus = session.enregistrer(etudiant, valeurs, definitif);
            if (refus != null) {
                return refus;
            }
            if (definitif) {
                resultat = session.noterUn(etudiant);   // correction immédiate : pas besoin d'attendre la fin du temps
            }
            poste = connectes.get(etudiant.getMatricule().toLowerCase(Locale.ROOT));
        }
        if (resultat != null) {
            boolean publie = afficherNotes;
            try {
                gestionnaire.getBase().ajouterResultats(java.util.Collections.singletonList(resultat), publie);
            } catch (SQLException e) {
                listener.erreur("Résultat non enregistré pour " + etudiant.getMatricule() + " : " + e.getMessage());
            }
            if (publie && poste != null) {
                poste.envoyer(Protocole.PREFIXE_NOTE + resultat.getScore() + "|" + resultat.getMaximum());
            }
        }
        return null;
    }

    /** Un seul poste par matricule : un ancien poste avec le même matricule est déconnecté. */
    void prendreMatricule(String matricule, ClientHandler client) {
        ClientHandler ancien;
        synchronized (this) {
            ancien = connectes.put(matricule.toLowerCase(Locale.ROOT), client);
        }
        if (ancien != null && ancien != client) {
            ancien.envoyer(Protocole.PREFIXE_MESSAGE + "Ce compte vient de se connecter depuis un autre poste.");
            ancien.fermer();
        }
    }

    void libererMatricule(String matricule, ClientHandler client) {
        synchronized (this) {
            connectes.remove(matricule.toLowerCase(Locale.ROOT), client);
        }
    }

    /** Envoie un message du professeur à tous les postes. @return le nombre de postes joints */
    public int diffuser(String texte) {
        String message = Protocole.PREFIXE_MESSAGE + Protocole.uneLigne(texte);
        List<ClientHandler> cibles;
        synchronized (this) {
            cibles = new ArrayList<>(clients);
        }
        int joints = 0;
        for (ClientHandler client : cibles) {
            if (client.envoyer(message)) {
                joints++;
            }
        }
        return joints;
    }

    /** Répond à un seul poste (numéro donné par questionRecue). @return false s'il n'est plus connecté */
    public boolean repondre(int numero, String texte) {
        ClientHandler cible = null;
        synchronized (this) {
            for (ClientHandler client : clients) {
                if (client.getNumero() == numero) {
                    cible = client;
                    break;
                }
            }
        }
        return cible != null && cible.envoyer(Protocole.PREFIXE_MESSAGE + Protocole.uneLigne(texte));
    }

    // ------------------------------------------------------------------
    // Thread d'acceptation
    // ------------------------------------------------------------------

    /** Exécutée dans le thread d'acceptation : attend les clients tant que le socket est ouvert. */
    private void boucleAcceptation(ServerSocket ss) {
        while (!ss.isClosed()) {
            try {
                // accept() BLOQUE jusqu'à l'arrivée d'une connexion, puis retourne
                // un Socket dédié à ce client
                Socket socket = ss.accept();
                nouvelleConnexion(ss, socket);
            } catch (IOException e) {
                if (ss.isClosed()) {
                    break;   // fermeture demandée par arreter() : fin normale
                }
                // Une erreur sur UNE connexion ne doit pas arrêter le serveur
                listener.erreur("Erreur lors de l'acceptation d'une connexion : " + e.getMessage());
            }
        }
    }

    private void nouvelleConnexion(ServerSocket ss, Socket socket) {
        synchronized (this) {
            if (serveur != ss) {
                // arreter() a été appelé entre accept() et ici : on refuse ce client
                try {
                    socket.close();
                } catch (IOException e) {
                    // rien à faire
                }
                return;
            }
            retirerClientsTermines();
            numeroClient++;
            ClientHandler handler = new ClientHandler(socket, numeroClient, gestionnaire, listener, this);
            clients.add(handler);
            // Un thread par client : le serveur retourne tout de suite à accept().
            // start() est appelé sous le verrou : arreter() verra donc toujours ce client.
            handler.start();
        }
    }

    // Évite que la liste grossisse indéfiniment : on retire les clients déjà partis
    private void retirerClientsTermines() {
        Iterator<ClientHandler> it = clients.iterator();
        while (it.hasNext()) {
            if (it.next().estTermine()) {
                it.remove();
            }
        }
    }

    // ------------------------------------------------------------------
    // Mode console
    // ------------------------------------------------------------------

    public static void main(String[] args) {
        System.out.println("=== Serveur de la plateforme d'examen ===");
        // Gestionnaire unique du fichier, partagé par tous les ClientHandler
        PresenceFileManager gestionnaire = new PresenceFileManager(FICHIER);
        afficherPresencesExistantes(gestionnaire);

        ServeurExamen serveur = new ServeurExamen(Protocole.PORT, gestionnaire, new EcouteurConsole());
        // Le thread d'acceptation (non daemon) maintient le programme en vie après la fin de main()
        serveur.demarrer();
    }

    /**
     * Affiche le nombre de présences déjà enregistrées. Le comptage est délégué à
     * PresenceFileManager : cette classe ne lit plus le fichier elle-même.
     */
    private static void afficherPresencesExistantes(PresenceFileManager gestionnaire) {
        if (!gestionnaire.existe()) {
            System.out.println("Aucune présence enregistrée pour l'instant ("
                    + FICHIER + " sera créé au premier enregistrement).");
            return;
        }
        try {
            System.out.println(gestionnaire.compter() + " présence(s) déjà enregistrée(s) dans " + FICHIER);
        } catch (IOException e) {
            System.err.println("Impossible de lire " + FICHIER + " : " + e.getMessage());
        }
    }

    /**
     * Écouteur du mode console : affiche les événements avec les MÊMES messages qu'avant.
     * (Les erreurs vont sur la sortie d'erreur, comme avant.)
     */
    private static class EcouteurConsole implements ServerListener {

        @Override
        public void serveurDemarre(int port) {
            System.out.println("Serveur démarré, en attente de connexions sur le port " + port
                    + " (arrêt : bouton rouge d'Eclipse ou Ctrl+C)");
        }

        @Override
        public void serveurArrete() {
            System.out.println("Serveur arrêté.");
        }

        @Override
        public void clientConnecte(int numero, String adresse) {
            System.out.println("Nouvelle connexion : client n°" + numero + " (" + adresse + ")");
        }

        @Override
        public void clientDeconnecte(int numero, String adresse, String motif) {
            System.out.println("[Client n°" + numero + " " + adresse + "] " + motif);
        }

        @Override
        public void presenceEnregistree(int numero, String adresse, Presence presence) {
            System.out.println("[Client n°" + numero + " " + adresse + "] Reçu -> " + presence);
        }

        @Override
        public void erreur(String message) {
            System.err.println(message);
        }
    }
}