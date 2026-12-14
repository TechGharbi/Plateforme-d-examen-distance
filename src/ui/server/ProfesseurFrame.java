package ui.server;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.Timer;
import javax.swing.WindowConstants;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;

import server.ServeurExamen;

/**
 * Espace professeur : démarrer / terminer l'examen (avec compte à rebours envoyé à tous les
 * étudiants), lire leurs questions, y répondre, envoyer une annonce à tous.
 *
 * Cette fenêtre PILOTE le ServeurExamen existant (même instance que ServerDashboard) et ne
 * contient aucun code réseau. Fermer la fenêtre la masque seulement (les questions reçues
 * restent dans le tableau) ; elle est détruite avec ServerDashboard.
 * Tout se passe dans l'EDT ; ajouterQuestion() doit être appelée dans l'EDT.
 */
final class ProfesseurFrame extends JFrame {

    private static final long serialVersionUID = 1L;

    private static final Color FOND = new Color(0xF3F6FA);
    private static final Color BLEU_FONCE = new Color(0x15325B);
    private static final Color BLEU_CLAIR = new Color(0x2B6CB0);
    private static final Color TEXTE = new Color(0x263238);
    private static final Color DISCRET = new Color(0x78909C);
    private static final Color BORDURE = new Color(0xD5DDE6);
    private static final Color VERT = new Color(0x2E7D32);
    private static final Color ROUGE = new Color(0xC62828);
    private static final Color ORANGE = new Color(0xEF6C00);
    private static final Font POLICE_BASE = choisirPolice();
    private static final DateTimeFormatter FORMAT_HEURE = DateTimeFormatter.ofPattern("HH:mm:ss");

    private static final String[] COLONNES = {"Heure", "N° poste", "Étudiant", "Question", "Réponse"};
    private static final int COL_NUMERO = 1;
    private static final int COL_REPONSE = 4;

    private final transient ServeurExamen serveur;

    private final JSpinner champDuree = new JSpinner(new SpinnerNumberModel(60, 1, 600, 5));
    private final Bouton btnDebut = new Bouton("Démarrer l'examen", VERT);
    private final Bouton btnFin = new Bouton("Terminer l'examen", ROUGE);
    private final JLabel lblEtat = new JLabel("Aucun examen en cours");
    private final JLabel lblTemps = new JLabel("--:--:--");
    private final JLabel lblClients = new JLabel("Étudiants connectés : 0");

    private final DefaultTableModel modele = new DefaultTableModel(COLONNES, 0) {
        private static final long serialVersionUID = 1L;

        @Override
        public boolean isCellEditable(int ligne, int colonne) {
            return false;
        }
    };
    private final JTable tableau = new JTable(modele);
    private final JTextField champReponse = new JTextField();
    private final Bouton btnRepondre = new Bouton("Répondre à l'étudiant", BLEU_CLAIR);
    private final JTextField champAnnonce = new JTextField();
    private final Bouton btnAnnonce = new Bouton("Envoyer à tous", ORANGE);
    private final JLabel lblStatut = new JLabel(" ");

    private final JCheckBox chkNotes = new JCheckBox("Afficher sa note à l'étudiant dès qu'il envoie ses réponses", true);
    private final Bouton btnSession = new Bouton("Nouvelle session", new Color(0x607D8B));
    private final PanneauResultats panneauResultats;
    private final PanneauEtudiants panneauEtudiants;
    private final PanneauEditeur panneauEditeur;
    private boolean etaitEnCours = false;

    private final Timer minuteur = new Timer(500, e -> rafraichir());

    ProfesseurFrame(ServeurExamen serveur) {
        super("Plateforme d'examen à distance - Espace professeur");
        this.serveur = serveur;

        JPanel racine = new JPanel(new BorderLayout());
        racine.setBackground(FOND);
        racine.add(construireEntete(), BorderLayout.NORTH);
        JPanel corps = new JPanel(new BorderLayout(0, 12));
        corps.setOpaque(false);
        corps.setBorder(new EmptyBorder(14, 20, 6, 20));
        corps.add(construireExamen(), BorderLayout.NORTH);
        corps.add(construireQuestions(), BorderLayout.CENTER);
        panneauResultats = new PanneauResultats(serveur.getBase());
        panneauEtudiants = new PanneauEtudiants(serveur.getBase());
        panneauEditeur = new PanneauEditeur(serveur.getBase(), minutes -> champDuree.setValue(minutes));
        JTabbedPane onglets = new JTabbedPane();
        onglets.setFont(police(Font.BOLD, 13f));
        onglets.addTab("Examen en direct", corps);
        onglets.addTab("Préparer l'examen", panneauEditeur);
        onglets.addTab("Étudiants", panneauEtudiants);
        onglets.addTab("Résultats", panneauResultats);
        onglets.addChangeListener(e -> {
            if (onglets.getSelectedComponent() == panneauResultats) {
                panneauResultats.rafraichir();
            } else if (onglets.getSelectedComponent() == panneauEtudiants) {
                panneauEtudiants.charger();
            }
        });
        racine.add(onglets, BorderLayout.CENTER);
        try {
            champDuree.setValue(serveur.getBase().examen().getDureeMin());
        } catch (java.sql.SQLException e) {
            // la durée reste à 60 minutes
        }
        lblStatut.setFont(police(Font.PLAIN, 12f));
        lblStatut.setForeground(DISCRET);
        lblStatut.setBorder(new EmptyBorder(6, 22, 8, 22));
        racine.add(lblStatut, BorderLayout.SOUTH);
        setContentPane(racine);

        btnDebut.addActionListener(e -> demarrer());
        btnFin.addActionListener(e -> terminer());
        btnSession.addActionListener(e -> nouvelleSession());
        btnRepondre.addActionListener(e -> repondre());
        champReponse.addActionListener(e -> repondre());
        btnAnnonce.addActionListener(e -> annoncer());
        champAnnonce.addActionListener(e -> annoncer());

        setDefaultCloseOperation(WindowConstants.HIDE_ON_CLOSE);
        setSize(980, 700);
        setMinimumSize(new Dimension(820, 560));
        setLocationRelativeTo(null);
        minuteur.start();
        rafraichir();
    }

    @Override
    public void dispose() {
        minuteur.stop();
        super.dispose();
    }

    // =====================================================================
    // Construction
    // =====================================================================

    private JComponent construireEntete() {
        JPanel entete = new JPanel(new BorderLayout()) {
            private static final long serialVersionUID = 1L;

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setPaint(new GradientPaint(0, 0, BLEU_FONCE, getWidth(), 0, BLEU_CLAIR));
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.dispose();
            }
        };
        entete.setBorder(new EmptyBorder(16, 24, 16, 24));
        JLabel titre = new JLabel("Plateforme d'examen à distance");
        titre.setFont(police(Font.BOLD, 24f));
        titre.setForeground(Color.WHITE);
        JLabel sous = new JLabel("Espace professeur : examen, questions et messages");
        sous.setFont(police(Font.PLAIN, 14f));
        sous.setForeground(new Color(0xBBD3F0));
        JPanel textes = new JPanel();
        textes.setOpaque(false);
        textes.setLayout(new BoxLayout(textes, BoxLayout.Y_AXIS));
        textes.add(titre);
        textes.add(javax.swing.Box.createVerticalStrut(4));
        textes.add(sous);
        entete.add(textes, BorderLayout.WEST);
        return entete;
    }

    private JComponent construireExamen() {
        Carte carte = new Carte(new BorderLayout(20, 0));

        JPanel gauche = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        gauche.setOpaque(false);
        JLabel dureeLibelle = new JLabel("Durée (minutes) :");
        dureeLibelle.setFont(police(Font.BOLD, 13f));
        dureeLibelle.setForeground(TEXTE);
        champDuree.setFont(police(Font.PLAIN, 14f));
        champDuree.setPreferredSize(new Dimension(80, 36));
        gauche.add(dureeLibelle);
        gauche.add(champDuree);
        gauche.add(btnDebut);
        gauche.add(btnFin);
        carte.add(gauche, BorderLayout.WEST);

        lblEtat.setFont(police(Font.BOLD, 13f));
        lblEtat.setForeground(DISCRET);
        lblTemps.setFont(police(Font.BOLD, 30f));
        lblTemps.setForeground(TEXTE);
        lblClients.setFont(police(Font.PLAIN, 12f));
        lblClients.setForeground(DISCRET);
        JPanel droite = new JPanel();
        droite.setOpaque(false);
        droite.setLayout(new BoxLayout(droite, BoxLayout.Y_AXIS));
        lblEtat.setAlignmentX(RIGHT_ALIGNMENT);
        lblTemps.setAlignmentX(RIGHT_ALIGNMENT);
        lblClients.setAlignmentX(RIGHT_ALIGNMENT);
        droite.add(lblEtat);
        droite.add(lblTemps);
        droite.add(lblClients);
        carte.add(droite, BorderLayout.EAST);
        chkNotes.setOpaque(false);
        chkNotes.setFont(police(Font.PLAIN, 12f));
        chkNotes.setForeground(DISCRET);
        chkNotes.addActionListener(e -> serveur.setAfficherNotes(chkNotes.isSelected()));
        btnSession.setPreferredSize(new Dimension(160, 30));
        btnSession.setToolTipText("Archive les présences actuelles et repart d'une liste vide (nouvel examen)");
        JPanel sud = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        sud.setOpaque(false);
        sud.add(chkNotes);
        sud.add(btnSession);
        carte.add(sud, BorderLayout.SOUTH);
        return carte;
    }

    private JComponent construireQuestions() {
        Carte carte = new Carte(new BorderLayout(0, 10));
        JLabel titre = new JLabel("Questions des étudiants");
        titre.setFont(police(Font.BOLD, 15f));
        titre.setForeground(TEXTE);
        carte.add(titre, BorderLayout.NORTH);

        tableau.setRowHeight(28);
        tableau.setShowGrid(false);
        tableau.setIntercellSpacing(new Dimension(0, 0));
        tableau.setFillsViewportHeight(true);
        tableau.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tableau.setFont(police(Font.PLAIN, 13f));
        tableau.getTableHeader().setReorderingAllowed(false);
        tableau.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public java.awt.Component getTableCellRendererComponent(JTable t, Object v, boolean sel,
                    boolean focus, int ligne, int colonne) {
                super.getTableCellRendererComponent(t, v, sel, false, ligne, colonne);
                setBorder(new EmptyBorder(0, 8, 0, 8));
                if (!sel) {
                    setBackground(ligne % 2 == 0 ? Color.WHITE : new Color(0xF7F9FC));
                    setForeground(colonne == COL_REPONSE ? VERT : TEXTE);
                }
                return this;
            }
        });
        int[] largeurs = {90, 80, 170, 320, 250};
        for (int i = 0; i < largeurs.length; i++) {
            tableau.getColumnModel().getColumn(i).setPreferredWidth(largeurs[i]);
        }
        JScrollPane defile = new JScrollPane(tableau);
        defile.setBorder(BorderFactory.createLineBorder(BORDURE));
        defile.getViewport().setBackground(Color.WHITE);
        carte.add(defile, BorderLayout.CENTER);

        JPanel saisies = new JPanel();
        saisies.setOpaque(false);
        saisies.setLayout(new BoxLayout(saisies, BoxLayout.Y_AXIS));
        saisies.add(ligneSaisie("Réponse à la question sélectionnée :", champReponse, btnRepondre));
        saisies.add(javax.swing.Box.createVerticalStrut(8));
        saisies.add(ligneSaisie("Annonce à tous les étudiants :", champAnnonce, btnAnnonce));
        carte.add(saisies, BorderLayout.SOUTH);
        return carte;
    }

    private JComponent ligneSaisie(String titre, JTextField champ, JButton bouton) {
        JPanel p = new JPanel(new BorderLayout(10, 2));
        p.setOpaque(false);
        JLabel l = new JLabel(titre);
        l.setFont(police(Font.BOLD, 11f));
        l.setForeground(DISCRET);
        champ.setFont(police(Font.PLAIN, 13f));
        champ.setPreferredSize(new Dimension(100, 34));
        bouton.setPreferredSize(new Dimension(190, 34));
        p.add(l, BorderLayout.NORTH);
        p.add(champ, BorderLayout.CENTER);
        p.add(bouton, BorderLayout.EAST);
        return p;
    }

    // =====================================================================
    // Actions
    // =====================================================================

    private void demarrer() {
        if (!serveur.isRunning()) {
            JOptionPane.showMessageDialog(this, "Démarrez d'abord le serveur (fenêtre principale).",
                    "Serveur arrêté", JOptionPane.WARNING_MESSAGE);
            return;
        }
        int minutes = (Integer) champDuree.getValue();
        // 1. L'examen affiché dans « Préparer l'examen » doit être enregistré : c'est la base qui est envoyée aux étudiants
        if (panneauEditeur.estModifie()) {
            int choix = JOptionPane.showConfirmDialog(this,
                    "L'examen préparé contient des modifications NON enregistrées.\n"
                            + "Les enregistrer avant de démarrer ?",
                    "Modifications non enregistrées", JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
            if (choix == JOptionPane.CANCEL_OPTION || choix == JOptionPane.CLOSED_OPTION) {
                return;
            }
            if (choix == JOptionPane.YES_OPTION && !panneauEditeur.enregistrer(false)) {
                return;
            }
        }
        // 2. Un examen sans question ne donnerait aux étudiants qu'un chronomètre
        try {
            if (serveur.getBase().examen().getQuestions().isEmpty() && JOptionPane.showConfirmDialog(this,
                    "Aucune question n'est enregistrée : les étudiants verront seulement le chronomètre.\n"
                            + "Démarrer quand même ?", "Examen sans question",
                    JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) {
                return;
            }
        } catch (java.sql.SQLException e) {
            JOptionPane.showMessageDialog(this, "Base de données illisible : " + e.getMessage(), "Erreur",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }
        if (JOptionPane.showConfirmDialog(this,
                "Démarrer l'examen pour " + minutes + " minute(s) ?\nLe compte à rebours démarre chez tous les étudiants connectés.",
                "Démarrer l'examen", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
            return;
        }
        if (serveur.demarrerExamen(minutes)) {
            afficherStatut("Examen démarré : " + minutes + " minute(s).");
        } else {
            JOptionPane.showMessageDialog(this, "Impossible : un examen est déjà en cours.",
                    "Démarrage refusé", JOptionPane.WARNING_MESSAGE);
        }
        rafraichir();
    }

    private void nouvelleSession() {
        if (JOptionPane.showConfirmDialog(this,
                "Démarrer une nouvelle session ?\n\nLes présences actuelles sont archivées (conservées dans la base)\n"
                        + "et la liste repart de zéro. Les étudiants connectés en ce moment sont enregistrés de nouveau.",
                "Nouvelle session", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) {
            return;
        }
        if (serveur.nouvelleSession()) {
            afficherStatut("Nouvelle session : liste des présences remise à zéro.");
        } else {
            JOptionPane.showMessageDialog(this, "Impossible pendant un examen en cours.", "Nouvelle session",
                    JOptionPane.WARNING_MESSAGE);
        }
    }

    private void terminer() {
        if (JOptionPane.showConfirmDialog(this, "Terminer l'examen maintenant pour tous les étudiants ?",
                "Terminer l'examen", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE)
                != JOptionPane.YES_OPTION) {
            return;
        }
        if (serveur.terminerExamen()) {
            afficherStatut("Examen terminé par le professeur.");
        }
        rafraichir();
    }

    private void repondre() {
        int ligne = tableau.getSelectedRow();
        String texte = champReponse.getText().trim();
        if (ligne < 0) {
            afficherStatut("Sélectionnez d'abord une question dans le tableau.");
            return;
        }
        if (texte.isEmpty()) {
            return;
        }
        int numero = (Integer) modele.getValueAt(ligne, COL_NUMERO);
        if (serveur.repondre(numero, texte)) {
            String ancienne = (String) modele.getValueAt(ligne, COL_REPONSE);
            modele.setValueAt(ancienne == null || ancienne.isEmpty() ? texte : ancienne + " / " + texte,
                    ligne, COL_REPONSE);
            champReponse.setText("");
            afficherStatut("Réponse envoyée au poste n°" + numero + ".");
        } else {
            JOptionPane.showMessageDialog(this, "Le poste n°" + numero + " n'est plus connecté.",
                    "Envoi impossible", JOptionPane.WARNING_MESSAGE);
        }
    }

    private void annoncer() {
        String texte = champAnnonce.getText().trim();
        if (texte.isEmpty()) {
            return;
        }
        int joints = serveur.diffuser(texte);
        champAnnonce.setText("");
        afficherStatut("Annonce envoyée à " + joints + " étudiant(s).");
    }

    /** Ajoute une question reçue (dans l'EDT). */
    void ajouterQuestion(int numero, String etudiant, String question) {
        modele.insertRow(0, new Object[] {LocalTime.now().format(FORMAT_HEURE), numero, etudiant, question, ""});
        tableau.setRowSelectionInterval(0, 0);
        afficherStatut("Nouvelle question de " + etudiant + ".");
    }

    private void rafraichir() {
        boolean enCours = serveur.isExamenEnCours();
        int reste = serveur.getExamenRestantSec();
        lblEtat.setText(enCours ? "Examen en cours" : "Aucun examen en cours");
        lblEtat.setForeground(enCours ? VERT : DISCRET);
        lblTemps.setText(enCours
                ? String.format("%02d:%02d:%02d", reste / 3600, (reste / 60) % 60, reste % 60) : "--:--:--");
        lblTemps.setForeground(enCours && reste <= 120 ? ROUGE : TEXTE);
        lblClients.setText("Étudiants connectés : " + serveur.getNombreClients());
        btnDebut.setEnabled(!enCours);
        btnFin.setEnabled(enCours);
        btnSession.setEnabled(!enCours);
        if (etaitEnCours && !enCours) {
            // la correction est enregistrée juste après la fin : on relit un peu plus tard
            Timer rappel = new Timer(1500, e -> panneauResultats.rafraichir());
            rappel.setRepeats(false);
            rappel.start();
        }
        etaitEnCours = enCours;
    }

    private void afficherStatut(String texte) {
        lblStatut.setText(LocalTime.now().format(FORMAT_HEURE) + " - " + texte);
    }

    // =====================================================================
    // Composants dessinés
    // =====================================================================

    static class Carte extends JPanel {
        private static final long serialVersionUID = 1L;

        Carte(java.awt.LayoutManager disposition) {
            super(disposition);
            setOpaque(false);
            setBorder(new EmptyBorder(14, 18, 16, 18));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(new Color(0, 0, 0, 14));
            g2.fillRoundRect(1, 2, getWidth() - 2, getHeight() - 2, 16, 16);
            g2.setColor(Color.WHITE);
            g2.fillRoundRect(0, 0, getWidth() - 2, getHeight() - 3, 16, 16);
            g2.setColor(BORDURE);
            g2.drawRoundRect(0, 0, getWidth() - 3, getHeight() - 4, 16, 16);
            g2.dispose();
        }
    }

    static class Bouton extends JButton {
        private static final long serialVersionUID = 1L;
        private final Color couleur;

        Bouton(String texte, Color couleur) {
            super(texte);
            this.couleur = couleur;
            setFont(police(Font.BOLD, 13f));
            setFocusPainted(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setOpaque(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setPreferredSize(new Dimension(180, 36));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            Color fond = !isEnabled() ? new Color(0xB0BEC5)
                    : getModel().isPressed() ? couleur.darker()
                    : getModel().isRollover() ? couleur.brighter() : couleur;
            g2.setColor(fond);
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
            g2.setColor(Color.WHITE);
            g2.setFont(getFont());
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(getText(), (getWidth() - fm.stringWidth(getText())) / 2,
                    (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
            g2.dispose();
        }
    }

    static Font police(int style, float taille) {
        return POLICE_BASE.deriveFont(style, taille);
    }

    private static Font choisirPolice() {
        Set<String> disponibles = new HashSet<>(Arrays.asList(
                GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        for (String nom : new String[] {"Segoe UI", "Helvetica Neue", "Arial"}) {
            if (disponibles.contains(nom)) {
                return new Font(nom, Font.PLAIN, 12);
            }
        }
        return new Font(Font.SANS_SERIF, Font.PLAIN, 12);
    }
}
