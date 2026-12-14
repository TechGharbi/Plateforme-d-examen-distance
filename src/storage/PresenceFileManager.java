package storage;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.List;

import model.Presence;

/**
 * Point d'accès aux présences, utilisé par le serveur et par AdminDashboard.
 *
 * Le nom est conservé pour ne pas changer les autres classes, mais les données sont
 * maintenant dans la base SQLite (Database). L'API est celle d'avant : ajouter(), lireTout(),
 * compter(), existe(), dejaEnregistree().
 *
 * MIGRATION : au premier lancement, si un ancien fichier presences.txt se trouve à côté de la
 * base et que la table des présences est vide, ses lignes sont importées (le fichier n'est
 * ni modifié ni supprimé).
 */
public class PresenceFileManager {

    private static final String SEPARATEUR = " | ";
    private static final String PREFIXE_MATRICULE = "Matricule : ";
    private static final String PREFIXE_NOM = "Nom : ";
    private static final String PREFIXE_MODULE = "Module : ";
    private static final String PREFIXE_DATE = "Date : ";
    private static final String PREFIXE_STATUT = "Statut : ";

    private final String chemin;
    private final Database base;

    /** @param chemin chemin de la base, par exemple "examen.db" */
    public PresenceFileManager(String chemin) {
        this.chemin = chemin;
        try {
            this.base = Database.ouvrir(chemin);
            migrerAncienFichier();
        } catch (SQLException e) {
            throw new IllegalStateException("Base de données inaccessible (" + chemin + ") : " + e.getMessage()
                    + "\nVérifiez que lib/sqlite-jdbc-*.jar est dans le classpath.", e);
        }
    }

    /** @return la base de données (étudiants, examen, résultats...). */
    public Database getBase() {
        return base;
    }

    /** @return true si le fichier de la base existe. */
    public boolean existe() {
        return new File(chemin).exists();
    }

    public void ajouter(Presence presence) throws IOException {
        try {
            base.ajouterPresence(presence);
        } catch (SQLException e) {
            throw new IOException("Erreur d'écriture dans la base : " + e.getMessage(), e);
        }
    }

    /** @return les présences de la SESSION COURANTE (les sessions précédentes sont archivées). */
    public List<Presence> lireTout() throws IOException {
        try {
            return base.lirePresences();
        } catch (SQLException e) {
            throw new IOException("Erreur de lecture de la base : " + e.getMessage(), e);
        }
    }

    /** @return les présences de toutes les sessions. */
    public List<Presence> lireHistorique() throws IOException {
        try {
            return base.lirePresencesHistorique();
        } catch (SQLException e) {
            throw new IOException("Erreur de lecture de la base : " + e.getMessage(), e);
        }
    }

    public int compter() throws IOException {
        try {
            return base.compterPresences();
        } catch (SQLException e) {
            throw new IOException("Erreur de lecture de la base : " + e.getMessage(), e);
        }
    }

    /** @return true si cet étudiant a déjà une présence dans la session courante. */
    public boolean dejaEnregistree(Presence presence) throws IOException {
        try {
            return base.presenceExiste(presence.getMatricule());
        } catch (SQLException e) {
            throw new IOException("Erreur de lecture de la base : " + e.getMessage(), e);
        }
    }

    // ------------------------------------------------------------------ migration

    private void migrerAncienFichier() throws SQLException {
        File dossier = new File(chemin).getAbsoluteFile().getParentFile();
        File ancien = new File(dossier, "presences.txt");
        if (!ancien.exists() || base.compterToutesPresences() > 0) {
            return;
        }
        try (BufferedReader lecteur = new BufferedReader(
                new InputStreamReader(new FileInputStream(ancien), StandardCharsets.UTF_8))) {
            String ligne;
            boolean premiere = true;
            while ((ligne = lecteur.readLine()) != null) {
                if (premiere && ligne.startsWith("\uFEFF")) {
                    ligne = ligne.substring(1);
                }
                premiere = false;
                Presence p = lireLigne(ligne);
                if (p != null) {
                    base.ajouterPresence(p);
                }
            }
        } catch (IOException e) {
            // migration impossible : on continue avec une base vide, le fichier reste intact
        }
    }

    private static Presence lireLigne(String ligne) {
        String texte = ligne.trim();
        if (texte.isEmpty()) {
            return null;
        }
        String[] parties = texte.split(" \\| ", -1);
        if (parties.length != 5) {
            return null;
        }
        String matricule = valeur(parties[0], PREFIXE_MATRICULE);
        String nom = valeur(parties[1], PREFIXE_NOM);
        String module = valeur(parties[2], PREFIXE_MODULE);
        String date = valeur(parties[3], PREFIXE_DATE);
        String statut = valeur(parties[4], PREFIXE_STATUT);
        if (matricule == null || nom == null || module == null || date == null || statut == null) {
            return null;
        }
        return new Presence(matricule, nom, module, date, statut);
    }

    private static String valeur(String partie, String prefixe) {
        return partie.startsWith(prefixe) ? partie.substring(prefixe.length()).trim() : null;
    }
}
