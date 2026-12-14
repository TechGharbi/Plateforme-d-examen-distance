package model;

import java.util.Locale;

/** Le résultat d'un étudiant à un examen. */
public final class Resultat {

    private final String examen;
    private final String dateHeure;
    private final String matricule;
    private final String nom;
    private final int score;
    private final int maximum;
    private final int bonnes;
    private final int nbQuestions;
    private final int dureeSec;

    public Resultat(String examen, String dateHeure, String matricule, String nom,
                    int score, int maximum, int bonnes, int nbQuestions, int dureeSec) {
        this.examen = examen;
        this.dateHeure = dateHeure;
        this.matricule = matricule;
        this.nom = nom;
        this.score = score;
        this.maximum = maximum;
        this.bonnes = bonnes;
        this.nbQuestions = nbQuestions;
        this.dureeSec = dureeSec;
    }

    public String getExamen() { return examen; }
    public String getDateHeure() { return dateHeure; }
    public String getMatricule() { return matricule; }
    public String getNom() { return nom; }
    public int getScore() { return score; }
    public int getMaximum() { return maximum; }
    public int getBonnes() { return bonnes; }
    public int getNbQuestions() { return nbQuestions; }
    public int getDureeSec() { return dureeSec; }

    /** @return la note sur 20 (0 si l'examen n'a aucun point). */
    public double noteSur20() {
        return maximum == 0 ? 0.0 : score * 20.0 / maximum;
    }

    public String noteTexte() {
        return String.format(Locale.FRANCE, "%.1f", noteSur20());
    }
}
