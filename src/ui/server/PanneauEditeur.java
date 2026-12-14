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
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;

import model.ExamenDef;
import model.Question;
import storage.Database;

/**
 * Éditeur de l'examen : titre, durée par défaut et questions à choix multiple (2 à 4 options,
 * une bonne réponse, des points). Les cellules du tableau se modifient directement.
 * « Enregistrer » écrit dans la base : ce qui est enregistré est envoyé aux étudiants au
 * prochain démarrage de l'examen (un examen déjà en cours n'est pas modifié).
 */
final class PanneauEditeur extends JPanel {

    private static final long serialVersionUID = 1L;
    private static final Color TEXTE = new Color(0x263238);
    private static final Color BORDURE = new Color(0xD5DDE6);
    private static final String[] COLONNES = {"Énoncé", "A", "B", "C", "D", "Bonne (A-D)", "Points"};
    private static final int COL_BONNE = 5;
    private static final int COL_POINTS = 6;

    private final transient Database base;
    private final transient java.util.function.IntConsumer apresEnregistrement;
    private final JTextField champTitre = new JTextField();
    private final JSpinner champDuree = new JSpinner(new SpinnerNumberModel(60, 1, 600, 5));
    private final DefaultTableModel modele = new DefaultTableModel(COLONNES, 0);
    private final JTable tableau = new JTable(modele);
    private final JLabel lblInfo = new JLabel(" ");
    private boolean modifie = false;       // modifications pas encore enregistrées dans la base
    private boolean chargement = false;    // true pendant le remplissage depuis la base

    /** @param apresEnregistrement appelé avec la durée (minutes) après un enregistrement réussi */
    PanneauEditeur(Database base, java.util.function.IntConsumer apresEnregistrement) {
        super(new BorderLayout(0, 10));
        this.base = base;
        this.apresEnregistrement = apresEnregistrement;
        setOpaque(false);
        setBorder(new EmptyBorder(14, 20, 10, 20));

        ProfesseurFrame.Carte carte = new ProfesseurFrame.Carte(new BorderLayout(0, 10));
        JPanel entete = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        entete.setOpaque(false);
        entete.add(etiquette("Titre de l'examen :"));
        champTitre.setPreferredSize(new Dimension(300, 32));
        champTitre.setFont(ProfesseurFrame.police(Font.PLAIN, 13f));
        entete.add(champTitre);
        entete.add(etiquette("Durée (minutes) :"));
        champDuree.setPreferredSize(new Dimension(80, 32));
        entete.add(champDuree);
        entete.add(bouton("Enregistrer l'examen", new Color(0xEF6C00), () -> enregistrer(true)));
        carte.add(entete, BorderLayout.NORTH);
        modele.addTableModelListener(e -> {
            if (!chargement) {
                modifie = true;
            }
        });
        champTitre.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                if (!chargement) {
                    modifie = true;
                }
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                insertUpdate(e);
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                insertUpdate(e);
            }
        });
        champDuree.addChangeListener(e -> {
            if (!chargement) {
                modifie = true;
            }
        });

        tableau.setRowHeight(30);
        tableau.setFont(ProfesseurFrame.police(Font.PLAIN, 13f));
        tableau.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tableau.setFillsViewportHeight(true);
        tableau.setShowGrid(true);
        tableau.setGridColor(new Color(0xE8ECF1));
        tableau.getTableHeader().setReorderingAllowed(false);
        tableau.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        int[] largeurs = {330, 130, 130, 130, 130, 90, 60};
        for (int i = 0; i < largeurs.length; i++) {
            tableau.getColumnModel().getColumn(i).setPreferredWidth(largeurs[i]);
        }
        DefaultTableCellRenderer centre = new DefaultTableCellRenderer();
        centre.setHorizontalAlignment(javax.swing.SwingConstants.CENTER);
        tableau.getColumnModel().getColumn(COL_BONNE).setCellRenderer(centre);
        tableau.getColumnModel().getColumn(COL_POINTS).setCellRenderer(centre);
        JScrollPane defile = new JScrollPane(tableau);
        defile.setBorder(BorderFactory.createLineBorder(BORDURE));
        defile.getViewport().setBackground(Color.WHITE);
        carte.add(defile, BorderLayout.CENTER);

        JPanel boutons = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        boutons.setOpaque(false);
        boutons.add(bouton("Ajouter une question", new Color(0x2E7D32), this::ajouter));
        boutons.add(bouton("Supprimer", new Color(0xC62828), this::supprimer));
        boutons.add(bouton("Monter", new Color(0x607D8B), () -> deplacer(-1)));
        boutons.add(bouton("Descendre", new Color(0x607D8B), () -> deplacer(1)));
        boutons.add(bouton("Importer CSV", new Color(0x2B6CB0), this::importer));
        boutons.add(bouton("Exporter CSV", new Color(0x2B6CB0), this::exporter));
        JPanel bas = new JPanel(new BorderLayout());
        bas.setOpaque(false);
        bas.add(boutons, BorderLayout.CENTER);
        lblInfo.setFont(ProfesseurFrame.police(Font.PLAIN, 12f));
        lblInfo.setForeground(new Color(0x78909C));
        bas.add(lblInfo, BorderLayout.SOUTH);
        carte.add(bas, BorderLayout.SOUTH);
        add(carte, BorderLayout.CENTER);

        JLabel aide = new JLabel("Double-cliquez une cellule pour la modifier. Laissez une option vide si elle n'est pas utilisée. "
                + "CSV : énoncé;A;B;C;D;bonne;points.");
        aide.setFont(ProfesseurFrame.police(Font.PLAIN, 12f));
        aide.setForeground(new Color(0x78909C));
        add(aide, BorderLayout.SOUTH);
        charger();
    }

    private static JLabel etiquette(String texte) {
        JLabel l = new JLabel(texte);
        l.setFont(ProfesseurFrame.police(Font.BOLD, 13f));
        l.setForeground(TEXTE);
        return l;
    }

    private static ProfesseurFrame.Bouton bouton(String texte, Color couleur, Runnable action) {
        ProfesseurFrame.Bouton b = new ProfesseurFrame.Bouton(texte, couleur);
        b.setPreferredSize(new Dimension(texte.length() > 16 ? 160 : texte.length() > 10 ? 130 : 100, 34));
        b.addActionListener(e -> action.run());
        return b;
    }

    // ------------------------------------------------------------------

    private void charger() {
        chargement = true;
        try {
            ExamenDef def = base.examen();
            champTitre.setText(def.getTitre());
            champDuree.setValue(def.getDureeMin());
            modele.setRowCount(0);
            for (Question q : def.getQuestions()) {
                modele.addRow(new Object[] {q.getEnonce(), q.getOption(0), q.getOption(1), q.getOption(2),
                    q.getOption(3), String.valueOf((char) ('A' + q.getBonne())), q.getPoints()});
            }
            majInfo();
        } catch (SQLException e) {
            erreur(e);
        } finally {
            chargement = false;
            modifie = false;
        }
    }

    /** @return true si l'examen affiché a des modifications non enregistrées. */
    boolean estModifie() {
        arreterEdition();
        return modifie;
    }

    private void majInfo() {
        int points = 0;
        for (int i = 0; i < modele.getRowCount(); i++) {
            try {
                points += Integer.parseInt(String.valueOf(modele.getValueAt(i, COL_POINTS)).trim());
            } catch (NumberFormatException e) {
                // compté comme 0 : l'enregistrement signalera la ligne
            }
        }
        lblInfo.setText(modele.getRowCount() + " question(s), " + points + " point(s)");
    }

    private void arreterEdition() {
        if (tableau.isEditing()) {
            tableau.getCellEditor().stopCellEditing();
        }
    }

    private void ajouter() {
        arreterEdition();
        modele.addRow(new Object[] {"", "", "", "", "", "A", 1});
        int l = modele.getRowCount() - 1;
        tableau.setRowSelectionInterval(l, l);
        tableau.editCellAt(l, 0);
        tableau.scrollRectToVisible(tableau.getCellRect(l, 0, true));
        majInfo();
    }

    private void supprimer() {
        arreterEdition();
        int l = tableau.getSelectedRow();
        if (l >= 0) {
            modele.removeRow(l);
            majInfo();
        }
    }

    private void deplacer(int sens) {
        arreterEdition();
        int l = tableau.getSelectedRow();
        int cible = l + sens;
        if (l >= 0 && cible >= 0 && cible < modele.getRowCount()) {
            modele.moveRow(l, l, cible);
            tableau.setRowSelectionInterval(cible, cible);
        }
    }

    /** @return les questions du tableau, ou null (message affiché) si une ligne est incorrecte. */
    private List<Question> lireTableau() {
        arreterEdition();
        List<Question> liste = new ArrayList<>();
        for (int i = 0; i < modele.getRowCount(); i++) {
            String enonce = texte(i, 0);
            String[] options = {texte(i, 1), texte(i, 2), texte(i, 3), texte(i, 4)};
            String lettre = texte(i, COL_BONNE).toUpperCase();
            int bonne = lettre.length() == 1 ? lettre.charAt(0) - 'A' : -1;
            int points;
            try {
                points = Integer.parseInt(texte(i, COL_POINTS));
            } catch (NumberFormatException e) {
                points = 0;
            }
            Question q = new Question(enonce, options, bonne, points);
            String probleme = q.verifier();
            if (probleme != null) {
                JOptionPane.showMessageDialog(this, "Question " + (i + 1) + " : " + probleme + ".",
                        "Examen incorrect", JOptionPane.WARNING_MESSAGE);
                tableau.setRowSelectionInterval(i, i);
                return null;
            }
            liste.add(q);
        }
        return liste;
    }

    private String texte(int ligne, int colonne) {
        Object v = modele.getValueAt(ligne, colonne);
        return v == null ? "" : v.toString().trim();
    }

    /**
     * Valide puis écrit l'examen dans la base.
     * @param avecMessage true pour afficher la confirmation
     * @return true si l'examen est enregistré
     */
    boolean enregistrer(boolean avecMessage) {
        String titre = champTitre.getText().trim();
        if (titre.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Donnez un titre à l'examen.", "Titre manquant",
                    JOptionPane.WARNING_MESSAGE);
            return false;
        }
        List<Question> questions = lireTableau();
        if (questions == null) {
            return false;
        }
        int duree = (Integer) champDuree.getValue();
        try {
            base.sauverExamen(new ExamenDef(titre, duree, questions));
            modifie = false;
            majInfo();
            apresEnregistrement.accept(duree);
            if (avecMessage) {
                JOptionPane.showMessageDialog(this, "Examen enregistré : " + questions.size() + " question(s).\n"
                        + "Il sera envoyé aux étudiants au prochain démarrage de l'examen.", "Enregistré",
                        JOptionPane.INFORMATION_MESSAGE);
            }
            return true;
        } catch (SQLException e) {
            erreur(e);
            return false;
        }
    }

    private void importer() {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Importer des questions (CSV)");
        fc.setFileFilter(new FileNameExtensionFilter("Fichiers CSV (*.csv)", "csv"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        int ajoutees = 0;
        int ignorees = 0;
        try {
            for (String[] c : Csv.lire(fc.getSelectedFile())) {
                if (c.length > 0 && c[0].toLowerCase().startsWith("énoncé") || c.length > 0 && c[0].equalsIgnoreCase("enonce")) {
                    continue;   // en-tête
                }
                if (c.length < 7) {
                    ignorees++;
                    continue;
                }
                modele.addRow(new Object[] {c[0], c[1], c[2], c[3], c[4], c[5].toUpperCase(), c[6]});
                ajoutees++;
            }
        } catch (IOException e) {
            erreur(e);
            return;
        }
        majInfo();
        JOptionPane.showMessageDialog(this, ajoutees + " question(s) ajoutée(s), " + ignorees
                + " ligne(s) ignorée(s).\nCliquez sur « Enregistrer l'examen » pour valider.", "Import terminé",
                JOptionPane.INFORMATION_MESSAGE);
    }

    private void exporter() {
        arreterEdition();
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Exporter les questions (CSV)");
        fc.setSelectedFile(new File("questions.csv"));
        fc.setFileFilter(new FileNameExtensionFilter("Fichiers CSV (*.csv)", "csv"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File f = fc.getSelectedFile();
        if (!f.getName().toLowerCase().endsWith(".csv")) {
            f = new File(f.getParentFile(), f.getName() + ".csv");
        }
        List<String[]> lignes = new ArrayList<>();
        lignes.add(new String[] {"Énoncé", "A", "B", "C", "D", "Bonne", "Points"});
        for (int i = 0; i < modele.getRowCount(); i++) {
            String[] l = new String[COLONNES.length];
            for (int c = 0; c < l.length; c++) {
                l[c] = texte(i, c);
            }
            lignes.add(l);
        }
        try {
            Csv.ecrire(f, lignes);
            JOptionPane.showMessageDialog(this, "Questions exportées : " + f.getAbsolutePath(), "Export terminé",
                    JOptionPane.INFORMATION_MESSAGE);
        } catch (IOException e) {
            erreur(e);
        }
    }

    private void erreur(Exception e) {
        JOptionPane.showMessageDialog(this, "Erreur : " + e.getMessage(), "Erreur", JOptionPane.ERROR_MESSAGE);
    }

}
