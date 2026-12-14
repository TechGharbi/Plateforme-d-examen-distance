package ui.client;

import static ui.client.Composants.Anneau;
import static ui.client.Composants.Avatar;
import static ui.client.Composants.BLEU;
import static ui.client.Composants.BORDURE;
import static ui.client.Composants.Barre;
import static ui.client.Composants.Bouton;
import static ui.client.Composants.Carte;
import static ui.client.Composants.DISCRET;
import static ui.client.Composants.FOND;
import static ui.client.Composants.GRIS;
import static ui.client.Composants.Icone;
import static ui.client.Composants.ItemMenu;
import static ui.client.Composants.MARINE;
import static ui.client.Composants.Numero;
import static ui.client.Composants.ORANGE;
import static ui.client.Composants.OptionReponse;
import static ui.client.Composants.Pastille;
import static ui.client.Composants.Pilule;
import static ui.client.Composants.ROUGE;
import static ui.client.Composants.TEXTE;
import static ui.client.Composants.VERT;
import static ui.client.Composants.VIOLET;
import static ui.client.Composants.etiquette;
import static ui.client.Composants.police;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.WindowConstants;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultCaret;
import javax.swing.text.Element;
import javax.swing.text.Style;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;

import client.ClientSession;
import client.ClientSession.QuestionExamen;
import client.ClientSession.ResultatExamen;
import common.Protocole;
import model.Presence;

/**
 * Espace étudiant : connexion (matricule + code d'accès), tableau de bord, examen à questions
 * avec compte à rebours, échanges avec le professeur, résultats et profil.
 *
 * Aucun code réseau ici : tout passe par ClientSession.
 * THREADS : les composants ne sont modifiés que dans l'EDT ; les appels réseau bloquants
 * tournent dans des SwingWorker ou dans le thread unique « envois » (sauvegarde des réponses,
 * dans l'ordre) ; les messages du serveur passent par SwingUtilities.invokeLater().
 * Le compte à rebours utilise System.nanoTime() : le serveur envoie les secondes restantes.
 */
public final class StudentDashboard extends JFrame {

    private static final long serialVersionUID = 1L;

    private static final DateTimeFormatter FORMAT_HEURE = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter FORMAT_DATE = DateTimeFormatter.ofPattern("EEE dd/MM/yyyy HH:mm", Locale.FRANCE);
    private static final Pattern MATRICULE_VALIDE = Pattern.compile("[A-Za-z0-9._-]{3,20}");
    private static final String ECRAN_CONNEXION = "connexion";
    private static final String ECRAN_APPLICATION = "application";

    private enum Page { DASHBOARD, EXAMEN, RESULTATS, PROFIL }

    private enum EtatExamen { AUCUN, ATTENTE, EN_COURS, TERMINE }

    // =====================================================================
    // État (EDT uniquement, sauf « envois »)
    // =====================================================================

    private transient ClientSession session;
    private int generation = 0;
    private boolean occupe = false;
    private String matricule = "";
    private String prenom = "";
    private String nom = "";

    private EtatExamen etatExamen = EtatExamen.AUCUN;
    private String titreExamen = "";
    private int dureeInfoMin = 0;
    private int nbQuestionsInfo = 0;
    private long finNano = 0;
    private int totalSecondes = 1;

    private List<QuestionExamen> questions = new ArrayList<>();
    private int[] reponses = new int[0];
    private boolean envoye = false;
    private int courante = 0;

    private List<ResultatExamen> resultats = new ArrayList<>();
    private final Deque<String> actualites = new ArrayDeque<>();
    private final ExecutorService envois = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "StudentDashboard-envois");
        t.setDaemon(true);
        return t;
    });

    // =====================================================================
    // Composants
    // =====================================================================

    private final CardLayout ecrans = new CardLayout();
    private final JPanel racine = new JPanel(ecrans);
    private final CardLayout pages = new CardLayout();
    private final JPanel zonePages = new JPanel(pages);
    private final ItemMenu[] menu = new ItemMenu[Page.values().length];

    // connexion
    private final JTextField champHote = champ("localhost");
    private final JTextField champPort = champ(String.valueOf(Protocole.PORT));
    private final JTextField champMatricule = champ("");
    private final JPasswordField champCode = new JPasswordField();
    private final JLabel lblErreur = new JLabel(" ");
    private final Bouton btnConnexion = new Bouton("Se connecter et signaler ma présence", BLEU, false);

    // en-tête
    private final JLabel lblBonjour = etiquette("Bonjour !", Font.BOLD, 26f, TEXTE);
    private final JLabel lblDate = etiquette(" ", Font.BOLD, 13f, TEXTE);
    private final Avatar avatar = new Avatar();

    // tableau de bord
    private final JLabel statExamenValeur = etiquette("-", Font.BOLD, 18f, TEXTE);
    private final JLabel statExamenSous = etiquette(" ", Font.PLAIN, 12f, DISCRET);
    private final JLabel statTermineValeur = etiquette("0", Font.BOLD, 26f, TEXTE);
    private final JLabel statTermineSous = etiquette(" ", Font.PLAIN, 12f, DISCRET);
    private final JLabel statMoyenneValeur = etiquette("-", Font.BOLD, 26f, TEXTE);
    private final JLabel statMoyenneSous = etiquette(" ", Font.PLAIN, 12f, DISCRET);
    private final JLabel statTempsValeur = etiquette("-", Font.BOLD, 26f, TEXTE);
    private final JLabel statTempsSous = etiquette(" ", Font.PLAIN, 12f, DISCRET);
    private final JPanel listeExamens = new JPanel();
    private final Anneau anneau = new Anneau();
    private final JLabel lblReussis = etiquette("Examens réussis : 0", Font.PLAIN, 14f, TEXTE);
    private final JLabel lblEchoues = etiquette("Examens échoués : 0", Font.PLAIN, 14f, TEXTE);
    private final JLabel lblTotal = etiquette("Total : 0", Font.BOLD, 14f, TEXTE);
    private final JPanel listeActualites = new JPanel();

    // examen
    private final JLabel lblTemps = new JLabel("--:--:--", SwingConstants.CENTER);
    private final JLabel lblTitreExamen = etiquette(" ", Font.BOLD, 16f, TEXTE);
    private final Barre barre = new Barre();
    private final Pilule pilEtat = new Pilule("En attente du début de l'examen...", new Color(0xE9EDF3), TEXTE);
    private final CardLayout cartesQuestion = new CardLayout();
    private final JPanel zoneQuestion = new JPanel(cartesQuestion);
    private final JLabel lblVide = new JLabel(" ", SwingConstants.CENTER);
    private final JLabel lblNumeroQuestion = etiquette(" ", Font.BOLD, 15f, DISCRET);
    private final JLabel lblPoints = etiquette(" ", Font.BOLD, 13f, VIOLET);
    private final JTextArea txtEnonce = new JTextArea();
    private final OptionReponse[] options = {
        new OptionReponse("A"), new OptionReponse("B"), new OptionReponse("C"), new OptionReponse("D")};
    private final JPanel navigateur = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
    private final List<Numero> numeros = new ArrayList<>();
    private final Bouton btnPrecedent = new Bouton("Précédent", BLEU, true);
    private final Bouton btnSuivant = new Bouton("Suivant", BLEU, true);
    private final Bouton btnEnvoyer = new Bouton("Terminer et envoyer", VERT, false);
    private final JLabel lblSauvegarde = etiquette(" ", Font.PLAIN, 12f, DISCRET);
    private final JTextPane echanges = new JTextPane();
    private final JTextField champQuestion = champ("");
    private final Bouton btnQuestion = new Bouton("Poser une question", BLEU, false);

    // résultats
    private final DefaultTableModel modeleResultats = new DefaultTableModel(
            new String[] {"Examen", "Date", "Points", "Note /20", "Durée"}, 0) {
        private static final long serialVersionUID = 1L;

        @Override
        public boolean isCellEditable(int l, int c) {
            return false;
        }
    };
    private final JTable tableResultats = new JTable(modeleResultats);
    private final JLabel lblAucunResultat = etiquette("Aucun résultat pour le moment : vos notes apparaîtront ici après un examen.",
            Font.PLAIN, 14f, DISCRET);

    // profil
    private final JLabel pfMatricule = etiquette(" ", Font.BOLD, 15f, TEXTE);
    private final JLabel pfNom = etiquette(" ", Font.BOLD, 15f, TEXTE);
    private final JLabel pfPrenom = etiquette(" ", Font.BOLD, 15f, TEXTE);
    private final JLabel pfServeur = etiquette(" ", Font.BOLD, 15f, TEXTE);
    private final JLabel pfDepuis = etiquette(" ", Font.BOLD, 15f, TEXTE);

    private final Timer chrono = new Timer(250, e -> majChrono());
    private final Timer horloge = new Timer(1000, e -> lblDate.setText(LocalDateTime.now().format(FORMAT_DATE)));

    // =====================================================================
    // Construction
    // =====================================================================

    /** À appeler dans l'EDT. */
    public StudentDashboard() {
        super("Plateforme d'examen à distance - Étudiant");
        racine.setBackground(FOND);
        racine.add(construireEcranConnexion(), ECRAN_CONNEXION);
        racine.add(construireApplication(), ECRAN_APPLICATION);
        setContentPane(racine);

        champCode.setFont(police(Font.PLAIN, 14f));
        champCode.setBorder(champ("").getBorder());
        configurerActions();
        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                quitter(true);
            }
        });
        horloge.start();
        lblDate.setText(LocalDateTime.now().format(FORMAT_DATE));
        setSize(1200, 780);
        setMinimumSize(new Dimension(1020, 700));
        setLocationRelativeTo(null);
        ecrans.show(racine, ECRAN_CONNEXION);
        majTout();
    }

    // ---------- Écran de connexion ----------
    private JComponent construireEcranConnexion() {
        JPanel page = new JPanel(new BorderLayout());
        page.setBackground(FOND);
        JPanel entete = new JPanel(new BorderLayout());
        entete.setBackground(Color.WHITE);
        entete.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, BORDURE), new EmptyBorder(16, 24, 14, 24)));
        JPanel textes = new JPanel();
        textes.setOpaque(false);
        textes.setLayout(new BoxLayout(textes, BoxLayout.Y_AXIS));
        textes.add(etiquette("Plateforme d'examen à distance", Font.BOLD, 22f, TEXTE));
        textes.add(etiquette("Espace étudiant", Font.PLAIN, 13f, DISCRET));
        entete.add(textes, BorderLayout.WEST);
        page.add(entete, BorderLayout.NORTH);

        JPanel centre = new JPanel(new GridBagLayout());
        centre.setOpaque(false);
        Carte carte = new Carte(new GridBagLayout());
        carte.setBorder(new EmptyBorder(28, 32, 28, 32));
        carte.setPreferredSize(new Dimension(520, 520));

        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL;
        c.anchor = GridBagConstraints.WEST;
        c.gridx = 0; c.gridy = 0; c.gridwidth = 2; c.weightx = 1; c.insets = new Insets(0, 0, 2, 0);
        carte.add(etiquette("Connexion à l'examen", Font.BOLD, 22f, TEXTE), c);
        c.gridy = 1; c.insets = new Insets(0, 0, 18, 0);
        carte.add(etiquette("Utilisez le matricule et le code d'accès donnés par votre professeur.", Font.PLAIN, 13f, DISCRET), c);

        ajouterChamp(carte, 2, "Adresse du serveur", champHote, 0, 0.62);
        ajouterChamp(carte, 2, "Port", champPort, 1, 0.38);
        ajouterChampLarge(carte, 4, "Matricule", champMatricule);
        ajouterChampLarge(carte, 6, "Code d'accès", champCode);

        lblErreur.setFont(police(Font.PLAIN, 12f));
        lblErreur.setForeground(ROUGE);
        c.gridx = 0; c.gridy = 8; c.gridwidth = 2; c.insets = new Insets(4, 0, 8, 0);
        carte.add(lblErreur, c);
        btnConnexion.setPreferredSize(new Dimension(100, 46));
        c.gridy = 9; c.insets = new Insets(0, 0, 0, 0);
        carte.add(btnConnexion, c);
        centre.add(carte);
        page.add(centre, BorderLayout.CENTER);
        return page;
    }

    private void ajouterChamp(JPanel p, int ligne, String titre, JComponent champ, int colonne, double poids) {
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL;
        c.anchor = GridBagConstraints.WEST;
        c.gridx = colonne; c.weightx = poids;
        c.insets = new Insets(0, colonne == 0 ? 0 : 10, 3, 0);
        c.gridy = ligne;
        p.add(etiquette(titre, Font.BOLD, 12f, TEXTE), c);
        c.gridy = ligne + 1; c.insets = new Insets(0, colonne == 0 ? 0 : 10, 14, 0);
        p.add(champ, c);
    }

    private void ajouterChampLarge(JPanel p, int ligne, String titre, JComponent champ) {
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL;
        c.anchor = GridBagConstraints.WEST;
        c.gridx = 0; c.gridwidth = 2; c.weightx = 1;
        c.gridy = ligne; c.insets = new Insets(0, 0, 3, 0);
        p.add(etiquette(titre, Font.BOLD, 12f, TEXTE), c);
        c.gridy = ligne + 1; c.insets = new Insets(0, 0, 14, 0);
        p.add(champ, c);
    }

    // ---------- Application : menu latéral + pages ----------
    private JComponent construireApplication() {
        JPanel app = new JPanel(new BorderLayout());
        app.setBackground(FOND);
        app.add(construireMenu(), BorderLayout.WEST);

        JPanel droite = new JPanel(new BorderLayout());
        droite.setOpaque(false);
        droite.add(construireBandeau(), BorderLayout.NORTH);
        zonePages.setOpaque(false);
        zonePages.add(construireDashboard(), Page.DASHBOARD.name());
        zonePages.add(construirePageExamen(), Page.EXAMEN.name());
        zonePages.add(construirePageResultats(), Page.RESULTATS.name());
        zonePages.add(construirePageProfil(), Page.PROFIL.name());
        droite.add(zonePages, BorderLayout.CENTER);
        app.add(droite, BorderLayout.CENTER);
        return app;
    }

    private JComponent construireMenu() {
        JPanel m = new JPanel() {
            private static final long serialVersionUID = 1L;

            @Override
            protected void paintComponent(Graphics g) {
                g.setColor(MARINE);
                g.fillRect(0, 0, getWidth(), getHeight());
            }
        };
        m.setLayout(new BoxLayout(m, BoxLayout.Y_AXIS));
        m.setBorder(new EmptyBorder(24, 14, 20, 14));
        m.setPreferredSize(new Dimension(236, 100));

        JComponent logo = new JComponent() {
            private static final long serialVersionUID = 1L;

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = Composants.lisse(g);
                Composants.dessiner(g2, Icone.CHAPEAU, (getWidth() - 56) / 2f, 0, 56, new Color(0xBFD6FF));
                g2.dispose();
            }
        };
        logo.setPreferredSize(new Dimension(200, 60));
        logo.setMaximumSize(new Dimension(Integer.MAX_VALUE, 60));
        m.add(logo);
        m.add(centre(etiquette("Plateforme", Font.BOLD, 17f, Color.WHITE)));
        m.add(centre(etiquette("d'Examen à Distance", Font.BOLD, 17f, Color.WHITE)));
        m.add(Box.createVerticalStrut(22));
        m.add(separateur());
        m.add(Box.createVerticalStrut(16));

        String[] titres = {"Tableau de bord", "Mes Examens", "Mes Résultats", "Mon Profil"};
        Icone[] icones = {Icone.ACCUEIL, Icone.EXAMENS, Icone.RESULTATS, Icone.PROFIL};
        for (Page p : Page.values()) {
            ItemMenu item = new ItemMenu(titres[p.ordinal()], icones[p.ordinal()]);
            menu[p.ordinal()] = item;
            item.addActionListener(e -> montrer(p));
            m.add(item);
            m.add(Box.createVerticalStrut(6));
        }
        m.add(Box.createVerticalStrut(10));
        m.add(separateur());
        m.add(Box.createVerticalStrut(10));
        ItemMenu sortie = new ItemMenu("Déconnexion", Icone.SORTIE);
        sortie.addActionListener(e -> quitter(false));
        m.add(sortie);
        m.add(Box.createVerticalGlue());
        for (Component c : m.getComponents()) {
            ((JComponent) c).setAlignmentX(Component.LEFT_ALIGNMENT);   // sinon BoxLayout décale les éléments
        }
        return m;
    }

    private static JComponent centre(JLabel l) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        p.setOpaque(false);
        p.add(l);
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, 26));
        return p;
    }

    private static JComponent separateur() {
        JPanel s = new JPanel();
        s.setBackground(new Color(0x2A3A62));
        s.setPreferredSize(new Dimension(100, 1));
        s.setMaximumSize(new Dimension(Integer.MAX_VALUE, 1));
        return s;
    }

    private static Icon pastilleRonde(final Color couleur, final int diametre, final int decalageY) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = Composants.lisse(g);
                g2.setColor(couleur);
                g2.fillOval(x, y + decalageY, diametre, diametre);
                g2.dispose();
            }

            @Override
            public int getIconWidth() {
                return diametre;
            }

            @Override
            public int getIconHeight() {
                return diametre + 2 * decalageY;
            }
        };
    }

    private JComponent construireBandeau() {
        JPanel b = new JPanel(new BorderLayout());
        b.setOpaque(false);
        b.setBorder(new EmptyBorder(20, 28, 6, 28));
        JPanel textes = new JPanel();
        textes.setOpaque(false);
        textes.setLayout(new BoxLayout(textes, BoxLayout.Y_AXIS));
        textes.add(lblBonjour);
        textes.add(etiquette("Voici un aperçu de votre activité", Font.PLAIN, 14f, DISCRET));
        b.add(textes, BorderLayout.WEST);

        JPanel d = new JPanel(new FlowLayout(FlowLayout.RIGHT, 16, 6));
        d.setOpaque(false);
        JLabel connecte = etiquette("Connecté", Font.BOLD, 13f, VERT);
        connecte.setIcon(pastilleRonde(VERT, 10, 0));
        connecte.setIconTextGap(8);
        d.add(connecte);
        d.add(lblDate);
        d.add(avatar);
        b.add(d, BorderLayout.EAST);
        return b;
    }

    // ---------- Page : tableau de bord ----------
    private JComponent construireDashboard() {
        JPanel contenu = new PanneauLargeurAjustee();
        contenu.setOpaque(false);
        contenu.setLayout(new BoxLayout(contenu, BoxLayout.Y_AXIS));
        contenu.setBorder(new EmptyBorder(8, 28, 20, 28));

        JPanel stats = new JPanel(new GridLayout(1, 4, 16, 0));
        stats.setOpaque(false);
        stats.add(carteStat(Icone.CALENDRIER, BLEU, new Color(0xEAF1FF), new Color(0xCFDDF7), "Examen", statExamenValeur, statExamenSous));
        stats.add(carteStat(Icone.VALIDE, VERT, new Color(0xE9F7EF), new Color(0xC7E8D4), "Examens terminés", statTermineValeur, statTermineSous));
        stats.add(carteStat(Icone.GRAPHIQUE, VIOLET, new Color(0xF1EBFC), new Color(0xDACBF3), "Votre moyenne", statMoyenneValeur, statMoyenneSous));
        stats.add(carteStat(Icone.HORLOGE, ORANGE, new Color(0xFFF1E6), new Color(0xF7D5B8), "Temps moyen", statTempsValeur, statTempsSous));
        stats.setMaximumSize(new Dimension(Integer.MAX_VALUE, 110));
        contenu.add(stats);
        contenu.add(Box.createVerticalStrut(16));

        JPanel milieu = new JPanel(new GridLayout(1, 2, 16, 0));
        milieu.setOpaque(false);
        milieu.add(construireCarteExamen());
        milieu.add(construireCarteProgression());
        milieu.setMaximumSize(new Dimension(Integer.MAX_VALUE, 270));
        contenu.add(milieu);
        contenu.add(Box.createVerticalStrut(16));

        JPanel bas = new JPanel(new GridLayout(1, 2, 16, 0));
        bas.setOpaque(false);
        bas.add(construireCarteActualites());
        bas.add(construireBanniere());
        bas.setMaximumSize(new Dimension(Integer.MAX_VALUE, 240));
        contenu.add(bas);

        JScrollPane defile = new JScrollPane(contenu);
        defile.setBorder(null);
        defile.setOpaque(false);
        defile.getViewport().setOpaque(false);
        defile.getVerticalScrollBar().setUnitIncrement(16);
        return defile;
    }

    /** Panneau défilant dont la largeur suit celle de la fenêtre (jamais de barre horizontale). */
    private static final class PanneauLargeurAjustee extends JPanel implements javax.swing.Scrollable {
        private static final long serialVersionUID = 1L;

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(java.awt.Rectangle r, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(java.awt.Rectangle r, int orientation, int direction) {
            return 80;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    private JComponent carteStat(Icone icone, Color couleur, Color fond, Color bord, String titre,
                                 JLabel valeur, JLabel sous) {
        Carte c = new Carte(new BorderLayout(12, 0), fond, bord);
        c.setBorder(new EmptyBorder(14, 14, 14, 12));
        c.add(new Pastille(icone, couleur, 48), BorderLayout.WEST);
        JPanel t = new JPanel();
        t.setOpaque(false);
        t.setLayout(new BoxLayout(t, BoxLayout.Y_AXIS));
        t.add(etiquette(titre, Font.BOLD, 13f, couleur));
        t.add(valeur);
        t.add(sous);
        c.add(t, BorderLayout.CENTER);
        return c;
    }

    private JComponent titreCarte(Icone icone, String texte) {
        JPanel titre = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        titre.setOpaque(false);
        titre.add(new Pastille(icone, TEXTE, 26));
        titre.add(etiquette(texte, Font.BOLD, 17f, TEXTE));
        return titre;
    }

    private JComponent construireCarteExamen() {
        Carte c = new Carte(new BorderLayout(0, 6));
        JPanel haut = new JPanel(new BorderLayout());
        haut.setOpaque(false);
        haut.add(titreCarte(Icone.CALENDRIER, "Mes examens"), BorderLayout.WEST);
        javax.swing.JButton voirTous = new javax.swing.JButton("Voir tous  →");
        voirTous.setFont(police(Font.BOLD, 13f));
        voirTous.setForeground(BLEU);
        voirTous.setBorderPainted(false);
        voirTous.setContentAreaFilled(false);
        voirTous.setFocusPainted(false);
        voirTous.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        voirTous.addActionListener(e -> montrer(Page.RESULTATS));
        haut.add(voirTous, BorderLayout.EAST);
        c.add(haut, BorderLayout.NORTH);
        listeExamens.setOpaque(false);
        listeExamens.setLayout(new BoxLayout(listeExamens, BoxLayout.Y_AXIS));
        c.add(listeExamens, BorderLayout.CENTER);
        return c;
    }

    /** Une ligne de la liste « Mes examens » : barre de couleur, titre, détail, pastille d'état, bouton. */
    private JComponent ligneExamen(Color couleur, String titre, String detail, String etat, Color etatFond,
                                   Color etatTexte, String bouton, boolean plein, Runnable action) {
        JPanel ligne = new JPanel(new BorderLayout(12, 0));
        ligne.setOpaque(false);
        ligne.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(0xEEF1F6)), new EmptyBorder(8, 0, 8, 0)));
        JComponent barreCouleur = new JComponent() {
            private static final long serialVersionUID = 1L;

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = Composants.lisse(g);
                g2.setColor(couleur);
                g2.fillRoundRect(0, 0, 5, getHeight(), 5, 5);
                g2.dispose();
            }
        };
        barreCouleur.setPreferredSize(new Dimension(5, 44));
        ligne.add(barreCouleur, BorderLayout.WEST);
        JPanel textes = new JPanel();
        textes.setOpaque(false);
        textes.setLayout(new BoxLayout(textes, BoxLayout.Y_AXIS));
        textes.add(etiquette(tronque(titre, 22), Font.BOLD, 15f, TEXTE));
        textes.add(Box.createVerticalStrut(3));
        textes.add(etiquette(detail, Font.PLAIN, 12f, DISCRET));
        ligne.add(textes, BorderLayout.CENTER);
        JPanel droite = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 6));
        droite.setOpaque(false);
        droite.add(new Pilule(etat, etatFond, etatTexte));
        Bouton b = new Bouton(bouton, MARINE, !plein);
        b.setPreferredSize(new Dimension(112, 34));
        b.addActionListener(e -> action.run());
        droite.add(b);
        ligne.add(droite, BorderLayout.EAST);
        ligne.setMaximumSize(new Dimension(Integer.MAX_VALUE, 62));
        return ligne;
    }

    /** Reconstruit la liste : l'examen du moment, puis les examens déjà passés (3 lignes au plus). */
    private void majExamens() {
        listeExamens.removeAll();
        int n = 0;
        boolean dernierDejaListe = !resultats.isEmpty() && resultats.get(0).examen.equals(titreExamen);
        String detail = dureeInfoMin + " min  ·  " + nbQuestionsInfo + " question(s)";
        if (etatExamen == EtatExamen.EN_COURS) {
            listeExamens.add(ligneExamen(VIOLET, titreExamen, detail, "En cours", new Color(0xE8F5E9), VERT,
                    envoye ? "Voir" : (questions.isEmpty() ? "Commencer" : "Reprendre"), true, () -> montrer(Page.EXAMEN)));
            n++;
        } else if (etatExamen == EtatExamen.ATTENTE) {
            listeExamens.add(ligneExamen(ORANGE, titreExamen, detail, "En attente", new Color(0xFFF3E0), ORANGE,
                    "Ouvrir", false, () -> montrer(Page.EXAMEN)));
            n++;
        } else if (etatExamen == EtatExamen.TERMINE && !titreExamen.isEmpty() && !dernierDejaListe) {
            listeExamens.add(ligneExamen(GRIS, titreExamen, "Note en attente de publication",
                    "Terminé", new Color(0xE9EDF3), TEXTE, "Résultats", false, () -> montrer(Page.RESULTATS)));
            n++;
        }
        for (ResultatExamen r : resultats) {
            if (n >= 3) {
                break;
            }
            boolean reussi = r.noteSur20() >= 10;
            listeExamens.add(ligneExamen(reussi ? VERT : ROUGE, r.examen,
                    r.date + "  ·  " + String.format(Locale.FRANCE, "%.1f / 20", r.noteSur20()),
                    reussi ? "Réussi" : "Échoué", reussi ? new Color(0xE8F5E9) : new Color(0xFDECEA),
                    reussi ? VERT : ROUGE, "Détails", false, () -> montrer(Page.RESULTATS)));
            n++;
        }
        if (n == 0) {
            JLabel vide = etiquette("Aucun examen pour le moment.", Font.PLAIN, 13f, DISCRET);
            vide.setBorder(new EmptyBorder(14, 4, 0, 0));
            listeExamens.add(vide);
        }
        listeExamens.revalidate();
        listeExamens.repaint();
    }

    private JComponent construireCarteProgression() {
        Carte c = new Carte(new BorderLayout(0, 6));
        c.add(titreCarte(Icone.GRAPHIQUE, "Ma progression"), BorderLayout.NORTH);
        JPanel centre = new JPanel(new FlowLayout(FlowLayout.CENTER, 36, 0));
        centre.setOpaque(false);
        centre.add(anneau);
        JPanel legende = new JPanel();
        legende.setOpaque(false);
        legende.setLayout(new BoxLayout(legende, BoxLayout.Y_AXIS));
        legende.add(Box.createVerticalStrut(34));
        legende.add(lblReussis);
        legende.add(Box.createVerticalStrut(12));
        legende.add(lblEchoues);
        legende.add(Box.createVerticalStrut(12));
        legende.add(lblTotal);
        centre.add(legende);
        c.add(centre, BorderLayout.CENTER);
        return c;
    }

    private JComponent construireCarteActualites() {
        Carte c = new Carte(new BorderLayout(0, 10));
        c.add(titreCarte(Icone.EXAMENS, "Actualités"), BorderLayout.NORTH);
        listeActualites.setOpaque(false);
        listeActualites.setLayout(new BoxLayout(listeActualites, BoxLayout.Y_AXIS));
        c.add(listeActualites, BorderLayout.CENTER);
        return c;
    }

    private JComponent construireBanniere() {
        Carte c = new Carte(new BorderLayout(10, 0), new Color(0xE6EEFC), new Color(0xCADBF7));
        c.setBorder(new EmptyBorder(14, 14, 14, 18));
        c.add(new Composants.Illustration(), BorderLayout.WEST);

        JPanel t = new JPanel();
        t.setOpaque(false);
        t.setLayout(new BoxLayout(t, BoxLayout.Y_AXIS));
        t.add(Box.createVerticalGlue());
        t.add(etiquette("Réussissez vos examens", Font.BOLD, 16f, MARINE));
        t.add(etiquette("en toute confiance !", Font.BOLD, 16f, MARINE));
        t.add(Box.createVerticalStrut(8));
        t.add(etiquette("Une plateforme simple, sécurisée", Font.PLAIN, 12f, TEXTE));
        t.add(etiquette("et accessible à tout moment.", Font.PLAIN, 12f, TEXTE));
        t.add(Box.createVerticalStrut(14));
        Bouton acces = new Bouton("Accéder à mes examens  →", MARINE, false);
        acces.setAlignmentX(Component.LEFT_ALIGNMENT);
        acces.setPreferredSize(new Dimension(210, 40));
        acces.setMaximumSize(new Dimension(210, 40));
        acces.addActionListener(e -> montrer(Page.EXAMEN));
        t.add(acces);
        t.add(Box.createVerticalGlue());
        c.add(t, BorderLayout.CENTER);
        return c;
    }

    // ---------- Page : examen ----------
    private JComponent construirePageExamen() {
        JPanel page = new JPanel(new BorderLayout(0, 14));
        page.setOpaque(false);
        page.setBorder(new EmptyBorder(8, 28, 20, 28));

        Carte temps = new Carte(new BorderLayout(0, 6));
        temps.setBorder(new EmptyBorder(12, 20, 14, 20));
        JPanel haut = new JPanel(new BorderLayout());
        haut.setOpaque(false);
        JPanel gauche = new JPanel();
        gauche.setOpaque(false);
        gauche.setLayout(new BoxLayout(gauche, BoxLayout.Y_AXIS));
        gauche.add(etiquette("Temps restant", Font.PLAIN, 13f, DISCRET));
        gauche.add(lblTitreExamen);
        haut.add(gauche, BorderLayout.WEST);
        lblTemps.setFont(police(Font.BOLD, 44f));
        lblTemps.setForeground(TEXTE);
        haut.add(lblTemps, BorderLayout.CENTER);
        JPanel zonePil = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 12));
        zonePil.setOpaque(false);
        zonePil.add(pilEtat);
        haut.add(zonePil, BorderLayout.EAST);
        temps.add(haut, BorderLayout.CENTER);
        temps.add(barre, BorderLayout.SOUTH);
        page.add(temps, BorderLayout.NORTH);

        JPanel centre = new JPanel(new GridBagLayout());
        centre.setOpaque(false);
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.BOTH;
        c.weighty = 1;
        c.gridx = 0; c.weightx = 0.64; c.insets = new Insets(0, 0, 0, 14);
        centre.add(construireCarteQuestion(), c);
        c.gridx = 1; c.weightx = 0.36; c.insets = new Insets(0, 0, 0, 0);
        centre.add(construireCarteEchanges(), c);
        page.add(centre, BorderLayout.CENTER);
        return page;
    }

    private JComponent construireCarteQuestion() {
        Carte c = new Carte(new BorderLayout(0, 12));
        JPanel entete = new JPanel(new BorderLayout());
        entete.setOpaque(false);
        entete.add(lblNumeroQuestion, BorderLayout.WEST);
        entete.add(lblPoints, BorderLayout.EAST);

        JPanel vueQuestion = new JPanel(new BorderLayout());
        vueQuestion.setOpaque(false);
        JPanel listeOptions = new JPanel();
        listeOptions.setOpaque(false);
        listeOptions.setLayout(new BoxLayout(listeOptions, BoxLayout.Y_AXIS));
        txtEnonce.setEditable(false);
        txtEnonce.setLineWrap(true);
        txtEnonce.setWrapStyleWord(true);
        txtEnonce.setOpaque(false);
        txtEnonce.setFont(police(Font.BOLD, 19f));
        txtEnonce.setForeground(TEXTE);
        txtEnonce.setBorder(new EmptyBorder(4, 0, 12, 0));
        vueQuestion.add(txtEnonce, BorderLayout.NORTH);
        for (int i = 0; i < options.length; i++) {
            final int numero = i;
            options[i].setAlignmentX(Component.LEFT_ALIGNMENT);
            options[i].addActionListener(e -> choisir(numero));
            listeOptions.add(options[i]);
            listeOptions.add(Box.createVerticalStrut(10));
        }
        JPanel ancrage = new JPanel(new BorderLayout());
        ancrage.setOpaque(false);
        ancrage.add(listeOptions, BorderLayout.NORTH);
        vueQuestion.add(ancrage, BorderLayout.CENTER);

        lblVide.setFont(police(Font.PLAIN, 16f));
        lblVide.setForeground(DISCRET);
        JPanel vueVide = new JPanel(new BorderLayout());
        vueVide.setOpaque(false);
        vueVide.add(lblVide, BorderLayout.CENTER);

        zoneQuestion.setOpaque(false);
        zoneQuestion.add(vueVide, "vide");
        zoneQuestion.add(vueQuestion, "question");

        JPanel bas = new JPanel(new BorderLayout(0, 8));
        bas.setOpaque(false);
        navigateur.setOpaque(false);
        bas.add(navigateur, BorderLayout.NORTH);
        JPanel boutons = new JPanel(new BorderLayout());
        boutons.setOpaque(false);
        JPanel gauche = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        gauche.setOpaque(false);
        btnPrecedent.setPreferredSize(new Dimension(120, 40));
        btnSuivant.setPreferredSize(new Dimension(120, 40));
        gauche.add(btnPrecedent);
        gauche.add(btnSuivant);
        gauche.add(lblSauvegarde);
        JPanel droite = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        droite.setOpaque(false);
        btnEnvoyer.setPreferredSize(new Dimension(190, 40));
        droite.add(btnEnvoyer);
        boutons.add(gauche, BorderLayout.WEST);
        boutons.add(droite, BorderLayout.EAST);
        bas.add(boutons, BorderLayout.SOUTH);

        c.add(entete, BorderLayout.NORTH);
        c.add(zoneQuestion, BorderLayout.CENTER);
        c.add(bas, BorderLayout.SOUTH);
        return c;
    }

    private JComponent construireCarteEchanges() {
        Carte c = new Carte(new BorderLayout(0, 10));
        c.add(etiquette("Échanges avec le professeur", Font.BOLD, 16f, TEXTE), BorderLayout.NORTH);
        echanges.setEditable(false);
        echanges.setFont(police(Font.PLAIN, 13f));
        echanges.setBorder(new EmptyBorder(8, 10, 8, 10));
        ((DefaultCaret) echanges.getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
        JScrollPane defile = new JScrollPane(echanges);
        defile.setBorder(BorderFactory.createLineBorder(BORDURE));
        c.add(defile, BorderLayout.CENTER);
        JPanel saisie = new JPanel(new BorderLayout(0, 8));
        saisie.setOpaque(false);
        saisie.add(champQuestion, BorderLayout.NORTH);
        btnQuestion.setPreferredSize(new Dimension(100, 40));
        saisie.add(btnQuestion, BorderLayout.CENTER);
        c.add(saisie, BorderLayout.SOUTH);
        return c;
    }

    // ---------- Page : résultats ----------
    private JComponent construirePageResultats() {
        JPanel page = new JPanel(new BorderLayout());
        page.setOpaque(false);
        page.setBorder(new EmptyBorder(8, 28, 20, 28));
        Carte c = new Carte(new BorderLayout(0, 12));
        c.add(titreCarte(Icone.RESULTATS, "Mes résultats"), BorderLayout.NORTH);
        tableResultats.setRowHeight(34);
        tableResultats.setShowGrid(false);
        tableResultats.setIntercellSpacing(new Dimension(0, 0));
        tableResultats.setFillsViewportHeight(true);
        tableResultats.setFont(police(Font.PLAIN, 14f));
        tableResultats.getTableHeader().setReorderingAllowed(false);
        tableResultats.getTableHeader().setFont(police(Font.BOLD, 13f));
        tableResultats.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foc, int l, int col) {
                super.getTableCellRendererComponent(t, v, sel, false, l, col);
                setBorder(new EmptyBorder(0, 12, 0, 12));
                if (!sel) {
                    setBackground(l % 2 == 0 ? Color.WHITE : new Color(0xF7F9FC));
                    setForeground(TEXTE);
                }
                if (col == 3) {
                    setFont(getFont().deriveFont(Font.BOLD));
                    try {
                        double note = Double.parseDouble(String.valueOf(v).replace(',', '.'));
                        setForeground(note >= 10 ? VERT : ROUGE);
                    } catch (NumberFormatException e) {
                        setForeground(TEXTE);
                    }
                }
                return this;
            }
        });
        JScrollPane defile = new JScrollPane(tableResultats);
        defile.setBorder(BorderFactory.createLineBorder(BORDURE));
        defile.getViewport().setBackground(Color.WHITE);
        c.add(defile, BorderLayout.CENTER);
        lblAucunResultat.setHorizontalAlignment(SwingConstants.CENTER);
        c.add(lblAucunResultat, BorderLayout.SOUTH);
        page.add(c, BorderLayout.CENTER);
        return page;
    }

    // ---------- Page : profil ----------
    private JComponent construirePageProfil() {
        JPanel page = new JPanel(new BorderLayout());
        page.setOpaque(false);
        page.setBorder(new EmptyBorder(8, 28, 20, 28));
        Carte c = new Carte(new GridBagLayout());
        c.setBorder(new EmptyBorder(26, 30, 30, 30));
        GridBagConstraints g = new GridBagConstraints();
        g.anchor = GridBagConstraints.WEST;
        g.gridx = 0; g.gridy = 0; g.gridwidth = 2; g.insets = new Insets(0, 0, 20, 0);
        c.add(titreCarte(Icone.PROFIL, "Mon profil"), g);
        String[] titres = {"Matricule", "Nom", "Prénom", "Serveur", "Connecté depuis"};
        JLabel[] valeurs = {pfMatricule, pfNom, pfPrenom, pfServeur, pfDepuis};
        g.gridwidth = 1;
        for (int i = 0; i < titres.length; i++) {
            g.gridy = i + 1; g.gridx = 0; g.insets = new Insets(0, 0, 14, 40);
            c.add(etiquette(titres[i], Font.PLAIN, 14f, DISCRET), g);
            g.gridx = 1; g.insets = new Insets(0, 0, 14, 0);
            c.add(valeurs[i], g);
        }
        page.add(c, BorderLayout.NORTH);
        return page;
    }

    // =====================================================================
    // Actions
    // =====================================================================

    private void configurerActions() {
        btnConnexion.addActionListener(e -> connecter());
        champCode.addActionListener(e -> connecter());
        champMatricule.addActionListener(e -> connecter());
        btnQuestion.addActionListener(e -> poserQuestion());
        champQuestion.addActionListener(e -> poserQuestion());
        btnPrecedent.addActionListener(e -> aller(courante - 1));
        btnSuivant.addActionListener(e -> aller(courante + 1));
        btnEnvoyer.addActionListener(e -> terminerEtEnvoyer());
    }

    private static JTextField champ(String valeur) {
        JTextField c = new JTextField(valeur);
        c.setFont(police(Font.PLAIN, 14f));
        c.setForeground(TEXTE);
        c.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDURE), new EmptyBorder(9, 11, 9, 11)));
        return c;
    }

    // ---------- Connexion ----------
    private void connecter() {
        if (occupe) {
            return;
        }
        final String hote = champHote.getText().trim();
        final String mat = champMatricule.getText().trim();
        final String code = new String(champCode.getPassword()).trim();
        int portSaisi;
        try {
            portSaisi = Integer.parseInt(champPort.getText().trim());
        } catch (NumberFormatException e) {
            portSaisi = -1;
        }
        final int port = portSaisi;

        String erreur = null;
        if (hote.isEmpty()) {
            erreur = "Saisissez l'adresse du serveur.";
        } else if (port < 1 || port > 65535) {
            erreur = "Le port doit être un nombre entre 1 et 65535.";
        } else if (!MATRICULE_VALIDE.matcher(mat).matches()) {
            erreur = "Matricule invalide (3 à 20 caractères : lettres, chiffres, . _ -).";
        } else if (code.isEmpty()) {
            erreur = "Saisissez votre code d'accès.";
        }
        if (erreur != null) {
            lblErreur.setText(erreur);
            return;
        }

        lblErreur.setText(" ");
        definirOccupe(true);
        btnConnexion.setText("Connexion en cours...");
        generation++;
        final int maGeneration = generation;
        final ClientSession nouvelle = new ClientSession(new Ecoute(maGeneration));
        session = nouvelle;

        new SwingWorker<String[], Void>() {
            @Override
            protected String[] doInBackground() throws Exception {
                nouvelle.connecter(hote, port);
                ClientSession.Reponse auth = nouvelle.authentifier(mat, code);
                if (!auth.estSucces()) {
                    throw new IOException(auth.getMessage());
                }
                String[] identite = auth.getMessage().split("\\|", 2);
                String nomRecu = identite.length > 1 ? identite[1] : "";
                // Le serveur remplace le nom, la date et le statut : seul le matricule compte
                ClientSession.Reponse presence = nouvelle.envoyer(new Presence(mat, nomRecu, "Examen",
                        ClientSession.dateHeureActuelle(), Presence.STATUT_PRESENT));
                if (!presence.estSucces()) {
                    throw new IOException(presence.getMessage());
                }
                return new String[] {identite[0], nomRecu, presence.getMessage()};
            }

            @Override
            protected void done() {
                if (maGeneration != generation) {
                    nouvelle.fermerImmediatement();
                    return;
                }
                definirOccupe(false);
                btnConnexion.setText("Se connecter et signaler ma présence");
                try {
                    String[] r = get();
                    entrerDansApplication(mat, r[0], r[1], hote + ":" + port, r[2]);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException e) {
                    nouvelle.fermerImmediatement();
                    session = null;
                    lblErreur.setText(premiereLigne(messageDe(e)));
                }
            }
        }.execute();
    }

    private void entrerDansApplication(String mat, String prenomRecu, String nomRecu, String serveur, String messageServeur) {
        matricule = mat;
        prenom = prenomRecu;
        nom = nomRecu;
        questions = new ArrayList<>();
        reponses = new int[0];
        envoye = false;
        courante = 0;
        resultats = new ArrayList<>();
        actualites.clear();
        echanges.setText("");
        champCode.setText("");
        champQuestion.setText("");
        lblSauvegarde.setText(" ");
        ajouterMessage("Système", messageServeur, GRIS);
        ajouterMessage("Système", "Bonne chance " + prenom + " !", GRIS);
        ajouterActualite("Connexion réussie au serveur " + serveur);
        lblBonjour.setText("Bonjour, " + prenom + " !");
        String ini = (prenom.isEmpty() ? "" : prenom.substring(0, 1)) + (nom.isEmpty() ? "" : nom.substring(0, 1));
        avatar.setInitiales(ini.toUpperCase());
        pfMatricule.setText(matricule);
        pfNom.setText(nom);
        pfPrenom.setText(prenom);
        pfServeur.setText(serveur);
        pfDepuis.setText(LocalTime.now().format(FORMAT_HEURE));
        ecrans.show(racine, ECRAN_APPLICATION);
        montrer(Page.DASHBOARD);
        majTout();
        chargerResultats();
    }

    // ---------- Navigation ----------
    private void montrer(Page p) {
        pages.show(zonePages, p.name());
        for (int i = 0; i < menu.length; i++) {
            menu[i].setActif(i == p.ordinal());
        }
        if (p == Page.RESULTATS) {
            chargerResultats();
        }
        if (p == Page.EXAMEN) {
            afficherQuestion();
        }
    }

    // ---------- Examen : réponses ----------
    private void choisir(int option) {
        if (!peutRepondre() || courante < 0 || courante >= reponses.length) {
            return;
        }
        reponses[courante] = reponses[courante] == option ? -1 : option;   // un 2e clic retire la réponse
        afficherQuestion();
        sauvegarder(false);
    }

    private boolean peutRepondre() {
        return etatExamen == EtatExamen.EN_COURS && !envoye && !questions.isEmpty();
    }

    private void aller(int index) {
        if (index >= 0 && index < questions.size()) {
            courante = index;
            afficherQuestion();
        }
    }

    /** Envoie les réponses au serveur (thread « envois » : dans l'ordre, sans bloquer l'EDT). */
    private void sauvegarder(final boolean definitif) {
        final ClientSession s = session;
        if (s == null) {
            return;
        }
        final int[] copie = reponses.clone();
        lblSauvegarde.setText("Enregistrement...");
        lblSauvegarde.setForeground(DISCRET);
        envois.execute(() -> {
            String erreur = null;
            try {
                ClientSession.Reponse r = s.envoyerReponses(copie, definitif);
                if (!r.estSucces()) {
                    erreur = r.getMessage();
                }
            } catch (IOException e) {
                erreur = premiereLigne(e.getMessage() == null ? "Erreur réseau." : e.getMessage());
            }
            final String message = erreur;
            SwingUtilities.invokeLater(() -> {
                if (s != session) {
                    return;
                }
                if (message != null) {
                    lblSauvegarde.setText("Non enregistré : " + message);
                    lblSauvegarde.setForeground(ROUGE);
                } else {
                    lblSauvegarde.setText(definitif ? "Envoyé" : "Enregistré");
                    lblSauvegarde.setForeground(VERT);
                    if (definitif) {
                        envoye = true;
                        terminerPourMoi("Vos réponses sont envoyées : votre examen est terminé.");
                        chargerResultats();   // la note est déjà calculée par le serveur
                    }
                }
            });
        });
    }

    private void terminerEtEnvoyer() {
        if (!peutRepondre()) {
            return;
        }
        int repondues = 0;
        for (int r : reponses) {
            if (r >= 0) {
                repondues++;
            }
        }
        String texte = repondues < reponses.length
                ? "Il vous reste " + (reponses.length - repondues) + " question(s) sans réponse.\nEnvoyer définitivement vos réponses ?"
                : "Envoyer définitivement vos réponses ?\nVous ne pourrez plus les modifier.";
        if (JOptionPane.showConfirmDialog(this, texte, "Terminer l'examen",
                JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) == JOptionPane.YES_OPTION) {
            sauvegarder(true);
        }
    }

    // ---------- Question au professeur ----------
    private void poserQuestion() {
        final String texte = champQuestion.getText().trim();
        final ClientSession courant = session;
        if (texte.isEmpty() || occupe || courant == null) {
            return;
        }
        definirOccupe(true);
        new SwingWorker<ClientSession.Reponse, Void>() {
            @Override
            protected ClientSession.Reponse doInBackground() throws Exception {
                return courant.envoyerQuestion(texte);
            }

            @Override
            protected void done() {
                definirOccupe(false);
                if (courant != session) {
                    return;
                }
                try {
                    ClientSession.Reponse r = get();
                    if (r.estSucces()) {
                        ajouterMessage("Vous", texte, BLEU);
                        champQuestion.setText("");
                    } else {
                        ajouterMessage("Système", r.getMessage(), ROUGE);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException e) {
                    ajouterMessage("Système", premiereLigne(messageDe(e)), ROUGE);
                }
            }
        }.execute();
    }

    // ---------- Résultats ----------
    private void chargerResultats() {
        final ClientSession s = session;
        if (s == null) {
            return;
        }
        envois.execute(() -> {
            try {
                final List<ResultatExamen> liste = s.mesResultats();
                SwingUtilities.invokeLater(() -> {
                    if (s == session) {
                        resultats = liste;
                        majResultats();
                    }
                });
            } catch (IOException e) {
                // la liste reste telle quelle ; une prochaine ouverture de la page réessaie
            }
        });
    }

    // ---------- Déconnexion ----------
    private void quitter(final boolean fermerFenetre) {
        final ClientSession courant = session;
        if (courant == null || !courant.estConnecte()) {
            if (fermerFenetre) {
                arreterTout();
            } else {
                retourConnexion(null);
            }
            return;
        }
        String question = etatExamen == EtatExamen.EN_COURS && !envoye
                ? "L'examen est en cours et vos réponses ne sont pas envoyées définitivement.\nVoulez-vous vraiment quitter ?"
                : "Voulez-vous vous déconnecter ?";
        if (JOptionPane.showConfirmDialog(this, question, "Déconnexion",
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) {
            return;
        }
        session = null;
        generation++;
        definirOccupe(true);
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                courant.deconnecter();
                return null;
            }

            @Override
            protected void done() {
                definirOccupe(false);
                if (fermerFenetre) {
                    arreterTout();
                } else {
                    retourConnexion(null);
                }
            }
        }.execute();
    }

    private void arreterTout() {
        chrono.stop();
        horloge.stop();
        envois.shutdownNow();
        dispose();
    }

    private void retourConnexion(String message) {
        chrono.stop();
        etatExamen = EtatExamen.AUCUN;
        titreExamen = "";
        dureeInfoMin = 0;
        nbQuestionsInfo = 0;
        questions = new ArrayList<>();
        reponses = new int[0];
        envoye = false;
        lblTemps.setText("--:--:--");
        lblTemps.setForeground(TEXTE);
        barre.regler(0, BLEU);
        lblErreur.setText(message == null ? " " : message);
        ecrans.show(racine, ECRAN_CONNEXION);
        majTout();
    }

    // =====================================================================
    // Événements du serveur
    // =====================================================================

    private final class Ecoute implements ClientSession.Ecouteur {
        private final int numero;

        Ecoute(int numero) {
            this.numero = numero;
        }

        private void surEdt(Runnable action) {
            SwingUtilities.invokeLater(() -> {
                if (numero == generation) {
                    action.run();
                }
            });
        }

        @Override
        public void connexionPerdue(String raison) {
            surEdt(() -> {
                session = null;
                retourConnexion("Connexion perdue : " + raison);
            });
        }

        @Override
        public void examenInfo(String titre, int dureeMin, int nbQuestions) {
            surEdt(() -> {
                titreExamen = titre;
                dureeInfoMin = dureeMin;
                nbQuestionsInfo = nbQuestions;
                if ((etatExamen == EtatExamen.AUCUN || etatExamen == EtatExamen.TERMINE) && nbQuestions > 0) {
                    etatExamen = EtatExamen.ATTENTE;
                }
                majTout();
            });
        }

        @Override
        public void examenDemarre(int restantSec, int totalSec) {
            surEdt(() -> demarrerChrono(restantSec, totalSec));
        }

        @Override
        public void questionsExamen(String titre, List<QuestionExamen> qs, int[] sauvees, boolean dejaEnvoye) {
            surEdt(() -> {
                titreExamen = titre;
                questions = qs;
                reponses = new int[qs.size()];
                Arrays.fill(reponses, -1);
                for (int i = 0; i < reponses.length && i < sauvees.length; i++) {
                    reponses[i] = sauvees[i];
                }
                envoye = dejaEnvoye;
                courante = 0;
                construireNavigateur();
                majTout();
                if (dejaEnvoye) {
                    terminerPourMoi("Vos réponses ont déjà été envoyées : votre examen est terminé.");
                }
            });
        }

        @Override
        public void examenTermine() {
            surEdt(() -> {
                terminerExamen("L'examen est terminé.");
                Timer rappel = new Timer(1200, e -> chargerResultats());
                rappel.setRepeats(false);
                rappel.start();
            });
        }

        @Override
        public void noteExamen(int score, int maximum) {
            surEdt(() -> {
                double sur20 = maximum == 0 ? 0 : score * 20.0 / maximum;
                String texte = String.format(Locale.FRANCE, "Votre note : %d / %d points (%.1f / 20)", score, maximum, sur20);
                ajouterMessage("Résultat", texte, sur20 >= 10 ? VERT : ROUGE);
                ajouterActualite(texte);
                chargerResultats();
            });
        }

        @Override
        public void messageProfesseur(String texte) {
            surEdt(() -> {
                ajouterMessage("Professeur", texte, ROUGE);
                ajouterActualite("Message du professeur : " + texte);
                Toolkit.getDefaultToolkit().beep();
            });
        }
    }

    // ---------- Compte à rebours ----------
    private void demarrerChrono(int restantSec, int totalSec) {
        totalSecondes = Math.max(1, totalSec);
        finNano = System.nanoTime() + restantSec * 1_000_000_000L;
        boolean nouveau = etatExamen != EtatExamen.EN_COURS;
        etatExamen = EtatExamen.EN_COURS;
        if (nouveau) {
            envoye = false;
            questions = new ArrayList<>();
            reponses = new int[0];
            construireNavigateur();
            ajouterMessage("Système", "L'examen a commencé. Durée totale : " + minutesTexte(totalSec) + ".", VERT);
            ajouterActualite("L'examen « " + titreExamen + " » a commencé");
            Toolkit.getDefaultToolkit().beep();
            montrer(Page.EXAMEN);
        }
        chrono.start();
        majChrono();
        majTout();
    }

    private void majChrono() {
        if (etatExamen != EtatExamen.EN_COURS) {
            return;
        }
        long resteNs = finNano - System.nanoTime();
        int reste = (int) Math.max(0, (resteNs + 999_999_999L) / 1_000_000_000L);
        lblTemps.setText(formatDuree(reste));
        lblTemps.setForeground(reste <= 120 ? ROUGE : TEXTE);
        barre.regler(reste / (double) totalSecondes, reste <= 120 ? ROUGE : reste <= 600 ? ORANGE : BLEU);
        if (reste == 0) {
            terminerExamen("Le temps est écoulé. L'examen est terminé.");
        }
    }

    /**
     * L'étudiant a envoyé ses réponses définitivement : son examen est fini, il n'attend PAS la fin
     * du temps (le serveur a déjà corrigé et lui envoie sa note).
     */
    private void terminerPourMoi(String message) {
        if (etatExamen == EtatExamen.TERMINE) {
            return;
        }
        chrono.stop();
        etatExamen = EtatExamen.TERMINE;
        lblTemps.setText("Terminé");
        lblTemps.setForeground(VERT);
        barre.regler(1, VERT);
        ajouterMessage("Système", message, VERT);
        ajouterActualite("Réponses envoyées");
        majTout();
    }

    private void terminerExamen(String message) {
        if (etatExamen == EtatExamen.TERMINE) {
            return;
        }
        chrono.stop();
        etatExamen = EtatExamen.TERMINE;
        lblTemps.setText("00:00:00");
        lblTemps.setForeground(ROUGE);
        barre.regler(0, ROUGE);
        ajouterMessage("Système", message, ROUGE);
        ajouterActualite(message);
        Toolkit.getDefaultToolkit().beep();
        majTout();
    }

    private static String formatDuree(int secondes) {
        return String.format("%02d:%02d:%02d", secondes / 3600, (secondes / 60) % 60, secondes % 60);
    }

    private static String minutesTexte(int secondes) {
        int min = secondes / 60;
        return min >= 60 ? (min / 60) + " h " + String.format("%02d", min % 60) + " min" : min + " min";
    }

    // =====================================================================
    // Affichage
    // =====================================================================

    private void definirOccupe(boolean valeur) {
        occupe = valeur;
        btnConnexion.setEnabled(!valeur);
        btnQuestion.setEnabled(!valeur);
    }

    /** Met à jour tout ce qui dépend de l'état de l'examen et des résultats. */
    private void majTout() {
        lblTitreExamen.setText(titreExamen);
        statExamenValeur.setText(titreExamen.isEmpty() ? "Aucun" : tronque(titreExamen, 16));
        String detail = nbQuestionsInfo == 0 ? " " : dureeInfoMin + " min  ·  " + nbQuestionsInfo + " question(s)";
        statExamenSous.setText(etatExamen == EtatExamen.EN_COURS ? "En cours" : detail);
        switch (etatExamen) {
            case EN_COURS:
                pilEtat.regler(envoye ? "Réponses envoyées" : "Examen en cours", new Color(0xE8F5E9), VERT);
                break;
            case TERMINE:
                pilEtat.regler(envoye ? "Réponses envoyées" : "Examen terminé", envoye ? new Color(0xE8F5E9) : new Color(0xFDECEA),
                        envoye ? VERT : ROUGE);
                break;
            case ATTENTE:
                pilEtat.regler("En attente du début de l'examen...", new Color(0xFFF3E0), ORANGE);
                break;
            default:
                pilEtat.regler("Aucun examen préparé", new Color(0xE9EDF3), TEXTE);
                break;
        }
        majExamens();
        majResultats();
        majActualites();
        afficherQuestion();
    }

    private static String tronque(String t, int max) {
        return t.length() <= max ? t : t.substring(0, max - 1) + "…";
    }

    private void majResultats() {
        modeleResultats.setRowCount(0);
        double somme = 0;
        double minutes = 0;
        int reussis = 0;
        for (ResultatExamen r : resultats) {
            double note = r.noteSur20();
            somme += note;
            minutes += r.dureeSec / 60.0;
            if (note >= 10) {
                reussis++;
            }
            modeleResultats.addRow(new Object[] {r.examen, r.date, r.score + " / " + r.maximum,
                String.format(Locale.FRANCE, "%.1f", note), formatDuree(r.dureeSec).substring(0, 5) + " min"});
        }
        int n = resultats.size();
        lblAucunResultat.setVisible(n == 0);
        statTermineValeur.setText(String.valueOf(n));
        statTermineSous.setText(n == 0 ? "Aucun pour l'instant"
                : String.format(Locale.FRANCE, "Réussite : %.0f %%", reussis * 100.0 / n));
        statMoyenneValeur.setText(n == 0 ? "-" : String.format(Locale.FRANCE, "%.1f / 20", somme / n));
        statMoyenneSous.setText(n == 0 ? " " : "Sur " + n + " examen(s)");
        statTempsValeur.setText(n == 0 ? "-" : Math.round(minutes / n) + " min");
        statTempsSous.setText(n == 0 ? " " : "Durée moyenne");
        lblReussis.setText("Examens réussis : " + reussis);
        lblEchoues.setText("Examens échoués : " + (n - reussis));
        lblTotal.setText("Total : " + n);
        anneau.regler(n == 0 ? 0 : reussis / (double) n, n == 0 ? "-" : Math.round(reussis * 100.0 / n) + "%");
        majExamens();   // la liste « Mes examens » dépend aussi des résultats
    }

    private void ajouterActualite(String texte) {
        actualites.addFirst("[" + LocalTime.now().format(FORMAT_HEURE) + "]  " + texte);
        while (actualites.size() > 5) {
            actualites.removeLast();
        }
        majActualites();
    }

    private void majActualites() {
        listeActualites.removeAll();
        if (actualites.isEmpty()) {
            listeActualites.add(etiquette("Aucune actualité pour le moment.", Font.PLAIN, 13f, DISCRET));
        }
        for (String a : actualites) {
            JLabel l = etiquette(tronque(a, 56), Font.PLAIN, 13f, TEXTE);
            l.setBorder(new EmptyBorder(4, 0, 4, 0));
            l.setIcon(pastilleRonde(BLEU, 8, 2));
            l.setIconTextGap(10);
            listeActualites.add(l);
        }
        listeActualites.revalidate();
        listeActualites.repaint();
    }

    private void construireNavigateur() {
        navigateur.removeAll();
        numeros.clear();
        for (int i = 0; i < questions.size(); i++) {
            final int index = i;
            Numero n = new Numero(i + 1);
            n.addActionListener(e -> aller(index));
            numeros.add(n);
            navigateur.add(n);
        }
        navigateur.revalidate();
        navigateur.repaint();
    }

    /** Affiche la question courante (ou un message si l'examen n'est pas en cours). */
    private void afficherQuestion() {
        if (questions.isEmpty() || (etatExamen != EtatExamen.EN_COURS && etatExamen != EtatExamen.TERMINE)) {
            String texte;
            if (etatExamen == EtatExamen.TERMINE) {
                texte = "L'examen est terminé.";
            } else if (etatExamen == EtatExamen.EN_COURS) {
                texte = "Cet examen n'a pas de questions : suivez les consignes du professeur.";
            } else {
                texte = "En attente du début de l'examen...";
            }
            lblVide.setText(texte);
            lblNumeroQuestion.setText(" ");
            lblPoints.setText(" ");
            cartesQuestion.show(zoneQuestion, "vide");
            btnPrecedent.setEnabled(false);
            btnSuivant.setEnabled(false);
            btnEnvoyer.setEnabled(false);
            return;
        }
        if (courante >= questions.size()) {
            courante = questions.size() - 1;
        }
        QuestionExamen q = questions.get(courante);
        lblNumeroQuestion.setText("Question " + (courante + 1) + " / " + questions.size());
        lblPoints.setText(q.points + " point" + (q.points > 1 ? "s" : ""));
        txtEnonce.setText(q.enonce);
        boolean actif = peutRepondre();
        for (int i = 0; i < options.length; i++) {
            options[i].setVisible(!q.options[i].trim().isEmpty());
            options[i].setText(q.options[i]);
            options[i].setEnabled(actif);
            options[i].setChoisie(courante < reponses.length && reponses[courante] == i);
        }
        for (int i = 0; i < numeros.size(); i++) {
            numeros.get(i).regler(i < reponses.length && reponses[i] >= 0, i == courante);
        }
        btnPrecedent.setEnabled(courante > 0);
        btnSuivant.setEnabled(courante < questions.size() - 1);
        btnEnvoyer.setEnabled(actif);
        cartesQuestion.show(zoneQuestion, "question");
    }

    /** Ajoute une ligne « [heure] Auteur : texte » (300 lignes au plus). */
    private void ajouterMessage(String auteur, String texte, Color couleurAuteur) {
        StyledDocument doc = echanges.getStyledDocument();
        Style heure = doc.addStyle("heure", null);
        StyleConstants.setForeground(heure, DISCRET);
        Style nomStyle = doc.addStyle("nom", null);
        StyleConstants.setForeground(nomStyle, couleurAuteur);
        StyleConstants.setBold(nomStyle, true);
        Style corps = doc.addStyle("corps", null);
        StyleConstants.setForeground(corps, TEXTE);
        try {
            doc.insertString(doc.getLength(), "[" + LocalTime.now().format(FORMAT_HEURE) + "] ", heure);
            doc.insertString(doc.getLength(), auteur + " : ", nomStyle);
            doc.insertString(doc.getLength(), texte + "\n", corps);
            Element racineDoc = doc.getDefaultRootElement();
            while (racineDoc.getElementCount() > 300) {
                doc.remove(0, racineDoc.getElement(0).getEndOffset());
            }
        } catch (BadLocationException e) {
            // positions issues du document lui-même
        }
        echanges.setCaretPosition(doc.getLength());
    }

    private static String messageDe(ExecutionException e) {
        Throwable cause = e.getCause() != null ? e.getCause() : e;
        return cause.getMessage() != null ? cause.getMessage() : cause.toString();
    }

    private static String premiereLigne(String texte) {
        return texte.split("\n", 2)[0];
    }

    // =====================================================================
    // Point d'entrée
    // =====================================================================

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                for (UIManager.LookAndFeelInfo info : UIManager.getInstalledLookAndFeels()) {
                    if ("Nimbus".equals(info.getName())) {
                        UIManager.setLookAndFeel(info.getClassName());
                        break;
                    }
                }
            } catch (Exception e) {
                // look par défaut : sans conséquence
            }
            new StudentDashboard().setVisible(true);
        });
    }
}
