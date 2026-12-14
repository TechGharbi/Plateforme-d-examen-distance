package server;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import common.Protocole;
import model.Etudiant;
import model.ExamenDef;
import model.Question;
import model.Resultat;

/**
 * Un examen en cours : les questions figées au démarrage, les réponses de chaque étudiant,
 * et la correction à la fin. Toutes les méthodes sont synchronized.
 */
final class SessionExamen {

    private static final DateTimeFormatter FORMAT_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final ExamenDef examen;
    private final long debutMs = System.currentTimeMillis();
    private final String dateTexte = LocalDateTime.now().format(FORMAT_DATE);
    private final Map<String, Etudiant> etudiants = new LinkedHashMap<>();
    private final Map<String, int[]> reponses = new LinkedHashMap<>();
    private final Map<String, Long> envoiDefinitifMs = new LinkedHashMap<>();
    private final java.util.Set<String> dejaNotes = new java.util.HashSet<>();   // déjà corrigés (envoi définitif)

    SessionExamen(ExamenDef examen) {
        this.examen = examen;
    }

    private static String cle(String matricule) {
        return matricule.toLowerCase(Locale.ROOT);
    }

    /** Un étudiant authentifié participe à l'examen (même s'il ne répond à rien : il aura 0). */
    synchronized void inscrire(Etudiant e) {
        String k = cle(e.getMatricule());
        if (!reponses.containsKey(k)) {
            int[] vide = new int[examen.getQuestions().size()];
            Arrays.fill(vide, -1);
            reponses.put(k, vide);
            etudiants.put(k, e);
        }
    }

    /** @return null si OK, sinon la raison du refus. */
    synchronized String enregistrer(Etudiant e, int[] valeurs, boolean definitif) {
        inscrire(e);
        String k = cle(e.getMatricule());
        if (envoiDefinitifMs.containsKey(k)) {
            return "Vos réponses ont déjà été envoyées définitivement.";
        }
        if (valeurs.length != examen.getQuestions().size()) {
            return "Nombre de réponses incorrect.";
        }
        int[] copie = new int[valeurs.length];
        for (int i = 0; i < valeurs.length; i++) {
            copie[i] = valeurs[i] >= 0 && valeurs[i] < Question.NB_OPTIONS ? valeurs[i] : -1;
        }
        reponses.put(k, copie);
        if (definitif) {
            envoiDefinitifMs.put(k, System.currentTimeMillis());
        }
        return null;
    }

    /** Lignes à envoyer à un poste : questions SANS la bonne réponse + réponses déjà données. */
    synchronized List<String> lignes(Etudiant e) {
        inscrire(e);
        List<String> lignes = new ArrayList<>();
        List<Question> qs = examen.getQuestions();
        lignes.add(Protocole.PREFIXE_EXAM_QCM + Protocole.champ(examen.getTitre()) + "|" + qs.size());
        for (int i = 0; i < qs.size(); i++) {
            Question q = qs.get(i);
            lignes.add(Protocole.PREFIXE_EXAM_Q + i + "|" + q.getPoints() + "|" + Protocole.champ(q.getEnonce())
                    + "|" + Protocole.champ(q.getOption(0)) + "|" + Protocole.champ(q.getOption(1))
                    + "|" + Protocole.champ(q.getOption(2)) + "|" + Protocole.champ(q.getOption(3)));
        }
        StringBuilder sauvees = new StringBuilder();
        int[] rep = reponses.get(cle(e.getMatricule()));
        for (int i = 0; i < rep.length; i++) {
            sauvees.append(i == 0 ? "" : ",").append(rep[i]);
        }
        lignes.add(Protocole.PREFIXE_EXAM_QFIN + sauvees + "|" + (envoiDefinitifMs.containsKey(cle(e.getMatricule())) ? 1 : 0));
        return lignes;
    }

    /**
     * Corrige UN étudiant tout de suite (il vient d'envoyer ses réponses définitivement).
     * Il ne sera plus corrigé à la fin de l'examen (pas de doublon).
     */
    synchronized Resultat noterUn(Etudiant e) {
        String k = cle(e.getMatricule());
        Resultat r = calculer(k, System.currentTimeMillis());
        dejaNotes.add(k);
        return r;
    }

    /** Corrige les participants PAS encore corrigés (ceux qui n'ont pas envoyé leurs réponses à temps). */
    synchronized List<Resultat> noter() {
        long maintenant = System.currentTimeMillis();
        List<Resultat> resultats = new ArrayList<>();
        for (String k : reponses.keySet()) {
            if (dejaNotes.add(k)) {
                resultats.add(calculer(k, maintenant));
            }
        }
        return resultats;
    }

    private Resultat calculer(String k, long maintenant) {
        List<Question> qs = examen.getQuestions();
        Etudiant e = etudiants.get(k);
        int[] rep = reponses.get(k);
        int score = 0;
        int bonnes = 0;
        for (int i = 0; i < qs.size(); i++) {
            if (rep[i] == qs.get(i).getBonne()) {
                score += qs.get(i).getPoints();
                bonnes++;
            }
        }
        Long fin = envoiDefinitifMs.get(k);
        int duree = (int) (((fin != null ? fin : maintenant) - debutMs) / 1000);
        return new Resultat(examen.getTitre(), dateTexte, e.getMatricule(), e.nomComplet(),
                score, examen.pointsTotal(), bonnes, qs.size(), Math.max(0, duree));
    }

    String getTitre() {
        return examen.getTitre();
    }
}
