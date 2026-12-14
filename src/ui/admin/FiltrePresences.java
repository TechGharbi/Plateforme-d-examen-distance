package ui.admin;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import model.Presence;

/**
 * Recherche et filtres (logique pure, sans Swing : testable seule). Les critères se combinent
 * par ET : une présence est acceptée si elle respecte TOUS les critères actifs.
 *
 *  - recherche : texte contenu dans le matricule OU dans le nom (casse ignorée) ;
 *  - module    : égalité, casse ignorée ;
 *  - statut    : Présent ou Absent ;
 *  - date      : jour de la date de connexion, au format du projet « jj/mm/aaaa »
 *                (les 10 premiers caractères de « jj/mm/aaaa hh:mm »).
 * Un critère à null (ou une recherche vide) signifie « Tous ».
 */
public final class FiltrePresences {

    private static final Pattern JOUR = Pattern.compile("\\d{2}/\\d{2}/\\d{4}");
    // STRICT : un jour impossible comme 31/02/2026 est refusé (le mode par défaut le « corrigerait » en 28/02)
    private static final DateTimeFormatter FORMAT_JOUR =
            DateTimeFormatter.ofPattern("dd/MM/uuuu").withResolverStyle(ResolverStyle.STRICT);

    private final String recherche;   // en minuscules, sans espaces autour ; "" si aucune
    private final String module;      // null = tous
    private final String statut;      // null = tous ; sinon STATUT_PRESENT ou STATUT_ABSENT
    private final String date;        // null = toutes ; sinon « jj/mm/aaaa »

    public FiltrePresences(String recherche, String module, String statut, String date) {
        this.recherche = recherche == null ? "" : recherche.trim().toLowerCase(Locale.ROOT);
        this.module = module;
        this.statut = statut;
        this.date = date;
    }

    /** @return true si au moins un critère est actif. */
    public boolean estActif() {
        return !recherche.isEmpty() || module != null || statut != null || date != null;
    }

    public boolean accepte(Presence p) {
        if (!recherche.isEmpty() && !contient(p.getMatricule()) && !contient(p.getNom())) {
            return false;
        }
        if (module != null && (p.getModule() == null || !module.equalsIgnoreCase(p.getModule().trim()))) {
            return false;
        }
        if (statut != null) {
            String s = p.getStatut() == null ? null : Presence.normaliserStatut(p.getStatut());
            if (!statut.equals(s)) {
                return false;
            }
        }
        if (date != null && !date.equals(jourDe(p))) {
            return false;
        }
        return true;
    }

    /** @return les présences acceptées, dans le même ordre que la liste d'origine. */
    public List<Presence> filtrer(List<Presence> presences) {
        List<Presence> resultat = new ArrayList<>();
        for (Presence p : presences) {
            if (accepte(p)) {
                resultat.add(p);
            }
        }
        return resultat;
    }

    private boolean contient(String champ) {
        return champ != null && champ.toLowerCase(Locale.ROOT).contains(recherche);
    }

    // ------------------------------------------------------------------
    // Extraction dynamique des valeurs proposées dans les listes de filtres
    // ------------------------------------------------------------------

    /** @return le jour « jj/mm/aaaa » de la présence, ou null si la date n'a pas le format du projet. */
    public static String jourDe(Presence p) {
        String texte = p.getDateHeure();
        if (texte == null) {
            return null;
        }
        texte = texte.trim();
        if (texte.length() >= 10 && JOUR.matcher(texte.substring(0, 10)).matches()) {
            return texte.substring(0, 10);
        }
        return null;
    }

    /** @return les modules présents dans les données, triés, sans doublon (« Java » et « java » comptent pour un). */
    public static List<String> modulesDistincts(List<Presence> presences) {
        Map<String, String> modules = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Presence p : presences) {
            if (p.getModule() != null && !p.getModule().trim().isEmpty()) {
                modules.putIfAbsent(p.getModule().trim(), p.getModule().trim());
            }
        }
        return new ArrayList<>(modules.values());
    }

    /** @return les jours présents dans les données, du plus récent au plus ancien. */
    public static List<String> joursDistincts(List<Presence> presences) {
        Map<LocalDate, String> jours = new TreeMap<>(Collections.reverseOrder());
        for (Presence p : presences) {
            String jour = jourDe(p);
            if (jour != null) {
                try {
                    jours.putIfAbsent(LocalDate.parse(jour, FORMAT_JOUR), jour);
                } catch (DateTimeParseException e) {
                    // date impossible (ex. 31/02/2026) : elle ne peut pas être proposée comme filtre
                }
            }
        }
        return new ArrayList<>(jours.values());
    }
}