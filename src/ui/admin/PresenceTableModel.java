package ui.admin;

import java.util.ArrayList;
import java.util.List;

import javax.swing.table.AbstractTableModel;

import model.Presence;

/**
 * Modèle du tableau : affiche directement une liste de Presence (pas de copie ligne par ligne
 * dans des Vector, ce qui reste rapide même avec des dizaines de milliers de présences).
 * L'ordre des lignes est celui de la liste fournie ; les cellules ne sont pas modifiables.
 */
final class PresenceTableModel extends AbstractTableModel {

    private static final long serialVersionUID = 1L;

    /** Titres des colonnes (identiques à ceux de l'export Excel). */
    static final String[] ENTETES = {"Matricule", "Nom", "Module", "Date et heure", "Statut"};

    private transient List<Presence> lignes = new ArrayList<>();

    /** À appeler dans l'EDT. */
    void setPresences(List<Presence> nouvelles) {
        lignes = nouvelles;
        fireTableDataChanged();
    }

    List<Presence> getPresences() {
        return lignes;
    }

    @Override
    public int getRowCount() {
        return lignes.size();
    }

    @Override
    public int getColumnCount() {
        return ENTETES.length;
    }

    @Override
    public String getColumnName(int colonne) {
        return ENTETES[colonne];
    }

    @Override
    public Object getValueAt(int ligne, int colonne) {
        Presence p = lignes.get(ligne);
        switch (colonne) {
            case 0: return p.getMatricule();
            case 1: return p.getNom();
            case 2: return p.getModule();
            case 3: return p.getDateHeure();
            default: return p.getStatut();
        }
    }
}