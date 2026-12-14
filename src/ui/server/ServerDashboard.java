package ui.server;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.GraphicsEnvironment;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextPane;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.WindowConstants;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.JTableHeader;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultCaret;
import javax.swing.text.Element;
import javax.swing.text.Style;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;

import common.Protocole;
import model.Presence;
import server.ServeurExamen;
import server.ServerListener;
import storage.PresenceFileManager;
import ui.admin.AdminDashboard;

/**
 * Tableau de bord Swing du serveur (Phase 5).
 *
 * Cette classe ne contient AUCUN code réseau : elle PILOTE le ServeurExamen existant
 * (demarrer / arreter / isRunning / getNombreClients) et reçoit ses événements par le
 * ServerListener. Le serveur console (ServeurExamen.main) reste utilisable séparément.
 *
 * RÈGLES DE THREADS (très importantes en Swing) :
 *  1. Tous les composants Swing ne sont modifiés que par l'Event Dispatch Thread (EDT).
 *  2. Les callbacks du ServerListener arrivent depuis les threads du serveur : ils ne
 *     touchent jamais un composant directement, ils passent par SwingUtilities.invokeLater().
 *  3. demarrer(), arreter() et la lecture du fichier sont exécutés dans des SwingWorker
 *     (thread d'arrière-plan) : l'interface ne se fige jamais.
 *  4. Une petite machine à états (ARRETE, DEMARRAGE, EN_MARCHE, ARRET) empêche les appels
 *     répétés ou simultanés à demarrer() / arreter() : les boutons sont désactivés pendant
 *     les transitions.
 */
public final class ServerDashboard extends JFrame {

    private static final long serialVersionUID = 1L;

    // =====================================================================
    // Constantes
    // =====================================================================

    private static final int MAX_LIGNES_JOURNAL = 500;    // le journal ne grossit pas indéfiniment
    private static final int MAX_LIGNES_TABLEAU = 100;    // nombre de présences récentes affichées
    private static final int LIGNES_PAR_LOT = 40;         // lignes insérées dans le journal à chaque "tour"
    private static final int COL_STATUT = 4;
    private static final String[] COLONNES = {"Matricule", "Nom", "Module", "Date/Heure", "Statut"};
    private static final DateTimeFormatter FORMAT_HEURE = DateTimeFormatter.ofPattern("HH:mm:ss");

    // Palette discrète
    private static final Color FOND = new Color(0xF3F6FA);
    private static final Color BLEU_FONCE = new Color(0x15325B);
    private static final Color BLEU_CLAIR = new Color(0x2B6CB0);
    private static final Color TEXTE = new Color(0x263238);
    private static final Color TEXTE_DISCRET = new Color(0x78909C);
    private static final Color BORDURE = new Color(0xD5DDE6);
    private static final Color LIGNE_ALTERNEE = new Color(0xF7F9FC);
    private static final Color VERT = new Color(0x2E7D32);
    private static final Color ROUGE = new Color(0xC62828);
    private static final Color ORANGE = new Color(0xEF6C00);
    private static final Color BLEU_EVENEMENT = new Color(0x1E6FB8);
    private static final Color GRIS_BOUTON = new Color(0x607D8B);

    private static final Font POLICE_BASE = choisirPolice();

    /** États du serveur vus par l'interface. Lus et modifiés uniquement dans l'EDT. */
    private enum Etat { ARRETE, DEMARRAGE, EN_MARCHE, ARRET }

    /** Types d'événements du journal (chacun a son libellé et sa couleur). */
    private enum Type {
        SERVEUR("SERVEUR", new Color(0x455A64)),
        CLIENT("CLIENT", BLEU_EVENEMENT),
        PRESENCE("PRÉSENCE", VERT),
        ERREUR("ERREUR", ROUGE);

        final String libelle;
        final Color couleur;

        Type(String libelle, Color couleur) {
            this.libelle = libelle;
            this.couleur = couleur;
        }
    }

    // =====================================================================
    // Données (le serveur et le fichier existent déjà : on les réutilise)
    // =====================================================================

    private final int port;
    private final transient PresenceFileManager gestionnaire;
    private final String cheminFichier;
    private transient AdminDashboard admin;     // fenêtre administrateur (null tant qu'elle n'est pas ouverte) ; EDT uniquement
    private final transient ServeurExamen serveur;

    // État de l'interface : accédé uniquement depuis l'EDT
    private Etat etat = Etat.ARRETE;
    private boolean fermetureDemandee = false;
    private String erreurDemarrage = null;        // dernière erreur reçue pendant un démarrage
    private boolean rechargementEnCours = false;  // lecture du fichier en cours ?
    private boolean rechargementDemande = false;  // une nouvelle lecture est demandée pendant la précédente
    // Regroupe les demandes de rechargement : une rafale de présences = un seul rafraîchissement
    // du tableau toutes les 150 ms au plus (le minuteur s'exécute dans l'EDT)
    private final Timer minuteurRechargement = new Timer(150, e -> recharger());
    // Journal : les événements sont mis dans une file (utilisable depuis n'importe quel thread),
    // puis insérés dans le JTextPane PAR LOTS dans l'EDT. Une rafale de 500 événements ne bloque
    // ainsi jamais l'interface : entre deux lots, l'EDT traite les clics et le dessin.
    private final transient Queue<Entree> fileJournal = new ConcurrentLinkedQueue<>();
    private final Timer minuteurJournal = new Timer(40, e -> viderJournal());

    // =====================================================================
    // Composants
    // =====================================================================

    private final Pastille pastille = new Pastille();
    private final JLabel lblEtatEntete = new JLabel("Serveur arrêté");
    private final BoutonArrondi btnDemarrer = new BoutonArrondi("Démarrer le serveur", VERT, 200, 40);
    private final BoutonArrondi btnArreter = new BoutonArrondi("Arrêter le serveur", ROUGE, 200, 40);
    private final BoutonArrondi btnEffacer = new BoutonArrondi("Effacer le journal", GRIS_BOUTON, 150, 30);
    private transient ProfesseurFrame professeur;   // espace professeur (examen, questions) ; créé masqué ; EDT uniquement
    private final BoutonArrondi btnProf = new BoutonArrondi("Espace professeur (examen)", ORANGE, 230, 40);
    private final BoutonArrondi btnAdmin = new BoutonArrondi("Ouvrir le tableau de bord administrateur", BLEU_CLAIR, 340, 30);
    private final JLabel lblPort = new JLabel();
    private final JLabel valEtat = new JLabel("Arrêté");
    private final JLabel valClients = new JLabel("0");
    private final JLabel valPresences = new JLabel("0");
    private final JTextPane journal = new JTextPane();
    private final JLabel lblTitreTable = new JLabel("Présences récentes");
    private final JLabel lblStatut = new JLabel("Prêt.");
    private final DefaultTableModel modeleTable = new DefaultTableModel(COLONNES, 0) {
        @Override
        public boolean isCellEditable(int ligne, int colonne) {
            return false;   // tableau en lecture seule
        }
    };
    private final JTable tableau = new JTable(modeleTable);
    private JScrollPane defilementTableau;

    // =====================================================================
    // Construction
    // =====================================================================

    /** Tableau de bord sur le port et le fichier par défaut du projet. */
    public ServerDashboard() {
        this(Protocole.PORT, ServeurExamen.FICHIER);
    }

    /**
     * @param port          port d'écoute du serveur
     * @param cheminFichier fichier des présences (presences.txt)
     * À appeler dans l'EDT (comme toute création de composants Swing).
     */
    public ServerDashboard(int port, String cheminFichier) {
        super("Plateforme d'examen à distance - Tableau de bord du serveur");
        this.port = port;
        this.cheminFichier = cheminFichier;
        this.gestionnaire = new PresenceFileManager(cheminFichier);
        // Le serveur est créé ARRÊTÉ : il ne démarre que sur clic du bouton.
        this.serveur = new ServeurExamen(port, gestionnaire, new EcouteurSwing());
        this.professeur = new ProfesseurFrame(serveur);   // masquée tant qu'on ne clique pas sur le bouton

        minuteurRechargement.setRepeats(false);
        construireInterface();
        configurerActions();
        configurerFermeture();

        appliquerEtat(Etat.ARRETE);
        enfiler(Type.SERVEUR, "Tableau de bord prêt. Le serveur est arrêté.");
        recharger();   // affiche les présences DÉJÀ présentes dans le fichier (lecture en arrière-plan)
    }

    private void construireInterface() {
        JPanel racine = new JPanel(new BorderLayout());
        racine.setBackground(FOND);
        racine.add(construireEntete(), BorderLayout.NORTH);
        racine.add(construireCorps(), BorderLayout.CENTER);
        racine.add(construireBarreStatut(), BorderLayout.SOUTH);
        setContentPane(racine);

        // Noms de composants : utiles pour les tests automatiques et l'accessibilité
        btnDemarrer.setName("btnDemarrer");
        btnArreter.setName("btnArreter");
        btnEffacer.setName("btnEffacer");
        btnAdmin.setName("btnAdmin");
        btnProf.setName("btnProf");
        valEtat.setName("valEtat");
        valClients.setName("valClients");
        valPresences.setName("valPresences");
        lblPort.setName("lblPort");
        lblEtatEntete.setName("lblEtatEntete");
        journal.setName("journal");
        tableau.setName("tableauPresences");

        setSize(1020, 840);
        setMinimumSize(new Dimension(860, 640));
        setLocationRelativeTo(null);
    }

    // ---------- A. En-tête ----------
    private JComponent construireEntete() {
        JPanel entete = new JPanel(new BorderLayout()) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setPaint(new GradientPaint(0, 0, BLEU_FONCE, getWidth(), 0, BLEU_CLAIR));
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.dispose();
            }
        };
        entete.setBorder(new EmptyBorder(18, 24, 18, 24));

        JLabel titre = new JLabel("Plateforme d'examen à distance");
        titre.setFont(police(Font.BOLD, 24f));
        titre.setForeground(Color.WHITE);
        JLabel sousTitre = new JLabel("Tableau de bord du serveur");
        sousTitre.setFont(police(Font.PLAIN, 14f));
        sousTitre.setForeground(new Color(0xBBD3F0));

        JPanel textes = new JPanel();
        textes.setOpaque(false);
        textes.setLayout(new BoxLayout(textes, BoxLayout.Y_AXIS));
        textes.add(titre);
        textes.add(javax.swing.Box.createVerticalStrut(4));
        textes.add(sousTitre);

        lblEtatEntete.setFont(police(Font.BOLD, 15f));
        lblEtatEntete.setForeground(Color.WHITE);
        JPanel indicateur = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        indicateur.setOpaque(false);
        indicateur.add(pastille);
        indicateur.add(lblEtatEntete);

        entete.add(textes, BorderLayout.WEST);
        entete.add(indicateur, BorderLayout.EAST);
        return entete;
    }

    // ---------- Corps : contrôle, statistiques, journal, tableau ----------
    private JComponent construireCorps() {
        JPanel corps = new JPanel(new BorderLayout(0, 14));
        corps.setOpaque(false);
        corps.setBorder(new EmptyBorder(16, 20, 8, 20));

        JPanel haut = new JPanel();
        haut.setOpaque(false);
        haut.setLayout(new BoxLayout(haut, BoxLayout.Y_AXIS));
        haut.add(construireControle());
        haut.add(javax.swing.Box.createVerticalStrut(14));
        haut.add(construireStatistiques());
        corps.add(haut, BorderLayout.NORTH);

        // Le journal a une hauteur fixe ; le tableau reçoit tout l'espace restant
        JPanel bas = new JPanel(new BorderLayout(0, 14));
        bas.setOpaque(false);
        bas.add(construireJournal(), BorderLayout.NORTH);
        bas.add(construireTableau(), BorderLayout.CENTER);
        corps.add(bas, BorderLayout.CENTER);
        return corps;
    }

    // ---------- B. Contrôle du serveur ----------
    private JComponent construireControle() {
        Carte carte = new Carte(new BorderLayout(0, 10));
        carte.add(titreDeCarte("CONTRÔLE DU SERVEUR"), BorderLayout.NORTH);

        JPanel boutons = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        boutons.setOpaque(false);
        boutons.add(btnDemarrer);
        boutons.add(btnArreter);
        boutons.add(btnProf);
        btnProf.setToolTipText("Démarrer l'examen, lire les questions des étudiants et y répondre");

        JLabel intitulePort = new JLabel("Port d'écoute");
        intitulePort.setFont(police(Font.PLAIN, 12f));
        intitulePort.setForeground(TEXTE_DISCRET);
        lblPort.setFont(police(Font.BOLD, 26f));
        lblPort.setForeground(TEXTE);
        lblPort.setText(String.valueOf(port));
        JPanel zonePort = new JPanel();
        zonePort.setOpaque(false);
        zonePort.setLayout(new BoxLayout(zonePort, BoxLayout.Y_AXIS));
        intitulePort.setAlignmentX(Component.RIGHT_ALIGNMENT);
        lblPort.setAlignmentX(Component.RIGHT_ALIGNMENT);
        zonePort.add(intitulePort);
        zonePort.add(lblPort);

        JPanel ligne = new JPanel(new BorderLayout());
        ligne.setOpaque(false);
        ligne.add(boutons, BorderLayout.WEST);
        ligne.add(zonePort, BorderLayout.EAST);
        carte.add(ligne, BorderLayout.CENTER);

        btnDemarrer.setToolTipText("Ouvre le port et accepte les connexions des postes d'examen");
        btnArreter.setToolTipText("Déconnecte les clients et ferme le port");
        return carte;
    }

    // ---------- C. Statistiques ----------
    private JComponent construireStatistiques() {
        JPanel ligne = new JPanel(new GridLayout(1, 3, 14, 0));
        ligne.setOpaque(false);
        ligne.add(carteStatistique("ÉTAT DU SERVEUR", valEtat));
        ligne.add(carteStatistique("CLIENTS CONNECTÉS", valClients));
        ligne.add(carteStatistique("PRÉSENCES ENREGISTRÉES", valPresences));
        return ligne;
    }

    private JComponent carteStatistique(String titre, JLabel valeur) {
        Carte carte = new Carte(new BorderLayout(0, 6));
        carte.add(titreDeCarte(titre), BorderLayout.NORTH);
        valeur.setFont(police(Font.BOLD, 30f));
        valeur.setForeground(TEXTE);
        carte.add(valeur, BorderLayout.CENTER);
        return carte;
    }

    // ---------- D. Journal des événements ----------
    private JComponent construireJournal() {
        Carte carte = new Carte(new BorderLayout(0, 10));

        JLabel titre = new JLabel("Journal des événements");
        titre.setFont(police(Font.BOLD, 15f));
        titre.setForeground(TEXTE);
        JPanel entete = new JPanel(new BorderLayout());
        entete.setOpaque(false);
        entete.add(titre, BorderLayout.WEST);
        entete.add(btnEffacer, BorderLayout.EAST);
        carte.add(entete, BorderLayout.NORTH);

        journal.setEditable(false);
        journal.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        journal.setBackground(Color.WHITE);
        journal.setBorder(new EmptyBorder(6, 8, 6, 8));
        // Défilement automatique vers la dernière ligne ajoutée
        ((DefaultCaret) journal.getCaret()).setUpdatePolicy(DefaultCaret.ALWAYS_UPDATE);

        StyledDocument doc = journal.getStyledDocument();
        Style heure = journal.addStyle("heure", null);
        StyleConstants.setForeground(heure, TEXTE_DISCRET);
        for (Type t : Type.values()) {
            Style type = journal.addStyle("type_" + t.name(), null);
            StyleConstants.setForeground(type, t.couleur);
            StyleConstants.setBold(type, true);
            Style message = journal.addStyle("msg_" + t.name(), null);
            StyleConstants.setForeground(message, t == Type.ERREUR ? ROUGE : TEXTE);
        }
        doc.getLength();   // le document existe déjà : rien d'autre à initialiser

        JScrollPane defilement = new JScrollPane(journal);
        defilement.setBorder(BorderFactory.createLineBorder(BORDURE));
        defilement.setPreferredSize(new Dimension(100, 112));
        carte.add(defilement, BorderLayout.CENTER);
        return carte;
    }

    // ---------- E. Présences récentes ----------
    private JComponent construireTableau() {
        Carte carte = new Carte(new BorderLayout(0, 10));

        lblTitreTable.setFont(police(Font.BOLD, 15f));
        lblTitreTable.setForeground(TEXTE);
        JPanel enteteTable = new JPanel(new BorderLayout());
        enteteTable.setOpaque(false);
        enteteTable.add(lblTitreTable, BorderLayout.WEST);
        enteteTable.add(btnAdmin, BorderLayout.EAST);
        btnAdmin.setToolTipText("Consulter, rechercher, filtrer et exporter toutes les présences");
        carte.add(enteteTable, BorderLayout.NORTH);

        tableau.setRowHeight(28);
        tableau.setShowGrid(false);
        tableau.setIntercellSpacing(new Dimension(0, 0));
        tableau.setFillsViewportHeight(true);
        tableau.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tableau.setFont(police(Font.PLAIN, 13f));
        tableau.setDefaultRenderer(Object.class, new RenduCellule());

        JTableHeader entete = tableau.getTableHeader();
        entete.setReorderingAllowed(false);
        entete.setPreferredSize(new Dimension(0, 34));
        entete.setDefaultRenderer(new RenduEntete());

        int[] largeurs = {110, 230, 170, 160, 100};
        for (int i = 0; i < largeurs.length; i++) {
            tableau.getColumnModel().getColumn(i).setPreferredWidth(largeurs[i]);
        }

        defilementTableau = new JScrollPane(tableau);
        defilementTableau.setBorder(BorderFactory.createLineBorder(BORDURE));
        defilementTableau.getViewport().setBackground(Color.WHITE);
        carte.add(defilementTableau, BorderLayout.CENTER);
        return carte;
    }

    private JComponent construireBarreStatut() {
        lblStatut.setFont(police(Font.PLAIN, 12f));
        lblStatut.setForeground(TEXTE_DISCRET);
        lblStatut.setBorder(new EmptyBorder(6, 22, 8, 22));
        return lblStatut;
    }

    private JLabel titreDeCarte(String texte) {
        JLabel titre = new JLabel(texte);
        titre.setFont(police(Font.BOLD, 11f));
        titre.setForeground(TEXTE_DISCRET);
        return titre;
    }

    // =====================================================================
    // Actions des boutons et fermeture
    // =====================================================================

    private void configurerActions() {
        btnDemarrer.addActionListener(e -> demarrerServeur());
        btnArreter.addActionListener(e -> arreterServeur(false));
        btnAdmin.addActionListener(e -> ouvrirAdmin());
        btnProf.addActionListener(e -> ouvrirProfesseur());
        btnEffacer.addActionListener(e -> {
            // N'efface QUE l'affichage : la base n'est pas touchée
            fileJournal.clear();
            journal.setText("");
            afficherStatut("Journal effacé (les données de la base ne sont pas modifiées).");
        });
    }

    private void configurerFermeture() {
        // On ne ferme pas tout de suite : il faut d'abord arrêter le serveur
        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                demanderFermeture();
            }
        });
    }

    /** Clic sur « Démarrer » : demarrer() est exécuté dans un thread d'arrière-plan. */
    private void demarrerServeur() {
        if (etat != Etat.ARRETE) {
            return;   // évite les appels répétés
        }
        erreurDemarrage = null;
        appliquerEtat(Etat.DEMARRAGE);

        new SwingWorker<Boolean, Void>() {
            @Override
            protected Boolean doInBackground() {
                return serveur.demarrer();      // thread d'arrière-plan (pas l'EDT)
            }

            @Override
            protected void done() {              // de nouveau dans l'EDT
                boolean reussi;
                try {
                    reussi = get();
                } catch (InterruptedException | ExecutionException e) {
                    reussi = false;
                    erreurDemarrage = "Erreur inattendue au démarrage : " + e.getMessage();
                }
                if (reussi) {
                    appliquerEtat(Etat.EN_MARCHE);
                } else {
                    appliquerEtat(Etat.ARRETE);
                    afficherErreurDemarrage();
                }
                if (fermetureDemandee) {
                    finirFermeture();
                }
            }
        }.execute();
    }

    /**
     * Arrêt du serveur dans un thread d'arrière-plan.
     * @param puisQuitter true si l'arrêt fait partie de la fermeture de la fenêtre
     */
    private void arreterServeur(boolean puisQuitter) {
        if (etat != Etat.EN_MARCHE) {
            return;   // évite les appels répétés
        }
        appliquerEtat(Etat.ARRET);

        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                serveur.arreter();               // peut durer un peu : jamais dans l'EDT
                return null;
            }

            @Override
            protected void done() {
                appliquerEtat(serveur.isRunning() ? Etat.EN_MARCHE : Etat.ARRETE);
                if (puisQuitter || fermetureDemandee) {
                    quitter();
                }
            }
        }.execute();
    }

    /** Clic sur la croix de la fenêtre. */
    private void demanderFermeture() {
        fermetureDemandee = true;
        afficherStatut("Fermeture en cours...");
        switch (etat) {
            case ARRETE:
                quitter();
                break;
            case EN_MARCHE:
                arreterServeur(true);   // arrêt propre PUIS fermeture
                break;
            default:
                // DEMARRAGE ou ARRET en cours : la fin de l'opération en cours terminera la fermeture
                break;
        }
    }

    // Appelée à la fin d'un démarrage lorsque la fermeture avait été demandée entre-temps
    private void finirFermeture() {
        if (etat == Etat.EN_MARCHE) {
            arreterServeur(true);
        } else {
            quitter();
        }
    }

    /**
     * Ferme la fenêtre puis le programme. Appelée UNIQUEMENT quand le serveur est arrêté :
     * System.exit() n'est donc jamais exécuté avant la fin de l'arrêt du serveur.
     */
    /**
     * Ouvre le tableau de bord administrateur (une seule fenêtre à la fois). Il reçoit le MÊME
     * PresenceFileManager que le serveur : mêmes données, même verrou. Le fermer n'arrête pas le serveur.
     */
    private void ouvrirAdmin() {
        if (admin != null && admin.isDisplayable()) {
            admin.setState(JFrame.NORMAL);
            admin.toFront();
            return;
        }
        admin = new AdminDashboard(gestionnaire, cheminFichier);
        admin.setLocation(getX() + 40, getY() + 40);
        admin.setVisible(true);
        afficherStatut("Tableau de bord administrateur ouvert.");
    }

    /** Affiche l'espace professeur (examen, questions des étudiants). Le fermer n'arrête rien. */
    private void ouvrirProfesseur() {
        btnProf.setText("Espace professeur (examen)");
        professeur.setLocation(getX() + 60, getY() + 40);
        professeur.setVisible(true);
        professeur.setState(JFrame.NORMAL);
        professeur.toFront();
    }

    private void quitter() {
        if (admin != null) {
            admin.dispose();
        }
        professeur.dispose();
        dispose();
        System.exit(0);
    }

    private void afficherErreurDemarrage() {
        String message = erreurDemarrage != null ? erreurDemarrage : "Le serveur n'a pas pu démarrer.";
        if (message.contains("déjà utilisé")) {
            message += "\n\nVérifiez qu'aucun autre serveur n'est lancé (console ou autre tableau de bord),"
                    + "\npuis cliquez à nouveau sur « Démarrer le serveur ».";
        }
        JOptionPane.showMessageDialog(this, message, "Impossible de démarrer le serveur",
                JOptionPane.ERROR_MESSAGE);
    }

    // =====================================================================
    // Mise à jour de l'interface (TOUJOURS dans l'EDT)
    // =====================================================================

    /** Applique un état : boutons, indicateur, statistiques. Peut être appelée plusieurs fois. */
    private void appliquerEtat(Etat nouvelEtat) {
        etat = nouvelEtat;
        Color couleur;
        String entete;
        String valeur;
        switch (nouvelEtat) {
            case EN_MARCHE:
                couleur = VERT; entete = "Serveur démarré"; valeur = "Démarré";
                break;
            case DEMARRAGE:
                couleur = ORANGE; entete = "Démarrage en cours..."; valeur = "Démarrage...";
                break;
            case ARRET:
                couleur = ORANGE; entete = "Arrêt en cours..."; valeur = "Arrêt...";
                break;
            default:
                couleur = ROUGE; entete = "Serveur arrêté"; valeur = "Arrêté";
                break;
        }
        pastille.setCouleur(couleur);
        lblEtatEntete.setText(entete);
        valEtat.setText(valeur);
        valEtat.setForeground(couleur);

        // Démarrer n'est possible que serveur arrêté ; Arrêter que serveur en marche
        btnDemarrer.setEnabled(nouvelEtat == Etat.ARRETE);
        btnArreter.setEnabled(nouvelEtat == Etat.EN_MARCHE);

        lblPort.setText(String.valueOf(serveur.getPort()));
        rafraichirClients();
        afficherStatut(entete + ".");
    }

    /** Nombre de clients : valeur RÉELLE lue sur le serveur (0 si le serveur est arrêté). */
    private void rafraichirClients() {
        int nombre = serveur.isRunning() ? serveur.getNombreClients() : 0;
        valClients.setText(String.valueOf(nombre));
    }

    private void afficherStatut(String texte) {
        lblStatut.setText(texte);
    }

    /**
     * Ajoute un événement au journal. Peut être appelée depuis N'IMPORTE QUEL thread : l'heure est
     * relevée tout de suite (heure réelle de l'événement), l'affichage est fait plus tard par l'EDT.
     */
    private void enfiler(Type type, String message) {
        fileJournal.add(new Entree(LocalTime.now(), type, message));
        SwingUtilities.invokeLater(this::activerMinuteurJournal);
    }

    private void activerMinuteurJournal() {
        if (!minuteurJournal.isRunning()) {
            minuteurJournal.start();
        }
    }

    /** Exécutée dans l'EDT par le minuteur : insère au plus LIGNES_PAR_LOT lignes colorées. */
    private void viderJournal() {
        if (fileJournal.isEmpty()) {
            minuteurJournal.stop();
            return;
        }
        StyledDocument doc = journal.getStyledDocument();
        try {
            Entree entree;
            int nombre = 0;
            while (nombre < LIGNES_PAR_LOT && (entree = fileJournal.poll()) != null) {
                doc.insertString(doc.getLength(), entree.heure.format(FORMAT_HEURE) + "  ",
                        journal.getStyle("heure"));
                doc.insertString(doc.getLength(), String.format("%-8s", entree.type.libelle) + "  ",
                        journal.getStyle("type_" + entree.type.name()));
                doc.insertString(doc.getLength(), entree.message + "\n",
                        journal.getStyle("msg_" + entree.type.name()));
                nombre++;
            }
            // On supprime les lignes les plus anciennes au-delà de la limite
            Element racine = doc.getDefaultRootElement();
            while (racine.getElementCount() > MAX_LIGNES_JOURNAL) {
                doc.remove(0, racine.getElement(0).getEndOffset());
            }
        } catch (BadLocationException e) {
            // ne peut pas arriver : les positions viennent du document lui-même
        }
        journal.setCaretPosition(doc.getLength());   // défilement vers la dernière ligne, une fois par lot
        if (fileJournal.isEmpty()) {
            minuteurJournal.stop();
        }
    }

    /** Demande un rechargement du tableau, regroupé avec les demandes proches (voir le minuteur). */
    private void planifierRechargement() {
        if (!minuteurRechargement.isRunning()) {
            minuteurRechargement.start();
        }
    }

    // ---------- Lecture du fichier en arrière-plan ----------

    /**
     * Relit presences.txt (PresenceFileManager.lireTout) dans un SwingWorker, puis met à jour
     * le tableau et le total dans l'EDT. Si une lecture est déjà en cours, on en redemande
     * UNE seule à la fin : même avec beaucoup de présences par seconde, il n'y a jamais plus
     * d'une lecture en cours et d'une en attente.
     */
    private void recharger() {
        if (rechargementEnCours) {
            rechargementDemande = true;
            return;
        }
        rechargementEnCours = true;

        new SwingWorker<List<Presence>, Void>() {
            @Override
            protected List<Presence> doInBackground() throws Exception {
                return gestionnaire.lireTout();       // entrée/sortie fichier : hors EDT
            }

            @Override
            protected void done() {
                rechargementEnCours = false;
                try {
                    afficherPresences(get());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    enfiler(Type.ERREUR, "Lecture du fichier des présences impossible : " + cause.getMessage());
                }
                if (rechargementDemande) {
                    rechargementDemande = false;
                    recharger();
                }
            }
        }.execute();
    }

    /** Remplit le tableau : les DERNIÈRES présences en premier. */
    private void afficherPresences(List<Presence> presences) {
        int total = presences.size();
        int premiere = Math.max(0, total - MAX_LIGNES_TABLEAU);

        modeleTable.setRowCount(0);
        for (int i = total - 1; i >= premiere; i--) {     // ordre inverse : la plus récente en haut
            Presence p = presences.get(i);
            modeleTable.addRow(new Object[] {
                p.getMatricule(), p.getNom(), p.getModule(), p.getDateHeure(), p.getStatut()});
        }
        valPresences.setText(String.valueOf(total));

        if (total == 0) {
            lblTitreTable.setText("Présences récentes - aucune présence enregistrée");
        } else if (total > MAX_LIGNES_TABLEAU) {
            lblTitreTable.setText("Présences récentes - les " + MAX_LIGNES_TABLEAU
                    + " dernières sur " + total);
        } else {
            lblTitreTable.setText("Présences récentes - " + total + " au total, la plus récente en haut");
        }
        defilementTableau.getVerticalScrollBar().setValue(0);
    }

    // =====================================================================
    // Écouteur du serveur : appelé depuis les THREADS RÉSEAU
    // =====================================================================

    /**
     * Reçoit les événements du serveur. Ces méthodes s'exécutent dans les threads du serveur :
     * elles ne modifient AUCUN composant, elles planifient la mise à jour dans l'EDT avec
     * SwingUtilities.invokeLater(). L'heure de l'événement est relevée tout de suite.
     */
    private class EcouteurSwing implements ServerListener {

        @Override
        public void serveurDemarre(int portReel) {
            enfiler(Type.SERVEUR, "Serveur démarré, en écoute sur le port " + portReel);
            SwingUtilities.invokeLater(() -> {
                appliquerEtat(Etat.EN_MARCHE);
                recharger();
            });
        }

        @Override
        public void serveurArrete() {
            enfiler(Type.SERVEUR, "Serveur arrêté, port libéré");
            SwingUtilities.invokeLater(() -> appliquerEtat(Etat.ARRETE));
        }

        @Override
        public void clientConnecte(int numero, String adresse) {
            enfiler(Type.CLIENT, "Client n°" + numero + " connecté (" + adresse + ")");
            SwingUtilities.invokeLater(() -> rafraichirClients());
        }

        @Override
        public void clientDeconnecte(int numero, String adresse, String motif) {
            enfiler(Type.CLIENT, "Client n°" + numero + " (" + adresse + ") : " + motif);
            SwingUtilities.invokeLater(() -> rafraichirClients());
        }

        @Override
        public void presenceEnregistree(int numero, String adresse, Presence presence) {
            enfiler(Type.PRESENCE, "Présence enregistrée (client n°" + numero + ") : "
                    + presence.getMatricule() + " - " + presence.getNom()
                    + " - " + presence.getModule() + " - " + presence.getStatut());
            // le tableau et le total seront relus depuis le fichier (regroupés par le minuteur)
            SwingUtilities.invokeLater(() -> {
                planifierRechargement();
                if (admin != null) {
                    admin.demanderActualisation();   // la fenêtre administrateur se met à jour toute seule
                }
            });
        }

        @Override
        public void questionRecue(int numero, String adresse, String etudiant, String question) {
            enfiler(Type.CLIENT, "Question de " + etudiant + " (poste n°" + numero + ") : " + question);
            SwingUtilities.invokeLater(() -> {
                professeur.ajouterQuestion(numero, etudiant, question);
                if (!professeur.isVisible()) {
                    btnProf.setText("Espace professeur : nouvelle question !");
                }
            });
        }

        @Override
        public void sessionChangee() {
            enfiler(Type.SERVEUR, "Nouvelle session : les présences précédentes sont archivées");
            SwingUtilities.invokeLater(() -> {
                planifierRechargement();
                if (admin != null) {
                    admin.demanderActualisation();
                }
            });
        }

        @Override
        public void examenDemarre(int dureeSecondes) {
            enfiler(Type.SERVEUR, "Examen démarré : " + (dureeSecondes / 60) + " minute(s)");
        }

        @Override
        public void examenTermine() {
            enfiler(Type.SERVEUR, "Examen terminé");
        }

        @Override
        public void erreur(String message) {
            enfiler(Type.ERREUR, message);
            SwingUtilities.invokeLater(() -> {
                if (etat == Etat.DEMARRAGE) {
                    erreurDemarrage = message;   // affichée dans une boîte de dialogue à la fin du démarrage
                }
            });
        }
    }

    // =====================================================================
    // Composants graphiques personnalisés (dessin uniquement)
    // =====================================================================

    /** Un événement en attente d'affichage dans le journal (immuable). */
    private static final class Entree {
        final LocalTime heure;
        final Type type;
        final String message;

        Entree(LocalTime heure, Type type, String message) {
            this.heure = heure;
            this.type = type;
            this.message = message;
        }
    }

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
            g2.fillRoundRect(1, 2, getWidth() - 2, getHeight() - 2, 16, 16);   // ombre légère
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

    /** Pastille ronde de couleur : indicateur visuel de l'état du serveur. */
    private static class Pastille extends JComponent {
        private static final long serialVersionUID = 1L;

        private Color couleur = ROUGE;

        Pastille() {
            setPreferredSize(new Dimension(22, 22));
        }

        void setCouleur(Color nouvelle) {
            couleur = nouvelle;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int d = Math.min(getWidth(), getHeight());
            g2.setColor(new Color(255, 255, 255, 70));       // halo
            g2.fillOval(0, 0, d - 1, d - 1);
            g2.setColor(Color.WHITE);
            g2.fillOval(4, 4, d - 9, d - 9);
            g2.setColor(couleur);
            g2.fillOval(6, 6, d - 13, d - 13);
            g2.dispose();
        }
    }

    /** Rendu des cellules du tableau : lignes alternées, statut coloré. */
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
            if (colonne == COL_STATUT) {
                setFont(getFont().deriveFont(Font.BOLD));
                if (!selectionnee) {
                    setForeground(Presence.STATUT_PRESENT.equals(valeur) ? VERT : ORANGE);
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
    // Police et point d'entrée graphique
    // =====================================================================

    private static Font police(int style, float taille) {
        return POLICE_BASE.deriveFont(style, taille);
    }

    // Segoe UI si elle existe (Windows), sinon une police générique : rendu correct partout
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

    /** Point d'entrée graphique, indépendant du mode console (ServeurExamen.main). */
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                // Nimbus : look moderne, fourni avec le JDK (aucune bibliothèque externe)
                for (UIManager.LookAndFeelInfo info : UIManager.getInstalledLookAndFeels()) {
                    if ("Nimbus".equals(info.getName())) {
                        UIManager.setLookAndFeel(info.getClassName());
                        break;
                    }
                }
            } catch (Exception e) {
                // on garde le look par défaut : sans conséquence
            }
            try {
                // Ouvre la base, puis demande le mot de passe du professeur (créé au premier lancement)
                PresenceFileManager acces = new PresenceFileManager(ServeurExamen.FICHIER);
                if (!ConnexionProfesseur.demander(acces.getBase())) {
                    System.exit(0);
                    return;
                }
            } catch (IllegalStateException e) {
                JOptionPane.showMessageDialog(null, e.getMessage(), "Base de données", JOptionPane.ERROR_MESSAGE);
                System.exit(1);
                return;
            }
            new ServerDashboard().setVisible(true);
        });
    }
}