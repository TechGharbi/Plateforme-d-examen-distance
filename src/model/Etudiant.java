package model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Un étudiant inscrit par le professeur : il se connecte avec son matricule et son code d'accès. */
public final class Etudiant {

    private final String matricule;
    private final String nom;
    private final String prenom;
    private final String code;

    public Etudiant(String matricule, String nom, String prenom, String code) {
        this.matricule = matricule;
        this.nom = nom;
        this.prenom = prenom;
        this.code = code;
    }

    public String getMatricule() { return matricule; }
    public String getNom() { return nom; }
    public String getPrenom() { return prenom; }
    public String getCode() { return code; }

    /** @return « NOM Prénom », la forme enregistrée dans les présences. */
    public String nomComplet() {
        return nom.toUpperCase() + " " + prenom;
    }

    /** Comparaison en temps constant (ne révèle pas combien de caractères sont corrects). */
    public boolean verifierCode(String saisie) {
        if (saisie == null) {
            return false;
        }
        return MessageDigest.isEqual(code.getBytes(StandardCharsets.UTF_8),
                saisie.trim().getBytes(StandardCharsets.UTF_8));
    }
}
