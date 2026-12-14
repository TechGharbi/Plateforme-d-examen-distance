package ui.server;

import java.awt.GridLayout;
import java.sql.SQLException;
import java.util.Arrays;

import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;

import storage.Database;
import storage.Securite;

/**
 * Mot de passe du professeur, demandé au lancement de ServerDashboard.
 * Premier lancement : création du mot de passe (6 caractères au moins). Ensuite : 5 essais.
 * Seule l'empreinte PBKDF2 est stockée dans la base (jamais le mot de passe).
 */
final class ConnexionProfesseur {

    private static final int ESSAIS_MAX = 5;
    private static final int LONGUEUR_MIN = 6;

    private ConnexionProfesseur() { }

    /** À appeler dans l'EDT. @return true si le professeur est authentifié. */
    static boolean demander(Database base) {
        try {
            return Securite.motDePasseDefini(base) ? verifier(base) : creer(base);
        } catch (SQLException e) {
            JOptionPane.showMessageDialog(null, "Base de données illisible : " + e.getMessage(),
                    "Erreur", JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }

    private static boolean creer(Database base) throws SQLException {
        String message = "Première utilisation : choisissez le mot de passe du professeur.";
        while (true) {
            JPasswordField un = new JPasswordField();
            JPasswordField deux = new JPasswordField();
            JPanel p = new JPanel(new GridLayout(0, 1, 0, 4));
            p.add(new JLabel(message));
            p.add(new JLabel("Mot de passe (" + LONGUEUR_MIN + " caractères au moins) :"));
            p.add(un);
            p.add(new JLabel("Confirmation :"));
            p.add(deux);
            if (JOptionPane.showConfirmDialog(null, p, "Espace professeur - création du mot de passe",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) {
                return false;
            }
            char[] a = un.getPassword();
            char[] b = deux.getPassword();
            if (a.length < LONGUEUR_MIN) {
                message = "Mot de passe trop court (" + LONGUEUR_MIN + " caractères au moins).";
            } else if (!Arrays.equals(a, b)) {
                message = "Les deux mots de passe ne sont pas identiques.";
            } else {
                Securite.definirMotDePasse(base, a);
                Arrays.fill(b, '\0');
                return true;
            }
            Arrays.fill(a, '\0');
            Arrays.fill(b, '\0');
        }
    }

    private static boolean verifier(Database base) throws SQLException {
        for (int essai = 1; essai <= ESSAIS_MAX; essai++) {
            JPasswordField champ = new JPasswordField(18);
            JPanel p = new JPanel(new GridLayout(0, 1, 0, 4));
            p.add(new JLabel(essai == 1 ? "Mot de passe du professeur :"
                    : "Mot de passe incorrect (essai " + essai + "/" + ESSAIS_MAX + ") :"));
            p.add(champ);
            if (JOptionPane.showConfirmDialog(null, p, "Espace professeur - connexion",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) {
                return false;
            }
            if (Securite.verifierMotDePasse(base, champ.getPassword())) {
                return true;
            }
        }
        JOptionPane.showMessageDialog(null, "Trop d'essais : le programme va se fermer.",
                "Accès refusé", JOptionPane.ERROR_MESSAGE);
        return false;
    }
}
