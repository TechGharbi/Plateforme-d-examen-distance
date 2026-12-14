package model;

/**
 * Représente la présence d'un étudiant à un poste d'examen.
 *
 * Cette classe sert aussi de "traducteur" pour le réseau : elle sait se transformer
 * en une ligne de texte (versProtocole) et se reconstruire à partir de cette ligne
 * (depuisProtocole), ce qui évite d'ajouter une classe supplémentaire.
 */
public class Presence {

    // \u00e9 = é (écrit en Unicode pour éviter tout problème d'encodage du fichier source)
    public static final String STATUT_PRESENT = "Pr\u00e9sent";
    public static final String STATUT_ABSENT = "Absent";

    private String matricule;
    private String nom;
    private String module;
    private String dateHeure;
    private String statut;

    // ---------- Constructeur ----------
    public Presence(String matricule, String nom, String module, String dateHeure, String statut) {
        this.matricule = matricule;
        this.nom = nom;
        this.module = module;
        this.dateHeure = dateHeure;
        this.statut = statut;
    }

    // ---------- Getters / Setters ----------
    public String getMatricule() { return matricule; }
    public void setMatricule(String matricule) { this.matricule = matricule; }

    public String getNom() { return nom; }
    public void setNom(String nom) { this.nom = nom; }

    public String getModule() { return module; }
    public void setModule(String module) { this.module = module; }

    public String getDateHeure() { return dateHeure; }
    public void setDateHeure(String dateHeure) { this.dateHeure = dateHeure; }

    public String getStatut() { return statut; }
    public void setStatut(String statut) { this.statut = statut; }

    /** Format utilisé pour l'affichage console ET pour une ligne du fichier presences.txt. */
    @Override
    public String toString() {
        return "Matricule : " + matricule
                + " | Nom : " + nom
                + " | Module : " + module
                + " | Date : " + dateHeure
                + " | Statut : " + statut;
    }

    // ---------- Protocole réseau : une présence = une ligne de texte ----------

    /** Transforme la présence en ligne "matricule|nom|module|date|statut". */
    public String versProtocole() {
        return nettoyer(matricule) + "|" + nettoyer(nom) + "|" + nettoyer(module)
                + "|" + nettoyer(dateHeure) + "|" + nettoyer(statut);
    }

    /**
     * Reconstruit une présence à partir d'une ligne reçue par le réseau.
     * @throws IllegalArgumentException si la ligne est mal formée
     */
    public static Presence depuisProtocole(String ligne) {
        String[] champs = ligne.split("\\|", -1);
        if (champs.length != 5) {
            throw new IllegalArgumentException("5 champs attendus, " + champs.length + " reçu(s)");
        }
        for (int i = 0; i < champs.length; i++) {
            champs[i] = champs[i].trim();
            if (champs[i].isEmpty()) {
                throw new IllegalArgumentException("un champ est vide");
            }
        }
        String statut = normaliserStatut(champs[4]);
        if (statut == null) {
            throw new IllegalArgumentException("statut invalide (Présent ou Absent attendu)");
        }
        return new Presence(champs[0], champs[1], champs[2], champs[3], statut);
    }

    /**
     * Accepte "present", "présent", "p", "absent", "a" (majuscules ou minuscules).
     * @return "Présent" ou "Absent", ou null si la valeur n'est pas reconnue
     */
    public static String normaliserStatut(String saisie) {
        String s = saisie.trim().toLowerCase();
        if (s.equals("present") || s.equals("pr\u00e9sent") || s.equals("p")) {
            return STATUT_PRESENT;
        }
        if (s.equals("absent") || s.equals("a")) {
            return STATUT_ABSENT;
        }
        return null;
    }

    // Le caractère '|' sert de séparateur : on le remplace s'il est tapé par l'utilisateur.
    private static String nettoyer(String texte) {
        return texte.replace('|', '/').trim();
    }
}