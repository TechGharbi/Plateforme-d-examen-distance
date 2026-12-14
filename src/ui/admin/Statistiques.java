package ui.admin;

import java.util.List;
import java.util.Locale;

import model.Presence;

/**
 * Statistiques d'une liste de présences (calcul pur, sans Swing : testable seul).
 *
 * Taux de présence = (nombre de Présents / nombre total de présences) x 100.
 * Si la liste est vide, le taux vaut 0 : il n'y a jamais de division par zéro.
 *
 * Le statut est lu avec Presence.normaliserStatut(), la même règle que le reste du projet :
 * une ligne modifiée à la main (« present », « P »...) est donc comptée correctement.
 * Une présence dont le statut n'est ni Présent ni Absent compte dans le total seulement.
 */
public final class Statistiques {

    private final int total;
    private final int presents;
    private final int absents;

    private Statistiques(int total, int presents, int absents) {
        this.total = total;
        this.presents = presents;
        this.absents = absents;
    }

    public static Statistiques calculer(List<Presence> presences) {
        int presents = 0;
        int absents = 0;
        for (Presence p : presences) {
            String statut = p.getStatut() == null ? null : Presence.normaliserStatut(p.getStatut());
            if (Presence.STATUT_PRESENT.equals(statut)) {
                presents++;
            } else if (Presence.STATUT_ABSENT.equals(statut)) {
                absents++;
            }
        }
        return new Statistiques(presences.size(), presents, absents);
    }

    public int getTotal() {
        return total;
    }

    public int getPresents() {
        return presents;
    }

    public int getAbsents() {
        return absents;
    }

    /** @return le taux de présence en pourcentage (0 si aucune présence). */
    public double getTaux() {
        return total == 0 ? 0.0 : presents * 100.0 / total;
    }

    /** @return le taux au format français, par exemple « 66,7 % ». */
    public String tauxFormate() {
        return String.format(Locale.FRANCE, "%.1f %%", getTaux());
    }
}