package ui.server;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.io.File;
import java.io.IOException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.swing.BorderFactory;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;

import model.Resultat;
import storage.Database;
import ui.admin.ExcelExporter;

/** Résultats des examens corrigés : filtre par session, statistiques, export Excel. */
final class PanneauResultats extends JPanel {

    private static final long serialVersionUID = 1L;
    private static final Color TEXTE = new Color(0x263238);
    private static final Color BORDURE = new Color(0xD5DDE6);
    private static final Color VERT = new Color(0x2E7D32);
    private static final Color ROUGE = new Color(0xC62828);
    private static final String TOUS = "Toutes les sessions";
    private static final String[] COLONNES = {"Examen", "Date", "Matricule", "Nom", "Points", "Maximum", "Note /20", "Durée (mm:ss)"};

    private final transient Database base;
    private final DefaultTableModel modele = new DefaultTableModel(COLONNES, 0) {
        private static final long serialVersionUID = 1L;

        @Override
        public boolean isCellEditable(int l, int c) {
            return false;
        }
    };
    private final JTable tableau = new JTable(modele);
    private final JComboBox<String> filtre = new JComboBox<>();
    private final JLabel lblStats = new JLabel(" ");
    private transient List<Resultat> tous = new ArrayList<>();
    private boolean miseAJour = false;

    PanneauResultats(Database base) {
        super(new BorderLayout(0, 10));
        this.base = base;
        setOpaque(false);
        setBorder(new EmptyBorder(14, 20, 10, 20));

        ProfesseurFrame.Carte carte = new ProfesseurFrame.Carte(new BorderLayout(0, 10));
        JPanel haut = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        haut.setOpaque(false);
        JLabel titre = new JLabel("Résultats :");
        titre.setFont(ProfesseurFrame.police(Font.BOLD, 15f));
        titre.setForeground(TEXTE);
        haut.add(titre);
        filtre.setPreferredSize(new Dimension(360, 32));
        filtre.addActionListener(e -> {
            if (!miseAJour) {
                afficher();
            }
        });
        haut.add(filtre);
        carte.add(haut, BorderLayout.NORTH);

        tableau.setRowHeight(28);
        tableau.setShowGrid(false);
        tableau.setIntercellSpacing(new Dimension(0, 0));
        tableau.setFillsViewportHeight(true);
        tableau.setFont(ProfesseurFrame.police(Font.PLAIN, 13f));
        tableau.getTableHeader().setReorderingAllowed(false);
        tableau.setAutoCreateRowSorter(true);
        int[] largeurs = {170, 140, 110, 160, 60, 70, 70, 70};
        for (int i = 0; i < largeurs.length; i++) {
            tableau.getColumnModel().getColumn(i).setPreferredWidth(largeurs[i]);
        }
        tableau.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foc, int l, int c) {
                super.getTableCellRendererComponent(t, v, sel, false, l, c);
                setBorder(new EmptyBorder(0, 8, 0, 8));
                if (!sel) {
                    setBackground(l % 2 == 0 ? Color.WHITE : new Color(0xF7F9FC));
                    setForeground(TEXTE);
                    if (c == 6) {
                        try {
                            setForeground(Double.parseDouble(String.valueOf(v).replace(',', '.')) >= 10 ? VERT : ROUGE);
                        } catch (NumberFormatException e) {
                            setForeground(TEXTE);
                        }
                    }
                }
                return this;
            }
        });
        JScrollPane defile = new JScrollPane(tableau);
        defile.setBorder(BorderFactory.createLineBorder(BORDURE));
        defile.getViewport().setBackground(Color.WHITE);
        carte.add(defile, BorderLayout.CENTER);

        JPanel bas = new JPanel(new BorderLayout());
        bas.setOpaque(false);
        lblStats.setFont(ProfesseurFrame.police(Font.BOLD, 13f));
        lblStats.setForeground(TEXTE);
        bas.add(lblStats, BorderLayout.WEST);
        JPanel boutons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        boutons.setOpaque(false);
        ProfesseurFrame.Bouton actualiser = new ProfesseurFrame.Bouton("Actualiser", new Color(0x2B6CB0));
        actualiser.setPreferredSize(new Dimension(120, 34));
        actualiser.addActionListener(e -> rafraichir());
        ProfesseurFrame.Bouton exporter = new ProfesseurFrame.Bouton("Exporter vers Excel", new Color(0x15325B));
        exporter.setPreferredSize(new Dimension(180, 34));
        exporter.addActionListener(e -> exporter());
        boutons.add(actualiser);
        boutons.add(exporter);
        bas.add(boutons, BorderLayout.EAST);
        carte.add(bas, BorderLayout.SOUTH);
        add(carte, BorderLayout.CENTER);
        rafraichir();
    }

    /** Relit la base (à appeler dans l'EDT). */
    void rafraichir() {
        try {
            tous = base.resultats(null);
        } catch (SQLException e) {
            JOptionPane.showMessageDialog(this, "Erreur : " + e.getMessage(), "Erreur", JOptionPane.ERROR_MESSAGE);
            return;
        }
        Object choix = filtre.getSelectedItem();
        miseAJour = true;
        filtre.removeAllItems();
        filtre.addItem(TOUS);
        Set<String> sessions = new LinkedHashSet<>();
        for (Resultat r : tous) {
            sessions.add(session(r));
        }
        for (String s : sessions) {
            filtre.addItem(s);
        }
        filtre.setSelectedItem(choix != null && sessions.contains(String.valueOf(choix)) ? choix : TOUS);
        miseAJour = false;
        afficher();
    }

    private static String session(Resultat r) {
        return r.getExamen() + " - " + r.getDateHeure();
    }

    private void afficher() {
        modele.setRowCount(0);
        Object choix = filtre.getSelectedItem();
        double somme = 0;
        double min = 20;
        double max = 0;
        int reussis = 0;
        int n = 0;
        for (Resultat r : tous) {
            if (choix != null && !TOUS.equals(choix) && !session(r).equals(choix)) {
                continue;
            }
            double note = r.noteSur20();
            somme += note;
            min = Math.min(min, note);
            max = Math.max(max, note);
            if (note >= 10) {
                reussis++;
            }
            n++;
            int d = r.getDureeSec();
            modele.addRow(new Object[] {r.getExamen(), r.getDateHeure(), r.getMatricule(), r.getNom(),
                r.getScore(), r.getMaximum(), r.noteTexte(), String.format("%02d:%02d", d / 60, d % 60)});
        }
        lblStats.setText(n == 0 ? "Aucun résultat" : String.format(Locale.FRANCE,
                "%d étudiant(s)   |   moyenne %.1f / 20   |   min %.1f   |   max %.1f   |   réussite %.0f %%",
                n, somme / n, min, max, reussis * 100.0 / n));
    }

    private void exporter() {
        if (modele.getRowCount() == 0) {
            JOptionPane.showMessageDialog(this, "Aucun résultat à exporter.", "Export", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Exporter les résultats");
        fc.setSelectedFile(new File("resultats.xlsx"));
        fc.setFileFilter(new FileNameExtensionFilter("Classeur Excel (*.xlsx)", "xlsx"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File f = fc.getSelectedFile();
        if (!f.getName().toLowerCase().endsWith(".xlsx")) {
            f = new File(f.getParentFile(), f.getName() + ".xlsx");
        }
        List<String[]> lignes = new ArrayList<>();
        for (int i = 0; i < tableau.getRowCount(); i++) {   // ordre affiché (tri inclus)
            String[] l = new String[COLONNES.length];
            for (int c = 0; c < l.length; c++) {
                l[c] = String.valueOf(tableau.getValueAt(i, c));
            }
            lignes.add(l);
        }
        try {
            ExcelExporter.exporter(new ArrayList<>(java.util.Arrays.asList(COLONNES)), lignes, -1, f);
            JOptionPane.showMessageDialog(this, "Résultats exportés : " + f.getAbsolutePath(), "Export terminé",
                    JOptionPane.INFORMATION_MESSAGE);
        } catch (IOException e) {
            JOptionPane.showMessageDialog(this, "Erreur : " + e.getMessage(), "Erreur", JOptionPane.ERROR_MESSAGE);
        }
    }
}
