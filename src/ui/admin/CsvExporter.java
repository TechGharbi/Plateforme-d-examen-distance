package ui.admin;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.List;

import model.Presence;

/**
 * Exportation CSV (sans Swing : testable seule). Ne lit ni n'écrit jamais presences.txt.
 *
 * Format :
 *  - encodage UTF-8, avec une marque BOM au début : Excel reconnaît ainsi les accents ;
 *  - séparateur « , » ; fin de ligne CRLF ; première ligne = en-têtes des colonnes ;
 *  - règle RFC 4180 : un champ qui contient une virgule, un guillemet ou un retour à la ligne
 *    est placé entre guillemets, et chaque guillemet interne est doublé ;
 *  - protection contre l'injection de formules : un champ qui commence par = + - @ (ou une
 *    tabulation / un retour chariot) est précédé d'une apostrophe, pour qu'un tableur ne
 *    l'exécute pas comme une formule. Le texte saisi par les étudiants n'est pas de confiance.
 */
public final class CsvExporter {

    /** Colonnes du tableau, dans l'ordre. */
    public static final String[] ENTETES = {"Matricule", "Nom", "Module", "Date et heure", "Statut"};

    private static final char SEPARATEUR = ',';
    private static final String FIN_DE_LIGNE = "\r\n";
    private static final boolean NEUTRALISER_FORMULES = true;

    private CsvExporter() {
    }

    /**
     * Écrit un fichier CSV : la ligne d'en-têtes puis une ligne par présence (zéro présence =
     * seulement les en-têtes). Le flux est fermé dans tous les cas.
     */
    public static void exporter(List<Presence> presences, File fichier) throws IOException {
        try (Writer ecriture = new BufferedWriter(
                new OutputStreamWriter(new FileOutputStream(fichier), StandardCharsets.UTF_8))) {
            ecriture.write('\uFEFF');                       // BOM UTF-8
            ecriture.write(ligne(ENTETES));
            for (Presence p : presences) {
                ecriture.write(ligne(p.getMatricule(), p.getNom(), p.getModule(), p.getDateHeure(), p.getStatut()));
            }
        }
    }

    /** @return une ligne CSV complète (avec sa fin de ligne). */
    static String ligne(String... champs) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < champs.length; i++) {
            if (i > 0) {
                sb.append(SEPARATEUR);
            }
            sb.append(champ(champs[i]));
        }
        return sb.append(FIN_DE_LIGNE).toString();
    }

    /** @return le champ prêt à être écrit (protégé et éventuellement entre guillemets). */
    static String champ(String valeur) {
        String texte = valeur == null ? "" : valeur;
        if (NEUTRALISER_FORMULES && !texte.isEmpty() && "=+-@\t\r".indexOf(texte.charAt(0)) >= 0) {
            texte = "'" + texte;
        }
        boolean aProteger = texte.indexOf(SEPARATEUR) >= 0 || texte.indexOf('"') >= 0
                || texte.indexOf('\n') >= 0 || texte.indexOf('\r') >= 0;
        if (aProteger) {
            return "\"" + texte.replace("\"", "\"\"") + "\"";
        }
        return texte;
    }
}