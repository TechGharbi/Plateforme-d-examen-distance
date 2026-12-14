package ui.admin;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.io.File;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.WindowConstants;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;

import model.Presence;
import storage.PresenceFileManager;

/**
 * Tableau de bord administrateur (Phase 7) : consultation, recherche, filtres et export Excel (.xlsx).
 *
 * DONNÉES : une seule source de vérité, le fichier des présences, lu par l'instance
 * PresenceFileManager que ServerDashboard lui transmet (la MÊME que celle du serveur, dans la
 * même JVM). Ses lectures et les écritures du serveur prennent le même verrou : une lecture ne
 * voit jamais une ligne à moitié écrite. Cette classe garde seulement un instantané en mémoire
 * (liste « toutes ») pour filtrer sans relire le fichier à chaque frappe ; il est rechargé par
 * le bouton « Actualiser » et automatiquement après chaque nouvelle présence enregistrée.
 * ATTENTION : ce verrou ne protège que les threads d'UNE JVM. Cette fenêtre ne doit donc pas
 * être utilisée dans un autre processus que celui du serveur : c'est pourquoi elle n'a pas de
 * main() et s'ouvre depuis ServerDashboard.
 *
 * THREADS : la lecture du fichier et l'export Excel s'exécutent dans des SwingWorker ; les
 * composants ne sont modifiés que dans l'EDT.
 */
public final class AdminDashboard extends JFrame {

    private static final long serialVersionUID = 1L;

    // =====================================================================
    // Constantes
    // =====================================================================

    private static final int DELAI_REGROUPEMENT_MS = 150;
    private static final int COL_STATUT = 4;
    private static final String TOUS_MODULES = "Tous les modules";
    private static final String TOUS_STATUTS = "Tous les statuts";
    private static final String TOUTES_DATES = "Toutes les dates";
    private static final DateTimeFormatter FORMAT_HEURE = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter FORMAT_NOM_FICHIER = DateTimeFormatter.ofPattern("yyyyMMdd_HHmm");

    // Palette identique à celle des deux autres tableaux de bord
    private static final Color FOND = new Color(0xF3F6FA);
    private static final Color BLEU_FONCE = new Color(0x15325B);
    private static final Color BLEU_CLAIR = new Color(0x2B6CB0);
    private static final Color TEXTE = new Color(0x263238);
    private static final Color TEXTE_DISCRET = new Color(0x78909C);
    private static final Color BORDURE = new Color(0xD5DDE6);
    private static final Color LIGNE_ALTERNEE = new Color(0xF7F9FC);
    private static final Color VERT = new Color(0x2E7D32);
    private static final Color ORANGE = new Color(0xEF6C00);
    private static final Color GRIS_BOUTON = new Color(0x607D8B);

    private static final Font POLICE_BASE = choisirPolice();

    // =====================================================================
    // Données
    // =====================================================================

    private final transient PresenceFileManager gestionnaire;
    private final File fichierDonnees;
    private final PresenceTableModel modele = new PresenceTableModel();

    // Accédés uniquement depuis l'EDT
    private transient List<Presence> toutes = new ArrayList<>();      // instantané du fichier, plus récentes d'abord
    private transient List<Presence> affichees = new ArrayList<>();   // résultat du filtre courant
    private boolean chargementEnCours = false;
    private boolean chargementDemande = false;
    private boolean exportEnCours = false;
    private boolean miseAJourControles = false;   // vrai pendant qu'on modifie les listes par programme
    private File dernierDossier = null;

    // =====================================================================
    // Composants
    // =====================================================================

    private final JLabel lblTotalEntete = new JLabel("0");
    private final BoutonArrondi btnActualiser = new BoutonArrondi("Actualiser", new Color(0x4F9BE0), 130, 36);

    private final JLabel valTotal = new JLabel("0");
    private final JLabel valPresents = new JLabel("0");
    private final JLabel valAbsents = new JLabel("0");
    private final JLabel valTaux = new JLabel("0,0 %");
    private final JLabel legTotal = new JLabel(" ");
    private final JLabel legPresents = new JLabel(" ");
    private final JLabel legAbsents = new JLabel(" ");
    private final JLabel legTaux = new JLabel(" ");

    private final JTextField champRecherche = new JTextField();
    private final BoutonArrondi btnEffacerRecherche = new BoutonArrondi("Effacer la recherche", GRIS_BOUTON, 170, 34);
    private final JComboBox<String> comboModule = new JComboBox<>();
    private final JComboBox<String> comboStatut = new JComboBox<>(
            new String[] {TOUS_STATUTS, Presence.STATUT_PRESENT, Presence.STATUT_ABSENT});
    private final JComboBox<String> comboDate = new JComboBox<>();
    private final BoutonArrondi btnReinitialiser = new BoutonArrondi("Réinitialiser les filtres", GRIS_BOUTON, 190, 34);

    private final JLabel lblResultats = new JLabel(" ");
    private final JLabel lblResultatsDetail = new JLabel(" ");
    private final BoutonArrondi btnExporter = new BoutonArrondi("Exporter vers Excel", VERT, 190, 38);

    private final JTable tableau = new JTable(modele);
    private final CardLayout cartes = new CardLayout();
    private final JPanel zoneTable = new JPanel(cartes);
    private final JLabel lblVideTitre = new JLabel(" ");
    private final JLabel lblVideAide = new JLabel(" ");
    private JScrollPane defilementTableau;
    private final JLabel lblStatut = new JLabel("Prêt.");

    // Regroupement des événements rapprochés (une rafale = un seul traitement)
    private final Timer minuteurRecherche = new Timer(DELAI_REGROUPEMENT_MS, e -> appliquerFiltre());
    private final Timer minuteurChargement = new Timer(DELAI_REGROUPEMENT_MS, e -> charger());

    // =====================================================================
    // Construction
    // =====================================================================

    /**
     * @param gestionnaire   LE gestionnaire de fichier partagé avec le serveur (même instance)
     * @param cheminFichier  chemin du fichier des présences : jamais écrit ici, il sert seulement à
     *                       interdire un export vers ce fichier
     * À appeler dans l'EDT.
     */
    public AdminDashboard(PresenceFileManager gestionnaire, String cheminFichier) {
        super("Plateforme d'examen à distance - Tableau de bord administrateur");
        this.gestionnaire = gestionnaire;
        this.fichierDonnees = new File(cheminFichier);

        minuteurRecherche.setRepeats(false);
        minuteurChargement.setRepeats(false);

        construireInterface();
        configurerActions();
        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);   // fermer cette fenêtre n'arrête PAS le serveur

        afficherVide("Chargement des présences...", " ");
        charger();
    }

    /**
     * Demande une actualisation (appelée par ServerDashboard après chaque présence enregistrée).
     * Utilisable depuis n'importe quel thread ; plusieurs demandes rapprochées = une seule lecture.
     */
    public void demanderActualisation() {
        SwingUtilities.invokeLater(() -> {
            if (!minuteurChargement.isRunning()) {
                minuteurChargement.start();
            }
        });
    }

    @Override
    public void dispose() {
        minuteurRecherche.stop();
        minuteurChargement.stop();
        super.dispose();
    }

    private void construireInterface() {
        JPanel racine = new JPanel(new BorderLayout());
        racine.setBackground(FOND);
        racine.add(construireEntete(), BorderLayout.NORTH);
        racine.add(construireCorps(), BorderLayout.CENTER);
        lblStatut.setFont(police(Font.PLAIN, 12f));
        lblStatut.setForeground(TEXTE_DISCRET);
        lblStatut.setBorder(new EmptyBorder(6, 22, 8, 22));
        racine.add(lblStatut, BorderLayout.SOUTH);
        setContentPane(racine);

        // Noms de composants : utiles pour les tests automatiques et l'accessibilité
        btnActualiser.setName("btnActualiser");
        lblTotalEntete.setName("lblTotalEntete");
        valTotal.setName("valTotal");
        valPresents.setName("valPresents");
        valAbsents.setName("valAbsents");
        valTaux.setName("valTaux");
        champRecherche.setName("champRecherche");
        btnEffacerRecherche.setName("btnEffacerRecherche");
        comboModule.setName("comboModule");
        comboStatut.setName("comboStatut");
        comboDate.setName("comboDate");
        btnReinitialiser.setName("btnReinitialiser");
        lblResultats.setName("lblResultats");
        lblResultatsDetail.setName("lblResultatsDetail");
        btnExporter.setName("btnExporter");
        tableau.setName("tableauAdmin");
        lblVideTitre.setName("lblVideTitre");
        lblVideAide.setName("lblVideAide");
        lblStatut.setName("lblStatut");

        setSize(1120, 920);
        setMinimumSize(new Dimension(960, 720));
        setLocationRelativeTo(null);
    }

    // ---------- A. En-tête ----------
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
        JLabel sousTitre = new JLabel("Tableau de bord administrateur");
        sousTitre.setFont(police(Font.PLAIN, 14f));
        sousTitre.setForeground(new Color(0xBBD3F0));
        JPanel textes = new JPanel();
        textes.setOpaque(false);
        textes.setLayout(new BoxLayout(textes, BoxLayout.Y_AXIS));
        textes.add(titre);
        textes.add(Box.createVerticalStrut(4));
        textes.add(sousTitre);

        JLabel intituleTotal = new JLabel("PRÉSENCES ENREGISTRÉES");
        intituleTotal.setFont(police(Font.BOLD, 10f));
        intituleTotal.setForeground(new Color(0xBBD3F0));
        lblTotalEntete.setFont(police(Font.BOLD, 28f));
        lblTotalEntete.setForeground(Color.WHITE);
        JPanel total = new JPanel();
        total.setOpaque(false);
        total.setLayout(new BoxLayout(total, BoxLayout.Y_AXIS));
        intituleTotal.setAlignmentX(Component.RIGHT_ALIGNMENT);
        lblTotalEntete.setAlignmentX(Component.RIGHT_ALIGNMENT);
        total.add(intituleTotal);
        total.add(lblTotalEntete);

        JPanel droite = new JPanel(new FlowLayout(FlowLayout.RIGHT, 22, 4));
        droite.setOpaque(false);
        droite.add(total);
        droite.add(btnActualiser);

        entete.add(textes, BorderLayout.WEST);
        entete.add(droite, BorderLayout.EAST);
        return entete;
    }

    private JComponent construireCorps() {
        JPanel corps = new JPanel(new BorderLayout(0, 12));
        corps.setOpaque(false);
        corps.setBorder(new EmptyBorder(14, 20, 6, 20));

        JPanel haut = new JPanel();
        haut.setOpaque(false);
        haut.setLayout(new BoxLayout(haut, BoxLayout.Y_AXIS));
        haut.add(construireStatistiques());
        haut.add(Box.createVerticalStrut(12));
        haut.add(construireFiltres());
        haut.add(Box.createVerticalStrut(12));
        haut.add(construireBarreResultats());
        corps.add(haut, BorderLayout.NORTH);
        corps.add(construireTableau(), BorderLayout.CENTER);
        return corps;
    }

    // ---------- B. Statistiques générales (toutes les données, jamais filtrées) ----------
    private JComponent construireStatistiques() {
        JPanel ligne = new JPanel(new GridLayout(1, 4, 14, 0));
        ligne.setOpaque(false);
        ligne.add(carteStatistique("PRÉSENCES (TOTAL)", valTotal, legTotal, TEXTE));
        ligne.add(carteStatistique("PRÉSENTS", valPresents, legPresents, VERT));
        ligne.add(carteStatistique("ABSENTS", valAbsents, legAbsents, ORANGE));
        ligne.add(carteStatistique("TAUX DE PRÉSENCE", valTaux, legTaux, BLEU_CLAIR));
        return ligne;
    }

    private JComponent carteStatistique(String titre, JLabel valeur, JLabel legende, Color couleur) {
        Carte carte = new Carte(new BorderLayout(0, 2));
        carte.add(titreDeCarte(titre), BorderLayout.NORTH);
        valeur.setFont(police(Font.BOLD, 30f));
        valeur.setForeground(couleur);
        carte.add(valeur, BorderLayout.CENTER);
        legende.setFont(police(Font.PLAIN, 12f));
        legende.setForeground(TEXTE_DISCRET);
        carte.add(legende, BorderLayout.SOUTH);
        return carte;
    }

    // ---------- D. Recherche et E. Filtres ----------
    private JComponent construireFiltres() {
        Carte carte = new Carte(new BorderLayout(0, 8));
        carte.add(titreDeCarte("RECHERCHE ET FILTRES"), BorderLayout.NORTH);

        JPanel grille = new JPanel(new GridBagLayout());
        grille.setOpaque(false);
        GridBagConstraints c = new GridBagConstraints();
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;

        // ligne 1 : recherche (matricule ou nom) + bouton d'effacement
        champRecherche.setFont(police(Font.PLAIN, 14f));
        champRecherche.setPreferredSize(new Dimension(100, 34));
        champRecherche.setToolTipText("Tapez une partie du matricule ou du nom (majuscules et minuscules ignorées)");
        c.gridx = 0; c.gridy = 0; c.gridwidth = 3; c.weightx = 1; c.insets = new Insets(0, 0, 2, 12);
        grille.add(petitTitre("RECHERCHER UN ÉTUDIANT (MATRICULE OU NOM)"), c);
        c.gridy = 1; c.insets = new Insets(0, 0, 10, 12);
        grille.add(champRecherche, c);
        c.gridx = 3; c.gridwidth = 1; c.weightx = 0; c.fill = GridBagConstraints.NONE; c.insets = new Insets(0, 0, 10, 0);
        grille.add(btnEffacerRecherche, c);

        // ligne 2 : filtres combinables + réinitialisation
        c.fill = GridBagConstraints.HORIZONTAL; c.gridwidth = 1; c.weightx = 1;
        c.gridx = 0; c.gridy = 2; c.insets = new Insets(0, 0, 2, 12);
        grille.add(petitTitre("MODULE"), c);
        c.gridx = 1;
        grille.add(petitTitre("STATUT"), c);
        c.gridx = 2;
        grille.add(petitTitre("DATE"), c);

        for (JComboBox<String> combo : Arrays.asList(comboModule, comboStatut, comboDate)) {
            combo.setFont(police(Font.PLAIN, 13f));
            combo.setPreferredSize(new Dimension(100, 34));
        }
        comboModule.addItem(TOUS_MODULES);
        comboDate.addItem(TOUTES_DATES);
        c.gridy = 3; c.insets = new Insets(0, 0, 0, 12);
        c.gridx = 0; grille.add(comboModule, c);
        c.gridx = 1; grille.add(comboStatut, c);
        c.gridx = 2; grille.add(comboDate, c);
        c.gridx = 3; c.weightx = 0; c.fill = GridBagConstraints.NONE; c.insets = new Insets(0, 0, 0, 0);
        grille.add(btnReinitialiser, c);

        carte.add(grille, BorderLayout.CENTER);
        return carte;
    }

    // ---------- F. Résultats filtrés + G. Export ----------
    private JComponent construireBarreResultats() {
        JPanel barre = new JPanel(new BorderLayout());
        barre.setOpaque(false);

        lblResultats.setFont(police(Font.BOLD, 15f));
        lblResultats.setForeground(TEXTE);
        lblResultatsDetail.setFont(police(Font.PLAIN, 12f));
        lblResultatsDetail.setForeground(TEXTE_DISCRET);
        JPanel textes = new JPanel();
        textes.setOpaque(false);
        textes.setLayout(new BoxLayout(textes, BoxLayout.Y_AXIS));
        textes.add(lblResultats);
        textes.add(Box.createVerticalStrut(2));
        textes.add(lblResultatsDetail);

        btnExporter.setToolTipText("Exporte les présences affichées vers un fichier Excel (.xlsx)");
        barre.add(textes, BorderLayout.WEST);
        barre.add(btnExporter, BorderLayout.EAST);
        return barre;
    }

    // ---------- C. Tableau principal ----------
    private JComponent construireTableau() {
        Carte carte = new Carte(new BorderLayout());

        tableau.setRowHeight(28);
        tableau.setShowGrid(false);
        tableau.setIntercellSpacing(new Dimension(0, 0));
        tableau.setFillsViewportHeight(true);
        tableau.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tableau.setFont(police(Font.PLAIN, 13f));
        tableau.setDefaultRenderer(Object.class, new RenduCellule());
        tableau.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);

        JTableHeader entete = tableau.getTableHeader();
        entete.setReorderingAllowed(false);
        entete.setPreferredSize(new Dimension(0, 34));
        entete.setDefaultRenderer(new RenduEntete());

        int[] largeurs = {120, 260, 180, 170, 110};
        for (int i = 0; i < largeurs.length; i++) {
            tableau.getColumnModel().getColumn(i).setPreferredWidth(largeurs[i]);
        }

        defilementTableau = new JScrollPane(tableau);
        defilementTableau.setBorder(BorderFactory.createLineBorder(BORDURE));
        defilementTableau.getViewport().setBackground(Color.WHITE);

        // Message affiché à la place du tableau quand il n'y a rien à montrer
        JPanel vide = new JPanel(new GridBagLayout());
        vide.setBackground(Color.WHITE);
        vide.setBorder(BorderFactory.createLineBorder(BORDURE));
        lblVideTitre.setFont(police(Font.BOLD, 17f));
        lblVideTitre.setForeground(TEXTE);
        lblVideAide.setFont(police(Font.PLAIN, 13f));
        lblVideAide.setForeground(TEXTE_DISCRET);
        JPanel messages = new JPanel();
        messages.setOpaque(false);
        messages.setLayout(new BoxLayout(messages, BoxLayout.Y_AXIS));
        lblVideTitre.setAlignmentX(Component.CENTER_ALIGNMENT);
        lblVideAide.setAlignmentX(Component.CENTER_ALIGNMENT);
        messages.add(lblVideTitre);
        messages.add(Box.createVerticalStrut(6));
        messages.add(lblVideAide);
        vide.add(messages);

        zoneTable.setOpaque(false);
        zoneTable.add(defilementTableau, "table");
        zoneTable.add(vide, "vide");
        carte.add(zoneTable, BorderLayout.CENTER);
        return carte;
    }

    private JLabel titreDeCarte(String texte) {
        JLabel titre = new JLabel(texte);
        titre.setFont(police(Font.BOLD, 11f));
        titre.setForeground(TEXTE_DISCRET);
        return titre;
    }

    private JLabel petitTitre(String texte) {
        JLabel titre = new JLabel(texte);
        titre.setFont(police(Font.BOLD, 10f));
        titre.setForeground(TEXTE_DISCRET);
        return titre;
    }

    // =====================================================================
    // Actions
    // =====================================================================

    private void configurerActions() {
        btnActualiser.addActionListener(e -> charger());
        btnExporter.addActionListener(e -> exporter());

        // Recherche : chaque frappe relance le filtre APRÈS un court délai (regroupement)
        champRecherche.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { rechercheModifiee(); }
            @Override public void removeUpdate(DocumentEvent e) { rechercheModifiee(); }
            @Override public void changedUpdate(DocumentEvent e) { rechercheModifiee(); }
        });
        btnEffacerRecherche.addActionListener(e -> {
            miseAJourControles = true;
            try {
                champRecherche.setText("");
            } finally {
                miseAJourControles = false;
            }
            minuteurRecherche.stop();
            appliquerFiltre();
            champRecherche.requestFocusInWindow();
        });

        // Filtres : effet immédiat (sauf pendant une mise à jour des listes par programme)
        comboModule.addActionListener(e -> filtreModifie());
        comboStatut.addActionListener(e -> filtreModifie());
        comboDate.addActionListener(e -> filtreModifie());
        btnReinitialiser.addActionListener(e -> {
            miseAJourControles = true;
            try {
                champRecherche.setText("");
                comboModule.setSelectedIndex(0);
                comboStatut.setSelectedIndex(0);
                comboDate.setSelectedIndex(0);
            } finally {
                miseAJourControles = false;
            }
            minuteurRecherche.stop();
            appliquerFiltre();
        });
    }

    private void rechercheModifiee() {
        if (!miseAJourControles) {
            minuteurRecherche.restart();
        }
    }

    private void filtreModifie() {
        if (!miseAJourControles) {
            appliquerFiltre();
        }
    }

    // =====================================================================
    // Chargement des données (arrière-plan)
    // =====================================================================

    /**
     * Relit le fichier dans un SwingWorker (jamais dans l'EDT). Si une lecture est déjà en cours,
     * on en redemande UNE seule à sa fin : jamais plusieurs chargements concurrents.
     */
    private void charger() {
        minuteurChargement.stop();
        if (chargementEnCours) {
            chargementDemande = true;
            return;
        }
        chargementEnCours = true;
        afficherStatut("Chargement des présences...");

        new SwingWorker<List<Presence>, Void>() {
            @Override
            protected List<Presence> doInBackground() throws Exception {
                return gestionnaire.lireTout();    // même verrou que les écritures du serveur
            }

            @Override
            protected void done() {
                chargementEnCours = false;
                try {
                    appliquerDonnees(get());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    afficherStatut("Lecture impossible : " + cause.getMessage());
                    JOptionPane.showMessageDialog(AdminDashboard.this,
                            "Impossible de lire le fichier des présences :\n" + cause.getMessage(),
                            "Erreur de lecture", JOptionPane.ERROR_MESSAGE);
                }
                if (chargementDemande) {
                    chargementDemande = false;
                    charger();
                }
            }
        }.execute();
    }

    /** Remplace l'instantané, recalcule les statistiques générales et les listes de filtres. */
    private void appliquerDonnees(List<Presence> lues) {
        List<Presence> recentesDabord = new ArrayList<>(lues);
        Collections.reverse(recentesDabord);          // le fichier est dans l'ordre d'arrivée
        toutes = recentesDabord;

        Statistiques stats = Statistiques.calculer(toutes);
        valTotal.setText(String.valueOf(stats.getTotal()));
        valPresents.setText(String.valueOf(stats.getPresents()));
        valAbsents.setText(String.valueOf(stats.getAbsents()));
        valTaux.setText(stats.tauxFormate());
        legTotal.setText(stats.getTotal() == 0 ? "aucune présence enregistrée" : "toutes les données du fichier");
        legPresents.setText(pourcentageDe(stats.getPresents(), stats.getTotal()));
        legAbsents.setText(pourcentageDe(stats.getAbsents(), stats.getTotal()));
        legTaux.setText("Présents / total");
        lblTotalEntete.setText(String.valueOf(stats.getTotal()));

        actualiserListesFiltres();
        appliquerFiltre();
        afficherStatut("Dernière actualisation : " + LocalTime.now().format(FORMAT_HEURE) + " - "
                + stats.getTotal() + " présence(s) lue(s) dans " + fichierDonnees.getName());
    }

    private static String pourcentageDe(int partie, int total) {
        return total == 0 ? " " : String.format(java.util.Locale.FRANCE, "%.1f %% du total", partie * 100.0 / total);
    }

    /** Les modules et les dates proposés viennent des données réelles (rien n'est écrit en dur). */
    private void actualiserListesFiltres() {
        Object moduleChoisi = comboModule.getSelectedItem();
        Object dateChoisie = comboDate.getSelectedItem();
        miseAJourControles = true;
        try {
            comboModule.removeAllItems();
            comboModule.addItem(TOUS_MODULES);
            for (String m : FiltrePresences.modulesDistincts(toutes)) {
                comboModule.addItem(m);
            }
            comboModule.setSelectedItem(moduleChoisi);          // sans effet si la valeur a disparu
            if (comboModule.getSelectedItem() == null) {
                comboModule.setSelectedIndex(0);
            }

            comboDate.removeAllItems();
            comboDate.addItem(TOUTES_DATES);
            for (String d : FiltrePresences.joursDistincts(toutes)) {
                comboDate.addItem(d);
            }
            comboDate.setSelectedItem(dateChoisie);
            if (comboDate.getSelectedItem() == null) {
                comboDate.setSelectedIndex(0);
            }
        } finally {
            miseAJourControles = false;
        }
    }

    // =====================================================================
    // Filtrage et affichage (dans l'EDT, sur l'instantané en mémoire)
    // =====================================================================

    private FiltrePresences construireFiltre() {
        String module = comboModule.getSelectedIndex() <= 0 ? null : (String) comboModule.getSelectedItem();
        String statut = null;
        if (comboStatut.getSelectedIndex() == 1) {
            statut = Presence.STATUT_PRESENT;
        } else if (comboStatut.getSelectedIndex() == 2) {
            statut = Presence.STATUT_ABSENT;
        }
        String date = comboDate.getSelectedIndex() <= 0 ? null : (String) comboDate.getSelectedItem();
        return new FiltrePresences(champRecherche.getText(), module, statut, date);
    }

    private void appliquerFiltre() {
        minuteurRecherche.stop();
        FiltrePresences filtre = construireFiltre();
        affichees = filtre.filtrer(toutes);
        modele.setPresences(affichees);

        int total = toutes.size();
        int n = affichees.size();
        Statistiques sf = Statistiques.calculer(affichees);

        // Statistiques des RÉSULTATS : distinctes des statistiques générales du haut de la fenêtre
        if (total == 0) {
            lblResultats.setText("Aucune présence enregistrée");
            lblResultatsDetail.setText("Le tableau se remplira dès qu'un étudiant enverra sa présence.");
        } else if (!filtre.estActif()) {
            lblResultats.setText(n + " présence(s) affichée(s) sur " + total + " - aucun filtre actif");
            lblResultatsDetail.setText("Résultats : " + sf.getPresents() + " Présent, " + sf.getAbsents()
                    + " Absent - taux de présence " + sf.tauxFormate());
        } else {
            lblResultats.setText(n + " résultat(s) affiché(s) sur " + total + " présence(s)");
            lblResultatsDetail.setText("Dans ces résultats : " + sf.getPresents() + " Présent, " + sf.getAbsents()
                    + " Absent - taux de présence " + sf.tauxFormate());
        }

        if (n > 0) {
            cartes.show(zoneTable, "table");
            defilementTableau.getVerticalScrollBar().setValue(0);
        } else if (total == 0) {
            afficherVide("Aucune présence enregistrée pour le moment.",
                    "Les présences envoyées par les étudiants apparaîtront ici automatiquement.");
        } else {
            afficherVide("Aucun résultat ne correspond à la recherche ou aux filtres.",
                    "Modifiez la recherche ou cliquez sur « Réinitialiser les filtres ».");
        }
    }

    private void afficherVide(String titre, String aide) {
        lblVideTitre.setText(titre);
        lblVideAide.setText(aide);
        cartes.show(zoneTable, "vide");
    }

    private void afficherStatut(String texte) {
        lblStatut.setText(texte);
    }

    // =====================================================================
    // Export Excel (.xlsx)
    // =====================================================================

    /** Clic sur « Exporter vers Excel » : choix du fichier dans l'EDT, écriture en arrière-plan. */
    private void exporter() {
        if (exportEnCours) {
            return;
        }
        File dossier = dernierDossier != null ? dernierDossier : new File(System.getProperty("user.dir"));
        JFileChooser selecteur = new JFileChooser(dossier);
        selecteur.setDialogTitle("Exporter les présences affichées vers Excel");
        selecteur.setFileFilter(new FileNameExtensionFilter("Classeur Excel (*.xlsx)", "xlsx"));
        selecteur.setSelectedFile(new File(dossier, "presences_" + LocalDateTime.now().format(FORMAT_NOM_FICHIER) + ".xlsx"));
        if (selecteur.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }

        File fichier = selecteur.getSelectedFile();
        if (!fichier.getName().contains(".")) {
            fichier = new File(fichier.getParentFile(), fichier.getName() + ".xlsx");
        }
        if (memeFichier(fichier, fichierDonnees)) {
            JOptionPane.showMessageDialog(this,
                    "Ce fichier contient les présences enregistrées : il ne peut pas servir à l'export.\n"
                            + "Choisissez un autre nom de fichier.",
                    "Export refusé", JOptionPane.ERROR_MESSAGE);
            return;
        }
        if (fichier.exists() && JOptionPane.showConfirmDialog(this,
                "Le fichier « " + fichier.getName() + " » existe déjà. Voulez-vous le remplacer ?",
                "Remplacer le fichier ?", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE)
                != JOptionPane.YES_OPTION) {
            return;
        }
        dernierDossier = fichier.getParentFile();
        exporterVers(fichier);
    }

    private void exporterVers(final File fichier) {
        exportEnCours = true;
        btnExporter.setEnabled(false);
        afficherStatut("Export en cours vers " + fichier.getName() + "...");
        final List<Presence> aExporter = new ArrayList<>(affichees);   // ce qui est affiché à cet instant
        // Copie du contenu du tableau (dans l'EDT) : le worker n'accède plus au modèle Swing
        final List<String> entetes = new ArrayList<>();
        for (int c = 0; c < modele.getColumnCount(); c++) {
            entetes.add(modele.getColumnName(c));
        }
        final List<String[]> lignes = new ArrayList<>();
        for (int r = 0; r < modele.getRowCount(); r++) {
            String[] ligne = new String[modele.getColumnCount()];
            for (int c = 0; c < ligne.length; c++) {
                Object v = modele.getValueAt(r, c);
                ligne[c] = v == null ? "" : v.toString();
            }
            lignes.add(ligne);
        }

        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                ExcelExporter.exporter(entetes, lignes, COL_STATUT, fichier);   // hors EDT
                return null;
            }

            @Override
            protected void done() {
                exportEnCours = false;
                btnExporter.setEnabled(true);
                try {
                    get();
                    afficherStatut("Export terminé : " + aExporter.size() + " ligne(s) dans " + fichier.getName());
                    JOptionPane.showMessageDialog(AdminDashboard.this,
                            "Export terminé : " + aExporter.size() + " présence(s) exportée(s) dans\n"
                                    + fichier.getAbsolutePath(),
                            "Export Excel", JOptionPane.INFORMATION_MESSAGE);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    afficherStatut("Export impossible : " + cause.getMessage());
                    JOptionPane.showMessageDialog(AdminDashboard.this,
                            "L'export a échoué :\n" + cause.getMessage(),
                            "Erreur d'export", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private static boolean memeFichier(File a, File b) {
        try {
            return a.getCanonicalFile().equals(b.getCanonicalFile());
        } catch (IOException e) {
            return a.getAbsoluteFile().equals(b.getAbsoluteFile());
        }
    }

    // =====================================================================
    // Composants graphiques personnalisés (dessin uniquement)
    // =====================================================================

    /** Panneau blanc à coins arrondis. */
    private static class Carte extends JPanel {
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

    /** Bouton plein à coins arrondis (grisé quand il est désactivé). */
    private static class BoutonArrondi extends JButton {
        private static final long serialVersionUID = 1L;
        private final Color couleur;

        BoutonArrondi(String texte, Color couleur, int largeur, int hauteur) {
            super(texte);
            this.couleur = couleur;
            setFont(police(Font.BOLD, 13f));
            setForeground(Color.WHITE);
            setFocusPainted(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setOpaque(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setPreferredSize(new Dimension(largeur, hauteur));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            Color fond;
            if (!isEnabled()) {
                fond = new Color(0xB0BEC5);
            } else if (getModel().isPressed()) {
                fond = couleur.darker();
            } else if (getModel().isRollover()) {
                fond = new Color(Math.min(255, couleur.getRed() + 25), Math.min(255, couleur.getGreen() + 25),
                        Math.min(255, couleur.getBlue() + 25));
            } else {
                fond = couleur;
            }
            g2.setColor(fond);
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);

            g2.setFont(getFont());
            g2.setColor(isEnabled() ? Color.WHITE : new Color(0xECEFF1));
            FontMetrics fm = g2.getFontMetrics();
            int x = (getWidth() - fm.stringWidth(getText())) / 2;
            int y = (getHeight() - fm.getHeight()) / 2 + fm.getAscent();
            g2.drawString(getText(), x, y);
            g2.dispose();
        }
    }

    /** Rendu des cellules : lignes alternées, statut coloré (Présent en vert, Absent en orange). */
    private static class RenduCellule extends DefaultTableCellRenderer {
        private static final long serialVersionUID = 1L;

        @Override
        public Component getTableCellRendererComponent(JTable table, Object valeur, boolean selectionnee,
                boolean focus, int ligne, int colonne) {
            super.getTableCellRendererComponent(table, valeur, selectionnee, false, ligne, colonne);
            setBorder(new EmptyBorder(0, 10, 0, 10));
            if (!selectionnee) {
                setBackground(ligne % 2 == 0 ? Color.WHITE : LIGNE_ALTERNEE);
                setForeground(TEXTE);
            }
            if (colonne == COL_STATUT && valeur instanceof String) {
                String statut = Presence.normaliserStatut((String) valeur);
                setFont(getFont().deriveFont(Font.BOLD));
                if (!selectionnee && statut != null) {
                    setForeground(Presence.STATUT_PRESENT.equals(statut) ? VERT : ORANGE);
                }
            }
            return this;
        }
    }

    /** Rendu de l'en-tête du tableau. */
    private static class RenduEntete extends DefaultTableCellRenderer {
        private static final long serialVersionUID = 1L;

        @Override
        public Component getTableCellRendererComponent(JTable table, Object valeur, boolean selectionnee,
                boolean focus, int ligne, int colonne) {
            super.getTableCellRendererComponent(table, valeur, false, false, ligne, colonne);
            setOpaque(true);
            setBackground(BLEU_FONCE);
            setForeground(Color.WHITE);
            setFont(police(Font.BOLD, 12f));
            setBorder(new EmptyBorder(0, 10, 0, 10));
            setHorizontalAlignment(SwingConstants.LEFT);
            return this;
        }
    }

    // =====================================================================
    // Police
    // =====================================================================

    private static Font police(int style, float taille) {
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