package storage;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import model.Etudiant;
import model.ExamenDef;
import model.Presence;
import model.Question;
import model.Resultat;

/**
 * Base de données SQLite de la plateforme (fichier examen.db), à la place de presences.txt.
 * Elle contient les présences, les étudiants inscrits, l'examen (questions), les résultats et
 * le mot de passe du professeur (empreinte).
 *
 * Une seule connexion, et TOUTES les méthodes sont synchronized : un seul thread à la fois
 * accède à la base (même rôle que l'ancien verrou de PresenceFileManager). Ne pas ouvrir la
 * même base depuis un autre processus pendant que le serveur tourne.
 * Nécessite lib/sqlite-jdbc-*.jar dans le classpath.
 */
public final class Database {

    private static final Map<String, Database> OUVERTES = new HashMap<>();

    private final Connection cx;

    private Database(String chemin) throws SQLException {
        cx = DriverManager.getConnection("jdbc:sqlite:" + chemin);
        try (Statement s = cx.createStatement()) {
            s.execute("CREATE TABLE IF NOT EXISTS presences(id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + " matricule TEXT NOT NULL, nom TEXT NOT NULL, module TEXT NOT NULL,"
                    + " date_heure TEXT NOT NULL, statut TEXT NOT NULL, session INTEGER NOT NULL DEFAULT 1)");
            // Base créée par la version précédente : on ajoute la colonne « session » (anciennes lignes = session 1)
            boolean aSession = false;
            try (ResultSet r = s.executeQuery("PRAGMA table_info(presences)")) {
                while (r.next()) {
                    if ("session".equalsIgnoreCase(r.getString("name"))) {
                        aSession = true;
                    }
                }
            }
            if (!aSession) {
                s.execute("ALTER TABLE presences ADD COLUMN session INTEGER NOT NULL DEFAULT 1");
            }

            s.execute("CREATE TABLE IF NOT EXISTS etudiants(matricule TEXT PRIMARY KEY COLLATE NOCASE,"
                    + " nom TEXT NOT NULL, prenom TEXT NOT NULL, code TEXT NOT NULL)");
            s.execute("CREATE TABLE IF NOT EXISTS config(cle TEXT PRIMARY KEY, valeur TEXT NOT NULL)");
            s.execute("CREATE TABLE IF NOT EXISTS questions(position INTEGER PRIMARY KEY, enonce TEXT NOT NULL,"
                    + " a TEXT, b TEXT, c TEXT, d TEXT, bonne INTEGER NOT NULL, points INTEGER NOT NULL)");
            s.execute("CREATE TABLE IF NOT EXISTS resultats(id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + " examen TEXT, date_heure TEXT, matricule TEXT, nom TEXT, score INTEGER, maximum INTEGER,"
                    + " bonnes INTEGER, nb_questions INTEGER, duree_sec INTEGER, publie INTEGER NOT NULL DEFAULT 1)");
            // Idem pour « publie » (note visible par l'étudiant) dans les résultats
            boolean aPublie = false;
            try (ResultSet r = s.executeQuery("PRAGMA table_info(resultats)")) {
                while (r.next()) {
                    if ("publie".equalsIgnoreCase(r.getString("name"))) {
                        aPublie = true;
                    }
                }
            }
            if (!aPublie) {
                s.execute("ALTER TABLE resultats ADD COLUMN publie INTEGER NOT NULL DEFAULT 1");
            }
        }
    }

    /** Ouvre (ou réutilise) la base : une seule instance par fichier dans la JVM. */
    public static synchronized Database ouvrir(String chemin) throws SQLException {
        Database db = OUVERTES.get(chemin);
        if (db == null) {
            db = new Database(chemin);
            OUVERTES.put(chemin, db);
        }
        return db;
    }

    // ------------------------------------------------------------------ présences

    // Les présences sont regroupées par SESSION (une session = un examen). Les écrans affichent la
    // session courante ; les sessions précédentes restent dans la base (archivées), sans être mélangées.

    /** @return le numéro de la session courante (1 au départ). */
    public synchronized int sessionCourante() throws SQLException {
        String v = config("session_courante");
        try {
            return v == null ? 1 : Integer.parseInt(v);
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    /** Ouvre une nouvelle session vide : les présences actuelles sont archivées. @return son numéro */
    public synchronized int nouvelleSession() throws SQLException {
        int n = sessionCourante() + 1;
        setConfig("session_courante", String.valueOf(n));
        setConfig("session_terminee", "0");
        return n;
    }

    /** @return true si un examen a déjà été terminé dans la session courante. */
    public synchronized boolean sessionTerminee() throws SQLException {
        return "1".equals(config("session_terminee"));
    }

    public synchronized void marquerSessionTerminee() throws SQLException {
        setConfig("session_terminee", "1");
    }

    /** Ajoute une présence à la session courante. */
    public synchronized void ajouterPresence(Presence p) throws SQLException {
        try (PreparedStatement ps = cx.prepareStatement(
                "INSERT INTO presences(matricule, nom, module, date_heure, statut, session) VALUES(?,?,?,?,?,?)")) {
            ps.setString(1, p.getMatricule());
            ps.setString(2, p.getNom());
            ps.setString(3, p.getModule());
            ps.setString(4, p.getDateHeure());
            ps.setString(5, p.getStatut());
            ps.setInt(6, sessionCourante());
            ps.executeUpdate();
        }
    }

    /** Les présences de la session courante. */
    public synchronized List<Presence> lirePresences() throws SQLException {
        return lire("SELECT matricule, nom, module, date_heure, statut FROM presences WHERE session = ? ORDER BY id",
                sessionCourante());
    }

    /** Les présences de TOUTES les sessions (historique). */
    public synchronized List<Presence> lirePresencesHistorique() throws SQLException {
        return lire("SELECT matricule, nom, module, date_heure, statut FROM presences ORDER BY id", -1);
    }

    private List<Presence> lire(String sql, int session) throws SQLException {
        List<Presence> liste = new ArrayList<>();
        try (PreparedStatement ps = cx.prepareStatement(sql)) {
            if (session >= 0) {
                ps.setInt(1, session);
            }
            try (ResultSet r = ps.executeQuery()) {
                while (r.next()) {
                    liste.add(new Presence(r.getString(1), r.getString(2), r.getString(3), r.getString(4), r.getString(5)));
                }
            }
        }
        return liste;
    }

    /** Nombre de présences de la session courante. */
    public synchronized int compterPresences() throws SQLException {
        try (PreparedStatement ps = cx.prepareStatement("SELECT COUNT(*) FROM presences WHERE session = ?")) {
            ps.setInt(1, sessionCourante());
            try (ResultSet r = ps.executeQuery()) {
                return r.next() ? r.getInt(1) : 0;
            }
        }
    }

    /** Nombre de présences de toutes les sessions. */
    public synchronized int compterToutesPresences() throws SQLException {
        try (Statement s = cx.createStatement(); ResultSet r = s.executeQuery("SELECT COUNT(*) FROM presences")) {
            return r.next() ? r.getInt(1) : 0;
        }
    }

    /** @return true si ce matricule a déjà une présence dans la session courante. */
    public synchronized boolean presenceExiste(String matricule) throws SQLException {
        try (PreparedStatement ps = cx.prepareStatement(
                "SELECT 1 FROM presences WHERE matricule = ? COLLATE NOCASE AND session = ? LIMIT 1")) {
            ps.setString(1, matricule);
            ps.setInt(2, sessionCourante());
            try (ResultSet r = ps.executeQuery()) {
                return r.next();
            }
        }
    }

    // ------------------------------------------------------------------ étudiants

    public synchronized List<Etudiant> etudiants() throws SQLException {
        List<Etudiant> liste = new ArrayList<>();
        try (Statement s = cx.createStatement();
             ResultSet r = s.executeQuery("SELECT matricule, nom, prenom, code FROM etudiants ORDER BY nom, prenom")) {
            while (r.next()) {
                liste.add(new Etudiant(r.getString(1), r.getString(2), r.getString(3), r.getString(4)));
            }
        }
        return liste;
    }

    /** @return l'étudiant inscrit avec ce matricule (majuscules ignorées), ou null. */
    public synchronized Etudiant etudiant(String matricule) throws SQLException {
        try (PreparedStatement ps = cx.prepareStatement(
                "SELECT matricule, nom, prenom, code FROM etudiants WHERE matricule = ?")) {
            ps.setString(1, matricule);
            try (ResultSet r = ps.executeQuery()) {
                return r.next() ? new Etudiant(r.getString(1), r.getString(2), r.getString(3), r.getString(4)) : null;
            }
        }
    }

    /** Ajoute ou remplace un étudiant (même matricule). */
    public synchronized void sauverEtudiant(Etudiant e) throws SQLException {
        try (PreparedStatement ps = cx.prepareStatement(
                "INSERT OR REPLACE INTO etudiants(matricule, nom, prenom, code) VALUES(?,?,?,?)")) {
            ps.setString(1, e.getMatricule());
            ps.setString(2, e.getNom());
            ps.setString(3, e.getPrenom());
            ps.setString(4, e.getCode());
            ps.executeUpdate();
        }
    }

    public synchronized void supprimerEtudiant(String matricule) throws SQLException {
        try (PreparedStatement ps = cx.prepareStatement("DELETE FROM etudiants WHERE matricule = ?")) {
            ps.setString(1, matricule);
            ps.executeUpdate();
        }
    }

    // ------------------------------------------------------------------ configuration

    public synchronized String config(String cle) throws SQLException {
        try (PreparedStatement ps = cx.prepareStatement("SELECT valeur FROM config WHERE cle = ?")) {
            ps.setString(1, cle);
            try (ResultSet r = ps.executeQuery()) {
                return r.next() ? r.getString(1) : null;
            }
        }
    }

    public synchronized void setConfig(String cle, String valeur) throws SQLException {
        try (PreparedStatement ps = cx.prepareStatement("INSERT OR REPLACE INTO config(cle, valeur) VALUES(?,?)")) {
            ps.setString(1, cle);
            ps.setString(2, valeur);
            ps.executeUpdate();
        }
    }

    // ------------------------------------------------------------------ examen

    public synchronized ExamenDef examen() throws SQLException {
        String titre = config("exam_titre");
        String duree = config("exam_duree");
        int minutes = 60;
        try {
            if (duree != null) {
                minutes = Integer.parseInt(duree);
            }
        } catch (NumberFormatException e) {
            minutes = 60;
        }
        List<Question> questions = new ArrayList<>();
        try (Statement s = cx.createStatement();
             ResultSet r = s.executeQuery("SELECT enonce, a, b, c, d, bonne, points FROM questions ORDER BY position")) {
            while (r.next()) {
                questions.add(new Question(r.getString(1),
                        new String[] {r.getString(2), r.getString(3), r.getString(4), r.getString(5)},
                        r.getInt(6), r.getInt(7)));
            }
        }
        return new ExamenDef(titre == null ? "Examen" : titre, minutes, questions);
    }

    /** Remplace l'examen : titre, durée et toutes les questions, en une seule transaction. */
    public synchronized void sauverExamen(ExamenDef examen) throws SQLException {
        cx.setAutoCommit(false);
        try {
            setConfig("exam_titre", examen.getTitre());
            setConfig("exam_duree", String.valueOf(examen.getDureeMin()));
            try (Statement s = cx.createStatement()) {
                s.executeUpdate("DELETE FROM questions");
            }
            try (PreparedStatement ps = cx.prepareStatement(
                    "INSERT INTO questions(position, enonce, a, b, c, d, bonne, points) VALUES(?,?,?,?,?,?,?,?)")) {
                int pos = 1;
                for (Question q : examen.getQuestions()) {
                    ps.setInt(1, pos++);
                    ps.setString(2, q.getEnonce());
                    for (int i = 0; i < Question.NB_OPTIONS; i++) {
                        ps.setString(3 + i, q.getOption(i));
                    }
                    ps.setInt(7, q.getBonne());
                    ps.setInt(8, q.getPoints());
                    ps.executeUpdate();
                }
            }
            cx.commit();
        } catch (SQLException e) {
            cx.rollback();
            throw e;
        } finally {
            cx.setAutoCommit(true);
        }
    }

    // ------------------------------------------------------------------ résultats

    public synchronized void ajouterResultats(List<Resultat> resultats) throws SQLException {
        ajouterResultats(resultats, true);
    }

    /** @param publie true : l'étudiant peut voir sa note ; false : seul le professeur la voit (jusqu'à publierResultats) */
    public synchronized void ajouterResultats(List<Resultat> resultats, boolean publie) throws SQLException {
        cx.setAutoCommit(false);
        try (PreparedStatement ps = cx.prepareStatement(
                "INSERT INTO resultats(examen, date_heure, matricule, nom, score, maximum, bonnes, nb_questions, duree_sec, publie)"
                        + " VALUES(?,?,?,?,?,?,?,?,?,?)")) {
            for (Resultat r : resultats) {
                ps.setString(1, r.getExamen());
                ps.setString(2, r.getDateHeure());
                ps.setString(3, r.getMatricule());
                ps.setString(4, r.getNom());
                ps.setInt(5, r.getScore());
                ps.setInt(6, r.getMaximum());
                ps.setInt(7, r.getBonnes());
                ps.setInt(8, r.getNbQuestions());
                ps.setInt(9, r.getDureeSec());
                ps.setInt(10, publie ? 1 : 0);
                ps.executeUpdate();
            }
            cx.commit();
        } catch (SQLException e) {
            cx.rollback();
            throw e;
        } finally {
            cx.setAutoCommit(true);
        }
    }

    /** Rend visibles par les étudiants toutes les notes déjà calculées. */
    public synchronized void publierResultats() throws SQLException {
        try (Statement s = cx.createStatement()) {
            s.executeUpdate("UPDATE resultats SET publie = 1");
        }
    }

    /** @param matricule null = tous les étudiants. Plus récents d'abord. Vue du PROFESSEUR : tout. */
    public synchronized List<Resultat> resultats(String matricule) throws SQLException {
        return lireResultats(matricule, false);
    }

    /** Vue de l'ÉTUDIANT : seulement les notes publiées. */
    public synchronized List<Resultat> resultatsPublies(String matricule) throws SQLException {
        return lireResultats(matricule, true);
    }

    private List<Resultat> lireResultats(String matricule, boolean seulementPublies) throws SQLException {
        List<Resultat> liste = new ArrayList<>();
        String filtre = (matricule == null ? "" : "matricule = ? COLLATE NOCASE")
                + (matricule != null && seulementPublies ? " AND " : "") + (seulementPublies ? "publie = 1" : "");
        String sql = "SELECT examen, date_heure, matricule, nom, score, maximum, bonnes, nb_questions, duree_sec"
                + " FROM resultats" + (filtre.isEmpty() ? "" : " WHERE " + filtre) + " ORDER BY id DESC";
        try (PreparedStatement ps = cx.prepareStatement(sql)) {
            if (matricule != null) {
                ps.setString(1, matricule);
            }
            try (ResultSet r = ps.executeQuery()) {
                while (r.next()) {
                    liste.add(new Resultat(r.getString(1), r.getString(2), r.getString(3), r.getString(4),
                            r.getInt(5), r.getInt(6), r.getInt(7), r.getInt(8), r.getInt(9)));
                }
            }
        }
        return liste;
    }
}
