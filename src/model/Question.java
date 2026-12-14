package model;

/** Une question à choix multiple (2 à 4 options, une seule bonne réponse). */
public final class Question {

    public static final int NB_OPTIONS = 4;

    private final String enonce;
    private final String[] options;   // toujours NB_OPTIONS cases ; une option vide = non utilisée
    private final int bonne;          // 0 = A ... 3 = D
    private final int points;

    public Question(String enonce, String[] options, int bonne, int points) {
        this.enonce = enonce;
        this.options = new String[NB_OPTIONS];
        for (int i = 0; i < NB_OPTIONS; i++) {
            this.options[i] = i < options.length && options[i] != null ? options[i] : "";
        }
        this.bonne = bonne;
        this.points = points;
    }

    public String getEnonce() { return enonce; }
    public String getOption(int i) { return options[i]; }
    public int getBonne() { return bonne; }
    public int getPoints() { return points; }

    /** @return null si la question est correcte, sinon la raison du refus. */
    public String verifier() {
        if (enonce.trim().isEmpty()) {
            return "l'énoncé est vide";
        }
        int remplies = 0;
        for (String o : options) {
            if (!o.trim().isEmpty()) {
                remplies++;
            }
        }
        if (remplies < 2) {
            return "il faut au moins 2 options";
        }
        if (bonne < 0 || bonne >= NB_OPTIONS || options[bonne].trim().isEmpty()) {
            return "la bonne réponse doit être une option remplie (A à D)";
        }
        if (points < 1 || points > 100) {
            return "les points doivent être entre 1 et 100";
        }
        return null;
    }
}
