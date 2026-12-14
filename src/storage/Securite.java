package storage;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Mot de passe du professeur et codes d'accès des étudiants.
 * Le mot de passe n'est jamais stocké : seulement son empreinte PBKDF2 avec un sel aléatoire.
 */
public final class Securite {

    private static final int ITERATIONS = 120_000;
    private static final SecureRandom ALEA = new SecureRandom();
    private static final String CLE_SEL = "prof_sel";
    private static final String CLE_HASH = "prof_hash";

    private Securite() { }

    public static boolean motDePasseDefini(Database base) throws SQLException {
        return base.config(CLE_HASH) != null;
    }

    public static void definirMotDePasse(Database base, char[] mdp) throws SQLException {
        byte[] sel = new byte[16];
        ALEA.nextBytes(sel);
        base.setConfig(CLE_SEL, Base64.getEncoder().encodeToString(sel));
        base.setConfig(CLE_HASH, empreinte(mdp, sel));
    }

    public static boolean verifierMotDePasse(Database base, char[] mdp) throws SQLException {
        String sel = base.config(CLE_SEL);
        String attendu = base.config(CLE_HASH);
        if (sel == null || attendu == null) {
            return false;
        }
        String calcule = empreinte(mdp, Base64.getDecoder().decode(sel));
        return MessageDigest.isEqual(attendu.getBytes(), calcule.getBytes());
    }

    private static String empreinte(char[] mdp, byte[] sel) {
        PBEKeySpec spec = new PBEKeySpec(mdp, sel, ITERATIONS, 256);
        try {
            byte[] h = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            return Base64.getEncoder().encodeToString(h);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("PBKDF2 indisponible", e);
        } finally {
            spec.clearPassword();
            Arrays.fill(mdp, '\0');
        }
    }

    /** @return un code d'accès à 6 chiffres. */
    public static String codeAleatoire() {
        return String.format("%06d", ALEA.nextInt(1_000_000));
    }
}
