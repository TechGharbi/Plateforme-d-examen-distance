package model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** L'examen préparé par le professeur : titre, durée par défaut et questions. */
public final class ExamenDef {

    private final String titre;
    private final int dureeMin;
    private final List<Question> questions;

    public ExamenDef(String titre, int dureeMin, List<Question> questions) {
        this.titre = titre;
        this.dureeMin = dureeMin;
        this.questions = Collections.unmodifiableList(new ArrayList<>(questions));
    }

    public String getTitre() { return titre; }
    public int getDureeMin() { return dureeMin; }
    public List<Question> getQuestions() { return questions; }

    public int pointsTotal() {
        int total = 0;
        for (Question q : questions) {
            total += q.getPoints();
        }
        return total;
    }
}
