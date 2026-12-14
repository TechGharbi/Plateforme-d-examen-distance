package ui.admin;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Export réel au format Excel (.xlsx) sans bibliothèque externe.
 * Un .xlsx est une archive ZIP contenant du XML : on l'écrit directement.
 * Fonctions : en-tête coloré et figé, filtre automatique, largeurs de colonnes,
 * lignes Présent (vert) / Absent (orange), matricule conservé en texte (pas de 2,1E+09).
 */
public final class ExcelExporter {

    private ExcelExporter() { }

    /**
     * @param entetes titres des colonnes
     * @param lignes  données (chaque ligne = un tableau de textes)
     * @param colStatut index de la colonne « Statut » pour la couleur (-1 = aucune)
     */
    public static void exporter(List<String> entetes, List<String[]> lignes, int colStatut, File fichier)
            throws IOException {
        File tmp = new File(fichier.getParentFile(), fichier.getName() + ".tmp");
        try (OutputStream out = Files.newOutputStream(tmp.toPath());
             ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            ajouter(zip, "[Content_Types].xml", CONTENT_TYPES);
            ajouter(zip, "_rels/.rels", RELS);
            ajouter(zip, "xl/workbook.xml", WORKBOOK);
            ajouter(zip, "xl/_rels/workbook.xml.rels", WORKBOOK_RELS);
            ajouter(zip, "xl/styles.xml", STYLES);
            ajouter(zip, "xl/worksheets/sheet1.xml", feuille(entetes, lignes, colStatut));
        }
        Files.move(tmp.toPath(), fichier.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    private static void ajouter(ZipOutputStream zip, String nom, String contenu) throws IOException {
        zip.putNextEntry(new ZipEntry(nom));
        zip.write(contenu.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static String feuille(List<String> entetes, List<String[]> lignes, int colStatut) {
        int nbCol = entetes.size();
        int[] largeur = new int[nbCol];
        for (int c = 0; c < nbCol; c++) {
            largeur[c] = entetes.get(c).length();
        }
        for (String[] l : lignes) {
            for (int c = 0; c < nbCol && c < l.length; c++) {
                largeur[c] = Math.max(largeur[c], l[c] == null ? 0 : l[c].length());
            }
        }
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
          .append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">")
          .append("<sheetViews><sheetView workbookViewId=\"0\" showGridLines=\"0\">")
          .append("<pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/>")
          .append("</sheetView></sheetViews><cols>");
        for (int c = 0; c < nbCol; c++) {
            sb.append("<col min=\"").append(c + 1).append("\" max=\"").append(c + 1)
              .append("\" width=\"").append(Math.min(60, Math.max(12, largeur[c] + 4)))
              .append("\" customWidth=\"1\"/>");
        }
        sb.append("</cols><sheetData>");

        sb.append("<row r=\"1\" ht=\"24\" customHeight=\"1\">");
        for (int c = 0; c < nbCol; c++) {
            cellule(sb, c, 1, entetes.get(c), 1);
        }
        sb.append("</row>");

        int r = 2;
        for (String[] l : lignes) {
            sb.append("<row r=\"").append(r).append("\">");
            boolean paire = (r % 2 == 0);
            for (int c = 0; c < nbCol; c++) {
                String v = c < l.length && l[c] != null ? l[c] : "";
                int style = paire ? 2 : 3;
                if (c == colStatut) {
                    String n = v.toLowerCase(java.util.Locale.ROOT);
                    if (n.startsWith("pr")) {
                        style = 4;       // Présent : vert
                    } else if (n.startsWith("abs")) {
                        style = 5;       // Absent : orange
                    }
                }
                cellule(sb, c, r, v, style);
            }
            sb.append("</row>");
            r++;
        }
        sb.append("</sheetData>");
        sb.append("<autoFilter ref=\"A1:").append(colonne(nbCol - 1)).append(Math.max(1, r - 1)).append("\"/>");
        sb.append("<pageMargins left=\"0.7\" right=\"0.7\" top=\"0.75\" bottom=\"0.75\" header=\"0.3\" footer=\"0.3\"/>");
        sb.append("<pageSetup orientation=\"landscape\" fitToHeight=\"0\"/>");
        sb.append("</worksheet>");
        return sb.toString();
    }

    /** Toutes les valeurs sont écrites en texte en ligne : le matricule reste intact. */
    private static void cellule(StringBuilder sb, int col, int ligne, String texte, int style) {
        sb.append("<c r=\"").append(colonne(col)).append(ligne).append("\" s=\"").append(style)
          .append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
          .append(echapper(texte)).append("</t></is></c>");
    }

    private static String colonne(int index) {
        StringBuilder s = new StringBuilder();
        int n = index;
        do {
            s.insert(0, (char) ('A' + n % 26));
            n = n / 26 - 1;
        } while (n >= 0);
        return s.toString();
    }

    private static String echapper(String t) {
        StringBuilder sb = new StringBuilder(t.length() + 8);
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            switch (ch) {
                case '&': sb.append("&amp;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '"': sb.append("&quot;"); break;
                default:
                    if (ch >= 0x20 || ch == '\t' || ch == '\n' || ch == '\r') {
                        sb.append(ch);
                    }
            }
        }
        return sb.toString();
    }

    public static List<String> entetesParDefaut() {
        List<String> l = new ArrayList<>();
        l.add("Matricule"); l.add("Nom"); l.add("Module"); l.add("Date et heure"); l.add("Statut");
        return l;
    }

    private static final String CONTENT_TYPES =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
      + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
      + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
      + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
      + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>"
      + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
      + "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>"
      + "</Types>";

    private static final String RELS =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
      + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
      + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>"
      + "</Relationships>";

    private static final String WORKBOOK =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
      + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" "
      + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
      + "<sheets><sheet name=\"Présences\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>";

    private static final String WORKBOOK_RELS =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
      + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
      + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>"
      + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
      + "</Relationships>";

    // 0 défaut | 1 en-tête | 2 ligne blanche | 3 ligne grise | 4 Présent vert | 5 Absent orange
    private static final String STYLES =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
      + "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
      + "<fonts count=\"4\">"
      + "<font><sz val=\"11\"/><name val=\"Calibri\"/></font>"
      + "<font><b/><sz val=\"11\"/><color rgb=\"FFFFFFFF\"/><name val=\"Calibri\"/></font>"
      + "<font><b/><sz val=\"11\"/><color rgb=\"FF2E7D32\"/><name val=\"Calibri\"/></font>"
      + "<font><b/><sz val=\"11\"/><color rgb=\"FFEF6C00\"/><name val=\"Calibri\"/></font>"
      + "</fonts>"
      + "<fills count=\"5\">"
      + "<fill><patternFill patternType=\"none\"/></fill>"
      + "<fill><patternFill patternType=\"gray125\"/></fill>"
      + "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF15325B\"/></patternFill></fill>"
      + "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFF7F9FC\"/></patternFill></fill>"
      + "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFFFFFFF\"/></patternFill></fill>"
      + "</fills>"
      + "<borders count=\"2\"><border><left/><right/><top/><bottom/><diagonal/></border>"
      + "<border><left style=\"thin\"><color rgb=\"FFD5DDE6\"/></left><right style=\"thin\"><color rgb=\"FFD5DDE6\"/></right>"
      + "<top style=\"thin\"><color rgb=\"FFD5DDE6\"/></top><bottom style=\"thin\"><color rgb=\"FFD5DDE6\"/></bottom><diagonal/></border></borders>"
      + "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
      + "<cellXfs count=\"6\">"
      + "<xf numFmtId=\"49\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>"
      + "<xf numFmtId=\"49\" fontId=\"1\" fillId=\"2\" borderId=\"1\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment vertical=\"center\"/></xf>"
      + "<xf numFmtId=\"49\" fontId=\"0\" fillId=\"4\" borderId=\"1\" xfId=\"0\" applyFill=\"1\" applyBorder=\"1\" applyNumberFormat=\"1\"/>"
      + "<xf numFmtId=\"49\" fontId=\"0\" fillId=\"3\" borderId=\"1\" xfId=\"0\" applyFill=\"1\" applyBorder=\"1\" applyNumberFormat=\"1\"/>"
      + "<xf numFmtId=\"49\" fontId=\"2\" fillId=\"4\" borderId=\"1\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyNumberFormat=\"1\"/>"
      + "<xf numFmtId=\"49\" fontId=\"3\" fillId=\"4\" borderId=\"1\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyNumberFormat=\"1\"/>"
      + "</cellXfs>"
      + "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles>"
      + "</styleSheet>";
}
