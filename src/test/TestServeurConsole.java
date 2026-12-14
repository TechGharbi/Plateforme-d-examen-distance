package test;

import java.util.Scanner;

import common.Protocole;
import model.Presence;
import server.ServerListener;
import server.ServeurExamen;
import storage.PresenceFileManager;

/**
 * OUTIL DE TEST TEMPORAIRE (Phase 4) - pas une partie de l'application.
 *
 * Permet de tester, SANS interface graphique, ce que le futur bouton Démarrer / Arrêter
 * de la Phase 5 appellera : demarrer(), arreter(), isRunning(), getNombreClients().
 * Les événements du ServerListener sont affichés avec le préfixe [EVENT].
 *
 * Commandes à taper dans la console Eclipse :
 *   start  : démarrer le serveur       stop : l'arrêter
 *   etat   : afficher l'état            quit : arrêter et quitter
 *
 * Après "quit", le programme doit se terminer TOUT SEUL : sinon, un thread est resté bloqué.
 * Ce fichier peut être supprimé avant la Phase 5.
 */
public class TestServeurConsole {

    public static void main(String[] args) {
        ServerListener ecouteur = new ServerListener() {
            @Override public void serveurDemarre(int port) {
                System.out.println("[EVENT] serveurDemarre : port " + port);
            }
            @Override public void serveurArrete() {
                System.out.println("[EVENT] serveurArrete");
            }
            @Override public void clientConnecte(int numero, String adresse) {
                System.out.println("[EVENT] clientConnecte : n°" + numero + " (" + adresse + ")");
            }
            @Override public void clientDeconnecte(int numero, String adresse, String motif) {
                System.out.println("[EVENT] clientDeconnecte : n°" + numero + " - " + motif);
            }
            @Override public void presenceEnregistree(int numero, String adresse, Presence presence) {
                System.out.println("[EVENT] presenceEnregistree : n°" + numero + " - " + presence.getNom());
            }
            @Override public void erreur(String message) {
                System.out.println("[EVENT] erreur : " + message);
            }
        };

        PresenceFileManager gestionnaire = new PresenceFileManager(ServeurExamen.FICHIER);
        ServeurExamen serveur = new ServeurExamen(Protocole.PORT, gestionnaire, ecouteur);

        System.out.println("Commandes : start | stop | etat | quit");
        serveur.demarrer();

        Scanner clavier = new Scanner(System.in);
        while (clavier.hasNextLine()) {
            String commande = clavier.nextLine().trim().toLowerCase();
            if (commande.equals("start")) {
                System.out.println("demarrer() -> " + serveur.demarrer());
            } else if (commande.equals("stop")) {
                serveur.arreter();
                System.out.println("arreter() terminé : isRunning=" + serveur.isRunning());
            } else if (commande.equals("etat")) {
                System.out.println("isRunning=" + serveur.isRunning()
                        + " | port=" + serveur.getPort()
                        + " | clients=" + serveur.getNombreClients());
            } else if (commande.equals("quit")) {
                break;
            } else if (!commande.isEmpty()) {
                System.out.println("Commande inconnue : " + commande);
            }
        }
        serveur.arreter();
        System.out.println("Fin du programme (la JVM doit se terminer seule).");
    }
}