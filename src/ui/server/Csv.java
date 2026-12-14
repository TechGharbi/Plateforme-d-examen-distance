package ui.server;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** Lecture et écriture de fichiers CSV (séparateur « ; », UTF-8, guillemets pour les textes spéciaux). */
final class Csv {

    private Csv() { }

    /** Lit toutes les lignes. Le séparateur « ; » ou « , » est détecté sur la première ligne. */
    static List<String[]> lire(File fichier) throws IOException {
        String texte = new String(Files.readAllBytes(fichier.toPath()), StandardCharsets.UTF_8);
        if (texte.startsWith("\uFEFF")) {
            texte = texte.substring(1);
        }
        int finPremiere = texte.indexOf('\n');
        String premiere = finPremiere < 0 ? texte : texte.substring(0, finPremiere);
        char sep = compter(premiere, ';') >= compter(premiere, ',') ? ';' : ',';

        List<String[]> lignes = new ArrayList<>();
        List<String> champs = new ArrayList<>();
        StringBuilder courant = new StringBuilder();
        boolean guillemets = false;
        for (int i = 0; i < texte.length(); i++) {
            char c = texte.charAt(i);
            if (guillemets) {
                if (c == '"' && i + 1 < texte.length() && texte.charAt(i + 1) == '"') {
                    courant.append('"');
                    i++;
                } else if (c == '"') {
                    guillemets = false;
                } else {
                    courant.append(c);
                }
            } else if (c == '"') {
                guillemets = true;
            } else if (c == sep) {
                champs.add(courant.toString().trim());
                courant.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < texte.length() && texte.charAt(i + 1) == '\n') {
                    i++;
                }
                champs.add(courant.toString().trim());
                courant.setLength(0);
                ajouter(lignes, champs);
                champs = new ArrayList<>();
            } else {
                courant.append(c);
            }
        }
        champs.add(courant.toString().trim());
        ajouter(lignes, champs);
        return lignes;
    }

    private static void ajouter(List<String[]> lignes, List<String> champs) {
        boolean vide = true;
        for (String c : champs) {
            if (!c.isEmpty()) {
                vide = false;
            }
        }
        if (!vide) {
            lignes.add(champs.toArray(new String[0]));
        }
    }

    private static int compter(String texte, char c) {
        int n = 0;
        for (int i = 0; i < texte.length(); i++) {
            if (texte.charAt(i) == c) {
                n++;
            }
        }
        return n;
    }

    /** Écrit un fichier lisible par Excel (UTF-8 avec BOM, séparateur « ; »). */
    static void ecrire(File fichier, List<String[]> lignes) throws IOException {
        StringBuilder sb = new StringBuilder("\uFEFF");
        for (String[] ligne : lignes) {
            for (int i = 0; i < ligne.length; i++) {
                if (i > 0) {
                    sb.append(';');
                }
                String v = ligne[i] == null ? "" : ligne[i];
                if (v.contains(";") || v.contains("\"") || v.contains("\n")) {
                    v = '"' + v.replace("\"", "\"\"") + '"';
                }
                sb.append(v);
            }
            sb.append("\r\n");
        }
        Files.write(fichier.toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
    }
}
