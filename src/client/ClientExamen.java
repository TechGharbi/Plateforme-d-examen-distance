package client;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.ConnectException;
import java.net.Socket;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.NoSuchElementException;
import java.util.Scanner;
import java.util.regex.Pattern;

import common.Protocole;
import model.Presence;

/**
 * Client : un poste d'examen. Il saisit des présences et les envoie au serveur.
 * Utilisation : lancer sans argument (serveur sur la même machine) ou avec l'adresse du serveur.
 */
public class ClientExamen {

    private static final DateTimeFormatter FORMAT_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    public static void main(String[] args) {
        String hote = args.length > 0 ? args[0] : "localhost";
        System.out.println("=== Poste d'examen ===");

        // 1. Connexion au serveur + flux d'entrée/sortie du socket (fermés automatiquement)
        try (Socket socket = new Socket(hote, Protocole.PORT);
             PrintWriter out = new PrintWriter(
                     new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
             BufferedReader in = new BufferedReader(
                     new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
             Scanner clavier = new Scanner(System.in)) {

            System.out.println("Connecté au serveur " + hote + ":" + Protocole.PORT);

            boolean continuer = true;
            while (continuer) {
                // 2. Saisie des informations
                Presence presence = saisirPresence(clavier);

                // 3. Envoi au serveur (une ligne de texte)
                out.println(presence.versProtocole());

                // 4. Attente de l'accusé de réception (readLine bloque jusqu'à la réponse)
                String reponse = in.readLine();
                if (reponse == null) {
                    System.out.println("Le serveur a fermé la connexion.");
                    return;
                }

                // 5. Affichage du résultat
                afficherReponse(reponse);

                continuer = demanderOuiNon(clavier, "Enregistrer une autre présence ? (O/N) : ");
            }

            // 6. Fin propre : on prévient le serveur, puis les flux et le socket se ferment
            out.println(Protocole.QUIT);
            in.readLine();   // réponse "AU_REVOIR"
            System.out.println("Déconnexion. Au revoir !");

        } catch (ConnectException e) {
            System.err.println("Serveur indisponible : lancez d'abord ServeurExamen (port "
                    + Protocole.PORT + ").");
        } catch (UnknownHostException e) {
            System.err.println("Adresse du serveur inconnue : " + hote);
        } catch (NoSuchElementException e) {
            System.err.println("Saisie interrompue.");
        } catch (IOException e) {
            System.err.println("Erreur de communication avec le serveur : " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // Saisie
    // ------------------------------------------------------------------

    private static Presence saisirPresence(Scanner clavier) {
        System.out.println();
        System.out.println("--- Nouvelle présence ---");
        String matricule = lireNonVide(clavier, "Matricule de l'étudiant : ");
        String nom = lireNonVide(clavier, "Nom de l'étudiant : ");
        String module = lireNonVide(clavier, "Module : ");
        String dateHeure = lireDate(clavier);
        String statut = lireStatut(clavier);
        return new Presence(matricule, nom, module, dateHeure, statut);
    }

    private static String lireNonVide(Scanner clavier, String question) {
        while (true) {
            System.out.print(question);
            String valeur = clavier.nextLine().trim();
            if (!valeur.isEmpty()) {
                return valeur;
            }
            System.out.println("  Ce champ est obligatoire.");
        }
    }

    private static String lireDate(Scanner clavier) {
        while (true) {
            System.out.print("Date et heure de connexion (jj/mm/aaaa hh:mm, Entrée = maintenant) : ");
            String saisie = clavier.nextLine().trim();
            if (saisie.isEmpty()) {
                return LocalDateTime.now().format(FORMAT_DATE);
            }
            try {
                LocalDateTime.parse(saisie, FORMAT_DATE);   // vérifie le format
                return saisie;
            } catch (DateTimeParseException e) {
                System.out.println("  Format invalide. Exemple : 10/12/2026 09:15");
            }
        }
    }

    private static String lireStatut(Scanner clavier) {
        while (true) {
            System.out.print("Statut (Présent / Absent) : ");
            String statut = Presence.normaliserStatut(clavier.nextLine());
            if (statut != null) {
                return statut;
            }
            System.out.println("  Tapez Présent (ou P) ou Absent (ou A).");
        }
    }

    private static boolean demanderOuiNon(Scanner clavier, String question) {
        while (true) {
            System.out.print(question);
            String r = clavier.nextLine().trim().toLowerCase();
            if (r.equals("o") || r.equals("oui")) {
                return true;
            }
            if (r.equals("n") || r.equals("non")) {
                return false;
            }
            System.out.println("  Répondez par O ou N.");
        }
    }

    // ------------------------------------------------------------------
    // Affichage de la réponse du serveur : "OK|message" ou "ERREUR|message"
    // ------------------------------------------------------------------
    private static void afficherReponse(String reponse) {
        String[] parties = reponse.split(Pattern.quote(Protocole.SEPARATEUR), 2);
        String message = parties.length > 1 ? parties[1] : reponse;
        if (parties[0].equals(Protocole.OK)) {
            System.out.println("[OK] " + message);
        } else {
            System.out.println("[ERREUR] " + message);
        }
    }
}