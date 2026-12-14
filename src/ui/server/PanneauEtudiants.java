package ui.server;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.io.File;
import java.io.IOException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import javax.swing.BorderFactory;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;

import model.Etudiant;
import storage.Database;
import storage.Securite;
import ui.admin.ExcelExporter;

/**
 * Étudiants inscrits : seuls ces matricules peuvent se connecter, avec leur code d'accès.
 * Le professeur ajoute, supprime, change un code, importe une liste (CSV) et exporte la liste
 * avec les codes (Excel) pour les distribuer. Tout se passe dans l'EDT.
 */
final class PanneauEtudiants extends JPanel {

    private static final long serialVersionUID = 1L;
    private static final Pattern MATRICULE_VALIDE = Pattern.compile("[A-Za-z0-9._-]{3,20}");
    private static final Color TEXTE = new Color(0x263238);
    private static final Color BORDURE = new Color(0xD5DDE6);
    private static final String[] COLONNES = {"Matricule", "Nom", "Prénom", "Code d'accès"};

    private final transient Database base;
    private final DefaultTableModel modele = new DefaultTableModel(COLONNES, 0) {
        private static final long serialVersionUID = 1L;

        @Override
        public boolean isCellEditable(int l, int c) {
            return false;
        }
    };
    private final JTable tableau = new JTable(modele);
    private final JLabel lblInfo = new JLabel(" ");

    PanneauEtudiants(Database base) {
        super(new BorderLayout(0, 10));
        this.base = base;
        setOpaque(false);
        setBorder(new EmptyBorder(14, 20, 10, 20));

        ProfesseurFrame.Carte carte = new ProfesseurFrame.Carte(new BorderLayout(0, 10));
        JLabel titre = new JLabel("Étudiants inscrits");
        titre.setFont(ProfesseurFrame.police(Font.BOLD, 15f));
        titre.setForeground(TEXTE);
        lblInfo.setFont(ProfesseurFrame.police(Font.PLAIN, 12f));
        lblInfo.setForeground(new Color(0x78909C));
        JPanel haut = new JPanel(new BorderLayout());
        haut.setOpaque(false);
        haut.add(titre, BorderLayout.WEST);
        haut.add(lblInfo, BorderLayout.EAST);
        carte.add(haut, BorderLayout.NORTH);

        tableau.setRowHeight(28);
        tableau.setShowGrid(false);
        tableau.setIntercellSpacing(new Dimension(0, 0));
        tableau.setFillsViewportHeight(true);
        tableau.setFont(ProfesseurFrame.police(Font.PLAIN, 13f));
        tableau.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tableau.getTableHeader().setReorderingAllowed(false);
        tableau.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foc, int l, int c) {
                super.getTableCellRendererComponent(t, v, sel, false, l, c);
                setBorder(new EmptyBorder(0, 8, 0, 8));
                if (!sel) {
                    setBackground(l % 2 == 0 ? Color.WHITE : new Color(0xF7F9FC));
                    setForeground(TEXTE);
                }
                return this;
            }
        });
        JScrollPane defile = new JScrollPane(tableau);
        defile.setBorder(BorderFactory.createLineBorder(BORDURE));
        defile.getViewport().setBackground(Color.WHITE);
        carte.add(defile, BorderLayout.CENTER);

        JPanel boutons = new JPanel(new GridLayout(1, 0, 8, 0));
        boutons.setOpaque(false);
        boutons.add(bouton("Ajouter", new Color(0x2E7D32), this::ajouter));
        boutons.add(bouton("Supprimer", new Color(0xC62828), this::supprimer));
        boutons.add(bouton("Nouveau code", new Color(0xEF6C00), this::nouveauCode));
        boutons.add(bouton("Importer CSV", new Color(0x2B6CB0), this::importer));
        boutons.add(bouton("Exporter Excel", new Color(0x15325B), this::exporter));
        JPanel bas = new JPanel(new BorderLayout());
        bas.setOpaque(false);
        bas.add(boutons, BorderLayout.CENTER);
        carte.add(bas, BorderLayout.SOUTH);
        add(carte, BorderLayout.CENTER);

        JLabel aide = new JLabel("Chaque étudiant se connecte avec son matricule et son code d'accès. "
                + "Exportez la liste pour distribuer les codes. CSV attendu : matricule;nom;prénom[;code].");
        aide.setFont(ProfesseurFrame.police(Font.PLAIN, 12f));
        aide.setForeground(new Color(0x78909C));
        add(aide, BorderLayout.SOUTH);
        charger();
    }

    private static ProfesseurFrame.Bouton bouton(String texte, Color couleur, Runnable action) {
        ProfesseurFrame.Bouton b = new ProfesseurFrame.Bouton(texte, couleur);
        b.setPreferredSize(new Dimension(130, 36));
        b.addActionListener(e -> action.run());
        return b;
    }

    void charger() {
        try {
            List<Etudiant> liste = base.etudiants();
            modele.setRowCount(0);
            for (Etudiant e : liste) {
                modele.addRow(new Object[] {e.getMatricule(), e.getNom(), e.getPrenom(), e.getCode()});
            }
            lblInfo.setText(liste.size() + " étudiant(s) inscrit(s)");
        } catch (SQLException e) {
            erreur(e);
        }
    }

    private void ajouter() {
        JTextField mat = new JTextField(14);
        JTextField nom = new JTextField(14);
        JTextField prenom = new JTextField(14);
        JPanel p = new JPanel(new GridLayout(0, 1, 0, 4));
        p.add(new JLabel("Matricule (3 à 20 caractères : lettres, chiffres, . _ -) :"));
        p.add(mat);
        p.add(new JLabel("Nom :"));
        p.add(nom);
        p.add(new JLabel("Prénom :"));
        p.add(prenom);
        if (JOptionPane.showConfirmDialog(this, p, "Ajouter un étudiant",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) {
            return;
        }
        String m = mat.getText().trim();
        String n = nom.getText().trim();
        String pr = prenom.getText().trim();
        if (!MATRICULE_VALIDE.matcher(m).matches() || n.isEmpty() || pr.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Matricule invalide, ou nom / prénom vide.", "Ajout refusé",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        try {
            if (base.etudiant(m) != null && JOptionPane.showConfirmDialog(this,
                    "Ce matricule existe déjà. Le remplacer (nouveau code) ?", "Matricule existant",
                    JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
                return;
            }
            base.sauverEtudiant(new Etudiant(m, n, pr, Securite.codeAleatoire()));
            charger();
        } catch (SQLException e) {
            erreur(e);
        }
    }

    private Etudiant selection() {
        int l = tableau.getSelectedRow();
        if (l < 0) {
            JOptionPane.showMessageDialog(this, "Sélectionnez d'abord un étudiant dans le tableau.", "Aucune sélection",
                    JOptionPane.INFORMATION_MESSAGE);
            return null;
        }
        return new Etudiant((String) modele.getValueAt(l, 0), (String) modele.getValueAt(l, 1),
                (String) modele.getValueAt(l, 2), (String) modele.getValueAt(l, 3));
    }

    private void supprimer() {
        Etudiant e = selection();
        if (e == null || JOptionPane.showConfirmDialog(this,
                "Supprimer " + e.nomComplet() + " (" + e.getMatricule() + ") ?\nSes résultats restent enregistrés.",
                "Supprimer", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) {
            return;
        }
        try {
            base.supprimerEtudiant(e.getMatricule());
            charger();
        } catch (SQLException ex) {
            erreur(ex);
        }
    }

    private void nouveauCode() {
        Etudiant e = selection();
        if (e == null) {
            return;
        }
        try {
            base.sauverEtudiant(new Etudiant(e.getMatricule(), e.getNom(), e.getPrenom(), Securite.codeAleatoire()));
            charger();
        } catch (SQLException ex) {
            erreur(ex);
        }
    }

    private void importer() {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Importer des étudiants (CSV)");
        fc.setFileFilter(new FileNameExtensionFilter("Fichiers CSV (*.csv)", "csv"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        int ajoutes = 0;
        int ignores = 0;
        try {
            for (String[] c : Csv.lire(fc.getSelectedFile())) {
                if (c.length > 0 && c[0].equalsIgnoreCase("matricule")) {
                    continue;   // ligne d'en-tête
                }
                if (c.length < 3 || !MATRICULE_VALIDE.matcher(c[0]).matches() || c[1].isEmpty() || c[2].isEmpty()) {
                    ignores++;
                    continue;
                }
                String code = c.length > 3 && !c[3].isEmpty() ? c[3] : Securite.codeAleatoire();
                base.sauverEtudiant(new Etudiant(c[0], c[1], c[2], code));
                ajoutes++;
            }
        } catch (IOException | SQLException e) {
            erreur(e);
            return;
        }
        charger();
        JOptionPane.showMessageDialog(this, ajoutes + " étudiant(s) importé(s), " + ignores + " ligne(s) ignorée(s).",
                "Import terminé", JOptionPane.INFORMATION_MESSAGE);
    }

    private void exporter() {
        if (modele.getRowCount() == 0) {
            JOptionPane.showMessageDialog(this, "Aucun étudiant à exporter.", "Export", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Exporter la liste des étudiants (avec codes d'accès)");
        fc.setSelectedFile(new File("etudiants.xlsx"));
        fc.setFileFilter(new FileNameExtensionFilter("Classeur Excel (*.xlsx)", "xlsx"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File f = fc.getSelectedFile();
        if (!f.getName().toLowerCase().endsWith(".xlsx")) {
            f = new File(f.getParentFile(), f.getName() + ".xlsx");
        }
        List<String[]> lignes = new ArrayList<>();
        for (int i = 0; i < modele.getRowCount(); i++) {
            String[] l = new String[COLONNES.length];
            for (int c = 0; c < l.length; c++) {
                l[c] = String.valueOf(modele.getValueAt(i, c));
            }
            lignes.add(l);
        }
        try {
            List<String> entetes = new ArrayList<>(java.util.Arrays.asList(COLONNES));
            ExcelExporter.exporter(entetes, lignes, -1, f);
            JOptionPane.showMessageDialog(this, "Liste exportée : " + f.getAbsolutePath()
                    + "\nGardez ce fichier confidentiel : il contient les codes d'accès.", "Export terminé",
                    JOptionPane.INFORMATION_MESSAGE);
        } catch (IOException e) {
            erreur(e);
        }
    }

    private void erreur(Exception e) {
        JOptionPane.showMessageDialog(this, "Erreur : " + e.getMessage(), "Erreur", JOptionPane.ERROR_MESSAGE);
    }
}
